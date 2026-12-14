import { createSecureServer } from 'node:http2';
import { readFileSync } from 'node:fs';
import { createServer } from 'node:http';
import { answerTools } from './conversation.js';
import { DEVICE_ID_PATTERN, tokenMatches } from './devices.js';
import { decodeKey, encodeKey, EnvelopeError, openRequest, SEAL_OVERHEAD, X25519 } from './envelope.js';
import { Admission } from './link-state.js';
import { AbortedError, ErrorText, ServiceError, serviceErrors } from './errors.js';
import { Schema } from './contract.js';
import { check, executeStep, repairStep, verify } from './jobs.js';
import { runTurn } from './turn.js';
import { Endpoint, EnvelopeHeader, Http, Limit, Status, Turn } from './wire.js';

const KEEP_ALIVE = ': working\n\n';
const EVENT_PREFIX = 'data: ';
const EVENT_END = '\n\n';
const CONNECTION = 'connection';
const CLOSE = 'close';
const NO_ID = '-';
const EVENT_TOO_LARGE = 'An event is larger than 512 KiB.';
const STREAM_TOO_LARGE = 'The stream is larger than 8 MiB.';
const ANSWER_TOO_LARGE = 'The answer is larger than 512 KiB.';
const SEQUENCE_PATTERN = /^[1-9][0-9]{0,15}$/;
const MAX_SESSIONS = 1024;
const FIRST_SEAL = 0;

const routes = Object.freeze({
  [Endpoint.REPAIR_STEP]: { request: Schema.REPAIR_REQUEST, answer: Schema.REPAIR_ANSWER, run: repairStep },
  [Endpoint.VERIFY]: { request: Schema.VERIFY_REQUEST, answer: Schema.VERIFY_ANSWER, run: verify },
  [Endpoint.EXECUTE_STEP]: { request: Schema.EXECUTE_STEP_REQUEST, answer: Schema.EXECUTE_STEP_ANSWER, run: executeStep },
  [Endpoint.CHECK]: { request: Schema.CHECK_REQUEST, answer: Schema.CHECK_ANSWER, run: check },
  [Endpoint.TURN]: { request: Schema.TURN_REQUEST, stream: true, run: runTurn },
});

function sendJson(res, status, body, headers = {}) {
  const text = JSON.stringify(body);
  res.writeHead(status, { [Http.CONTENT_TYPE]: Http.JSON_UTF8, ...headers });
  res.end(text);
}

function errorBody(error, requestId) {
  return { error: { code: error.code, message: error.message, requestId: requestId ?? null } };
}

function sendSealed(res, status, body, seal) {
  const cipher = seal(status);
  const sealed = cipher.seal(FIRST_SEAL, Buffer.from(JSON.stringify(body)));
  res.writeHead(status, { [Http.CONTENT_TYPE]: Http.OCTET_STREAM, [EnvelopeHeader.ENC]: encodeKey(cipher.enc) });
  res.end(sealed);
}

function envelopeOf(req, path) {
  const device = req.headers[EnvelopeHeader.DEVICE];
  const sequence = req.headers[EnvelopeHeader.SEQUENCE];
  if (typeof device !== 'string' || !DEVICE_ID_PATTERN.test(device)) throw serviceErrors.badEnvelope();
  if (typeof sequence !== 'string' || !SEQUENCE_PATTERN.test(sequence) || !Number.isSafeInteger(Number(sequence))) throw serviceErrors.badEnvelope();
  try {
    return {
      binding: { device, path, sequence: Number(sequence) },
      keyText: req.headers[EnvelopeHeader.DEVICE_KEY],
      deviceKey: decodeKey(req.headers[EnvelopeHeader.DEVICE_KEY]),
      enc: decodeKey(req.headers[EnvelopeHeader.ENC]),
    };
  } catch (error) {
    if (error instanceof EnvelopeError) throw serviceErrors.badEnvelope();
    throw error;
  }
}

async function readBody(req) {
  const limit = Limit.REQUEST_BYTES + SEAL_OVERHEAD;
  if (Number(req.headers[Http.CONTENT_LENGTH]) > limit) throw serviceErrors.tooLarge();
  const chunks = [];
  let size = 0;
  for await (const chunk of req) {
    size += chunk.length;
    if (size > limit) throw serviceErrors.tooLarge();
    chunks.push(chunk);
  }
  return Buffer.concat(chunks);
}

