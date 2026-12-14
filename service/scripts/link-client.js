import { decodeKey, encodeKey, sealRequest } from '../src/envelope.js';
import { Endpoint, EnvelopeHeader, Http } from '../src/wire.js';

const LINE_BREAK = /\r\n|\r|\n/;
const COMMENT = ':';
const DATA = 'data';
const EVENT_PREFIX = 'data: ';
const EVENT_END = '\n\n';
const HEX = 'hex';
const FIRST_SEAL = 0;

export function parseEvents(text) {
  const events = [];
  let data = null;
  for (const line of text.split(LINE_BREAK)) {
    if (line === '') {
      if (data !== null) events.push(data.join('\n'));
      data = null;
      continue;
    }
    if (line.startsWith(COMMENT)) continue;
    const colon = line.indexOf(':');
    const field = colon < 0 ? line : line.slice(0, colon);
    if (field !== DATA) continue;
    const value = colon < 0 ? '' : line.slice(colon + 1).replace(/^ /, '');
    data = [...(data ?? []), value];
  }
  return events;
}

function openStream(text, cipher) {
  return parseEvents(text)
    .map((data, index) => `${EVENT_PREFIX}${cipher.open(index, Buffer.from(data, Http.BASE64URL)).toString(Http.UTF8)}${EVENT_END}`)
    .join('');
}

async function openAnswer(response, sealed) {
  const enc = response.headers.get(EnvelopeHeader.ENC);
  const type = response.headers.get(Http.CONTENT_TYPE) ?? '';
  let text;
  let innerType = type;
  if (enc === null) {
    if (response.ok) throw new Error('The session requires an authenticated answer.');
    text = await response.text();
  } else {
    const cipher = sealed.answer(response.status, decodeKey(enc));
    const bytes = Buffer.from(await response.arrayBuffer());
    if (type.startsWith(Http.EVENT_STREAM)) {
      text = openStream(bytes.toString(Http.UTF8), cipher);
    } else {
      text = cipher.open(FIRST_SEAL, bytes).toString(Http.UTF8);
      innerType = Http.JSON_UTF8;
    }
  }
  const answer = {
    status: response.status,
    sealed: enc !== null,
    headers: { get: (name) => (name === Http.CONTENT_TYPE ? innerType : response.headers.get(name)) },
    text: async () => text,
    json: async () => JSON.parse(text),
    clone: () => answer,
  };
  return answer;
}

export function linkClient({ baseUrl, pairing, deviceKey, nextSequence, fetch: request = fetch }) {
  const serviceKey = decodeKey(pairing.serviceKey);
  const url = (path) => new URL(path, baseUrl);
  const sealWith = (recipient, path, body, { sequence = nextSequence(), token = pairing.token, device = pairing.device } = {}) => {
    const binding = { device, path, sequence };
    const plaintext = Buffer.from(typeof body === 'string' ? body : JSON.stringify(body));
    const sealed = sealRequest({ serviceKey: recipient, deviceKey, token: Buffer.from(token, HEX), binding, body: plaintext });
    const headers = {
      [Http.CONTENT_TYPE]: Http.OCTET_STREAM,
      [EnvelopeHeader.DEVICE]: device,
      [EnvelopeHeader.DEVICE_KEY]: encodeKey(deviceKey.publicKey),
      [EnvelopeHeader.SEQUENCE]: String(sequence),
      [EnvelopeHeader.ENC]: encodeKey(sealed.enc),
    };
    return { ...sealed, headers };
  };
  const send = async (path, sealed, extra = {}) => {
    const response = await request(url(path), { redirect: 'error', method: Http.POST, headers: { ...sealed.headers, ...extra }, body: sealed.body });
    return openAnswer(response, sealed);
  };
  let session;
  async function connect() {
    const handshake = sealWith(serviceKey, Endpoint.SESSION, '');
    const answer = await send(Endpoint.SESSION, handshake);
    if (!answer.sealed || answer.status !== 200) throw new Error('Session authentication failed.');
    return decodeKey((await answer.json()).sessionKey);
  }
  async function seal(path, body, options) {
    if (!session) session = connect().catch((error) => { session = undefined; throw error; });
    return sealWith(await session, path, body, options);
  }
  return Object.freeze({
    seal,
    send,
    async post(path, body, extra) {
      const current = await seal(path, body);
      const response = await send(path, current, extra);
      if (response.status === 401) session = undefined;
      return response;
    },
    get: (path) => request(url(path)),
    unsealed: (path, body) => request(url(path), { redirect: 'error', method: Http.POST, headers: { [Http.CONTENT_TYPE]: Http.JSON }, body: JSON.stringify(body) }),
  });
}