function open(envelope, body, serviceKey) {
  try {
    return openRequest({ serviceKey, deviceKey: envelope.deviceKey, enc: envelope.enc, binding: envelope.binding, body });
  } catch (error) {
    if (error instanceof EnvelopeError || error.code === 'ERR_OSSL_FAILED_DURING_DERIVATION') throw serviceErrors.unauthorized();
    throw error;
  }
}

function parseObject(text) {
  try {
    const value = JSON.parse(text);
    if (value !== null && typeof value === 'object' && !Array.isArray(value)) return value;
  } catch {
    throw serviceErrors.badRequest(ErrorText.NOT_JSON);
  }
  throw serviceErrors.badRequest(ErrorText.NOT_JSON);
}

function eventSink(res, requestId, cipher) {
  let started = false;
  let total = 0;
  let index = FIRST_SEAL;
  const seal = (data) => {
    const sealed = cipher.seal(index++, Buffer.from(data)).toString(Http.BASE64URL);
    return sealed;
  };
  const raw = (text) => {
    total += Buffer.byteLength(text);
    if (total > Limit.STREAM_BYTES) throw serviceErrors.badAnswer(STREAM_TOO_LARGE);
    res.write(text);
  };
  const event = (data) => {
    if (Buffer.byteLength(data) > Limit.EVENT_BYTES) throw serviceErrors.badAnswer(EVENT_TOO_LARGE);
    const bytes = Buffer.byteLength(data) + 16;
    if (total + EVENT_PREFIX.length + Math.ceil(bytes * 4 / 3) + EVENT_END.length > Limit.STREAM_BYTES) throw serviceErrors.badAnswer(STREAM_TOO_LARGE);
    raw(`${EVENT_PREFIX}${seal(data)}${EVENT_END}`);
  };
  const chunk = (delta, extra = {}) => {
    const choice = { index: Turn.FIRST_CHOICE, delta, ...(extra.finish ? { finish_reason: extra.finish } : {}) };
    event(JSON.stringify({
      id: requestId,
      object: Turn.CHUNK_OBJECT,
      choices: [choice],
      ...(extra.usage ? { usage: extra.usage } : {}),
      ...(extra.model ? { alamos: { model: extra.model } } : {}),
    }));
  };
  return {
    get started() {
      return started;
    },
    start() {
      started = true;
      res.writeHead(Status.OK, { [Http.CONTENT_TYPE]: Http.EVENT_STREAM_UTF8, [Http.CACHE_CONTROL]: Http.NO_CACHE, [EnvelopeHeader.ENC]: encodeKey(cipher.enc) });
      chunk({ role: Turn.ASSISTANT });
    },
    text(text) {
      chunk({ content: text });
    },
    keepAlive() {
      raw(KEEP_ALIVE);
    },
    finish({ calls, finish, state, usage, model }) {
      calls.forEach((call, index) => chunk({
        tool_calls: [{ index, id: call.id, type: Turn.FUNCTION, function: { name: call.name, arguments: call.arguments } }],
      }));
      chunk({ state }, { finish, usage, model });
      event(Turn.DONE);
    },
    error(error) {
      res.write(`${EVENT_PREFIX}${seal(JSON.stringify({ error: { code: error.code, message: error.message } }))}${EVENT_END}`);
    },
  };
}

export function createService({ config, provider, contract, devices, linkState, serviceKey, log }) {
  const sessions = new Map();
  const tools = answerTools(contract.extension);

  async function handle(req, res, controller, note) {
    const path = req.url;
    if (path === Endpoint.HEALTH && req.method === Http.GET) return sendJson(res, Status.OK, { ok: true });
    const route = routes[path];
    const handshake = path === Endpoint.SESSION;
    if (route || handshake) note.path = path;
    if (!route && !handshake) throw serviceErrors.notFound();
    if (req.method !== Http.POST) throw serviceErrors.methodNotAllowed();
    const type = (req.headers[Http.CONTENT_TYPE] ?? '').split(Http.MEDIA_TYPE_PARAMETER)[0].trim().toLowerCase();
    if (type !== Http.OCTET_STREAM) throw serviceErrors.unsupportedMediaType();
    const envelope = envelopeOf(req, path);
    if (!devices.find(envelope.binding.device)) throw serviceErrors.unauthorized();
    const bytes = await readBody(req);
    const device = devices.find(envelope.binding.device);
    if (!device) throw serviceErrors.unauthorized();
    const enrolled = linkState.enrolledKey(device);
    if (enrolled !== null && enrolled !== envelope.keyText) throw serviceErrors.unauthorized();
    const active = sessions.get(device.id);
    if (!handshake && (enrolled === null || active?.tokenHash !== device.tokenHash)) throw serviceErrors.unauthorized();
    const recipient = handshake ? serviceKey : active.key;
    const opened = open(envelope, bytes, recipient);
    if (!tokenMatches(device, opened.token)) throw serviceErrors.unauthorized();
    const admission = linkState.admit(device, envelope.keyText, envelope.binding.sequence);
    if (admission === Admission.REPLAYED) throw serviceErrors.replayed();
    if (admission !== Admission.ACCEPTED) throw serviceErrors.unauthorized();
    note.device = device.id;
    note.sequence = envelope.binding.sequence;
    note.seal = (status) => opened.answer(status);
    if (handshake) {
      if (opened.body.length !== 0) throw serviceErrors.badEnvelope();
      const session = X25519.generate();
      sessions.delete(device.id);
      sessions.set(device.id, { key: session, tokenHash: device.tokenHash });
      if (sessions.size > MAX_SESSIONS) sessions.delete(sessions.keys().next().value);
      return sendSealed(res, Status.OK, { sessionKey: encodeKey(session.publicKey) }, note.seal);
    }
    const request = parseObject(opened.body.toString(Http.UTF8));
    if (typeof request.requestId === 'string' && /^[a-zA-Z0-9:_-]{1,100}$/.test(request.requestId)) note.requestId = request.requestId;
    const invalid = contract.component(route.request, request);
    if (invalid) throw serviceErrors.badRequest(invalid);
    const measured = async (method, args) => {
      const started = performance.now();
      try {
        return await provider[method](args);
      } finally {
        note.providerMs += performance.now() - started;
      }
    };
    const measuredProvider = {
      converse: (args) => measured('converse', args),
      generate: (args) => measured('generate', args),
    };
    const dependencies = { provider: measuredProvider, contract, config, tools, signal: controller.signal };
    if (route.stream) {
      const sink = eventSink(res, request.requestId, note.seal(Status.OK));
      note.sink = sink;
      await route.run(request, { ...dependencies, sink });
      res.end();
      return undefined;
    }
    const answer = await route.run(request, dependencies);
    const wrong = contract.component(route.answer, answer);
    if (wrong) throw serviceErrors.badAnswer(wrong);
    if (Buffer.byteLength(JSON.stringify(answer)) > Limit.ANSWER_BYTES) throw serviceErrors.badAnswer(ANSWER_TOO_LARGE);
    return sendSealed(res, Status.OK, answer, note.seal);
  }

  const listener = (req, res) => {
    const begun = performance.now();
    const controller = new AbortController();
    const note = { providerMs: 0, requestId: null, device: null, seal: null, sink: null };
    res.on(CLOSE, () => {
      if (!res.writableFinished) controller.abort();
      log(`${req.method} ${note.path ?? NO_ID} ${res.statusCode} ${(performance.now() - begun).toFixed(2)}ms ${note.device ?? NO_ID} seq=${note.sequence ?? NO_ID} provider=${config.provider} providerMs=${note.providerMs.toFixed(2)} http=${req.httpVersion}`);
    });
    handle(req, res, controller, note).catch((caught) => {
      if (caught instanceof AbortedError || controller.signal.aborted) {
        res.destroy();
        return;
      }
      const error = caught instanceof ServiceError ? caught : serviceErrors.internal();
      if (!(caught instanceof ServiceError)) log(caught?.stack ?? String(caught));
      if (note.sink?.started) {
        note.sink.error(error);
        res.end();
        return;
      }
      if (note.seal) {
        sendSealed(res, error.status, errorBody(error, note.requestId), note.seal);
        return;
      }
      const close = error.status === Status.TOO_LARGE && req.httpVersionMajor === 1 ? { [CONNECTION]: CLOSE } : {};
      sendJson(res, error.status, errorBody(error, note.requestId), close);
    });
  };
  if (!config.tls) return createServer(listener);
  return createSecureServer({
    cert: readFileSync(config.tls.cert),
    key: readFileSync(config.tls.key),
    minVersion: 'TLSv1.3',
    allowHTTP1: true,
  }, listener);
}
