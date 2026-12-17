import { after, describe, test } from 'node:test';
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { once } from 'node:events';
import { mkdirSync, rmdirSync, mkdtempSync, readFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { ConfigError, Default, Env, readConfig } from '../src/config.js';
import { addDevice, DeviceError, listDevices, openRegistry, revokeDevice, rotateDevice } from '../src/devices.js';
import { loadContract, Schema } from '../src/contract.js';
import { toProviderMessages } from '../src/conversation.js';
import { serviceErrors } from '../src/errors.js';
import { createService } from '../src/http.js';
import { claudeProvider } from '../src/providers/claude.js';
import { mockProvider } from '../src/providers/mock.js';
import { Endpoint, ErrorCode, Http, Limit, Tool, Turn } from '../src/wire.js';
import { contractChecks, fixture, Fixture, parseEvents, playTurn } from '../scripts/contract-checks.js';

import { X25519, encodeKey } from '../src/envelope.js';
import { openLinkState } from '../src/link-state.js';
import { linkClient } from '../scripts/link-client.js';

const contract = loadContract();
const OPEN_SETTINGS_PLAN = JSON.parse(readFileSync(new URL('./fixtures/plans/open-settings.json', import.meta.url), 'utf8'));
const silent = () => {};

const state = mkdtempSync(join(tmpdir(), 'alamos-service-test-'));
after(() => rmSync(state, { recursive: true, force: true }));

function stateDirectory() {
  return mkdtempSync(join(state, 'state-'));
}

async function start(provider, directory = stateDirectory()) {
  const config = { ...readConfig({ [Env.STATE]: directory }), port: 0 };
  const first = addDevice(config.devices, 'test phone');
  const serviceKey = X25519.generate();
  const logs = [];
  const build = () => createService({ serviceKey, linkState: openLinkState(config.linkState), config, provider, contract, devices: openRegistry(config.devices), log: (line) => logs.push(line) });
  const server = build();
  server.listen(0, config.host);
  await once(server, 'listening');
  const { address, port } = server.address();
  const baseUrl = `http://${address}:${port}`;
  function client({ device, token }) {
    let sequence = 0;
    return linkClient({ baseUrl, deviceKey: X25519.generate(), nextSequence: () => ++sequence,
      pairing: { device: device.id, token, serviceKey: encodeKey(serviceKey.publicKey) } });
  }
  return { server, build, logs, http: client(first), client, config, baseUrl, first };
}

function post(service, path, body, headers) {
  return service.http.post(path, body, headers);
}

const mock = await start(mockProvider());

describe('the mock backend', () => {
  const service = mock;
  after(() => service.server.close());

  describe('follows the contract', () => {
    for (const check of contractChecks({ http: service.http, contract })) test(check.name, check.run);
  });

  test('plans the fixture plan for Open Settings', async () => {
    const http = {
      post: (path, body, headers) => post(service, path, JSON.stringify(body), headers),
    };
    const turn = await playTurn(contract, http, fixture(Fixture.TURN_OPEN_APP));
    assert.deepEqual(turn.plans, [OPEN_SETTINGS_PLAN]);
    assert.equal(turn.rounds, 3);
  });

  test('refuses a body larger than 256 KiB', async () => {
    const response = await post(service, Endpoint.CHECK, JSON.stringify({ pad: 'x'.repeat(Limit.REQUEST_BYTES) }));
    assert.equal(response.status, 413);
    assert.equal((await response.json()).error.code, ErrorCode.TOO_LARGE);
  });

  test('refuses a body that is not JSON', async () => {
    const response = await post(service, Endpoint.CHECK, 'plain', { [Http.CONTENT_TYPE]: 'text/plain' });
    assert.equal(response.status, 415);
    assert.equal(contract.component(Schema.ERROR_BODY, await response.json()), null);
  });

  test('answers an unknown path with not_found', async () => {
    const response = await post(service, '/plan', '{}');
    assert.equal(response.status, 404);
    assert.equal((await response.json()).error.code, ErrorCode.NOT_FOUND);
  });
});

test('one session serves multiple calls, rejects replay and recovers after a restart', async () => {
  const service = await start(mockProvider());
  const { http, logs } = service;
  let server = service.server;
  const post = () => http.post(Endpoint.CHECK, fixture(Fixture.CHECK));
  try {
    const sealed = await http.seal(Endpoint.CHECK, fixture(Fixture.CHECK));
    assert.equal((await http.send(Endpoint.CHECK, sealed)).status, 200);
    assert.equal((await http.send(Endpoint.CHECK, sealed)).status, 409);
    assert.equal((await post()).status, 200);
    assert.equal(logs.filter((line) => line.startsWith('POST /session 200 ')).length, 1);
    const address = server.address();
    await new Promise((resolve) => { server.close(resolve); server.closeAllConnections(); });
    server = service.build();
    server.listen(address.port, address.address);
    await once(server, 'listening');
    let refused;
    try {
      refused = await post();
    } catch (error) {
      if (!['ECONNRESET', 'UND_ERR_SOCKET'].includes(error.cause?.code)) throw error;
      refused = await post();
    }
    assert.equal(refused.status, 401);
    assert.equal((await post()).status, 200);
    assert.equal(logs.filter((line) => line.startsWith('POST /session 200 ')).length, 2);
  } finally {
    server.close();
  }
});

describe('a provider failure in a turn', () => {
  test('ends the stream with an error event and no [DONE]', async () => {
    const provider = {
      converse: async ({ onText }) => {
        onText('Partial');
        throw serviceErrors.timeout();
      },
    };
    const service = await start(provider);
    try {
      const response = await post(service, Endpoint.TURN, JSON.stringify(fixture(Fixture.TURN_CHAT)));
      const events = parseEvents(await response.text());
      assert.equal(response.status, 200);
      assert.notEqual(events.at(-1), Turn.DONE);
      const error = JSON.parse(events.at(-1));
      assert.equal(contract.component(Schema.STREAM_ERROR, error), null);
      assert.equal(error.error.code, ErrorCode.TIMEOUT);
    } finally {
      service.server.close();
    }
  });

  test('sends bad_plan when the planner writes no valid plan', async () => {
    const mock = mockProvider();
    const provider = { ...mock, generate: async () => ({ value: { v: 1, task: 'x', steps: [] }, model: 'broken' }) };
    const service = await start(provider);
    try {
      const request = fixture(Fixture.TURN_OPEN_APP);
      request.messages.push(
        { role: Turn.ASSISTANT, content: null, tool_calls: [{ id: 'toolu_1', type: Turn.FUNCTION, function: { name: Tool.RESOLVE_APPS, arguments: '{"names":["Settings"]}' } }] },
        { role: Turn.TOOL, tool_call_id: 'toolu_1', content: JSON.stringify(fixture(Fixture.RESOLVE_APPS)) },
      );
      const response = await post(service, Endpoint.TURN, JSON.stringify(request));
      const events = parseEvents(await response.text());
      assert.equal(JSON.parse(events.at(-1)).error.code, ErrorCode.BAD_PLAN);
    } finally {
      service.server.close();
    }
  });
});

describe('the configuration', () => {
  test('uses the documented defaults', () => {
    const config = readConfig({});
    assert.equal(config.host, Default.HOST);
    assert.equal(config.port, Default.PORT);
    assert.equal(config.devices, join(Default.STATE, 'devices.json'));
    assert.equal(config.answerModel, 'claude-sonnet-5-5');
    assert.equal(config.plannerModel, 'claude-opus-5-5');
  });

  test('refuses a port that is not a whole number', () => {
    assert.throws(() => readConfig({ [Env.PORT]: '87a' }), ConfigError);
  });
});

describe('the device tokens', () => {

  test('a backend has no tokenless mode, even on loopback', async () => {
    const service = await start(mockProvider());
    try {
      const withNone = await fetch(new URL(Endpoint.CHECK, service.baseUrl), { method: Http.POST, headers: { [Http.CONTENT_TYPE]: Http.JSON }, body: JSON.stringify(fixture(Fixture.CHECK)) });
      assert.equal(withNone.status, 415);
      const wrong = service.client({ ...service.first, token: 'ef'.repeat(32) });
      await assert.rejects(wrong.post(Endpoint.CHECK, fixture(Fixture.CHECK)), /authentication failed/);
    } finally {
      service.server.close();
    }
  });

  test('the registry keeps a hash of each token and never the token', () => {
    const path = join(stateDirectory(), 'devices.json');
    const { token } = addDevice(path, 'phone');
    const text = readFileSync(path, 'utf8');
    assert.equal(text.includes(token), false);
    assert.equal(listDevices(path).length, 1);
    assert.equal(JSON.stringify(listDevices(path)).includes(token), false);
  });

  test('rotate and revoke change one device and leave the others working', async () => {
    const service = await start(mockProvider());
    try {
      const other = addDevice(service.config.devices, 'second phone');
      const ok = async (http) => (await http.post(Endpoint.CHECK, fixture(Fixture.CHECK))).status;
      const old = service.client(other);
      assert.equal(await ok(old), 200);
      const fresh = service.client(rotateDevice(service.config.devices, other.device.id));
      assert.equal(await ok(old), 401);
      assert.equal(await ok(fresh), 200);
      revokeDevice(service.config.devices, other.device.id);
      assert.equal(await ok(fresh), 401);
      assert.equal(await ok(service.http), 200);
      assert.throws(() => revokeDevice(service.config.devices, other.device.id), DeviceError);
    } finally {
      service.server.close();
    }
  });

  test('the device command adds, lists, rotates and revokes a device', () => {
    const env = { ...process.env, [Env.STATE]: stateDirectory() };
    const command = (...args) => execFileSync(process.execPath, [new URL('../scripts/devices.mjs', import.meta.url).pathname, ...args], { env, encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] });
    const added = JSON.parse(command('add', 'mi9', '--origin', 'https://alamos.example.org:8443'));
    assert.equal(added.origin, 'https://alamos.example.org:8443');
    assert.match(added.token, /^[0-9a-f]{64}$/);
    const [id, name] = command('list').trim().split('\t');
    assert.equal(name, 'mi9');
    const rotated = JSON.parse(command('rotate', id));
    assert.equal(rotated.origin, `http://127.0.0.1:${Default.PORT}`);
    assert.notEqual(rotated.token, added.token);
    command('revoke', id);
    assert.equal(command('list'), '');
  });
});

describe('the conversation', () => {
  test('rebuilds a start_task call without state as plan_task', () => {
    const plan = { v: 1, task: 'Open Settings.', steps: [] };
    const messages = toProviderMessages([
      { role: Turn.USER, content: 'Open Settings' },
      { role: Turn.ASSISTANT, content: null, tool_calls: [{ id: 'a', type: Turn.FUNCTION, function: { name: Tool.START_TASK, arguments: JSON.stringify({ title: 'Open Settings', description: 'Open it.', plan }) } }] },
      { role: Turn.TOOL, tool_call_id: 'a', content: '{"status":"confirmed"}' },
      { role: Turn.SYSTEM, name: Turn.RUN_REPORT, content: 'done' },
    ]);
    assert.equal(messages.length, 3);
    assert.deepEqual(messages[1].content[0], { type: 'tool_use', id: 'a', name: Tool.PLAN_TASK, input: { title: 'Open Settings', description: 'Open it.', goal: 'Open Settings.' } });
    assert.deepEqual(messages[2].content.map((block) => block.type), ['tool_result', 'text']);
  });
});

test('the HTTP/2 TLS listener passes every mock contract check on one connection', async () => {
  const directory = stateDirectory();
  const key = join(directory, 'key.pem');
  const cert = join(directory, 'cert.pem');
  execFileSync('openssl', ['req', '-x509', '-newkey', 'rsa:2048', '-nodes', '-days', '1',
    '-subj', '/CN=localhost', '-addext', 'subjectAltName=IP:127.0.0.1', '-keyout', key, '-out', cert], { stdio: 'ignore' });
  const config = readConfig({ [Env.STATE]: directory, [Env.TLS_CERT]: cert, [Env.TLS_KEY]: key, [Env.PROVIDER]: 'mock' });
  const serviceKey = X25519.generate();
  const first = addDevice(config.devices, 'contract');
  const server = createService({ config, provider: mockProvider(), contract, devices: openRegistry(config.devices),
    linkState: openLinkState(config.linkState), serviceKey, log: silent });
  server.listen(0, config.host);
  await once(server, 'listening');
  const baseUrl = `https://127.0.0.1:${server.address().port}`;
  let channel;
  try {
    const { http2Client } = await import('../scripts/http2-client.js');
    channel = await http2Client(baseUrl, { ca: readFileSync(cert) });
    let sequence = 0;
    const http = linkClient({ baseUrl, fetch: channel.fetch, deviceKey: X25519.generate(), nextSequence: () => ++sequence,
      pairing: { device: first.device.id, token: first.token, serviceKey: encodeKey(serviceKey.publicKey) } });
    for (const check of contractChecks({ http, contract })) await check.run();
    const tls = await import('node:tls');
    const obsolete = tls.connect({ host: config.host, port: server.address().port, maxVersion: 'TLSv1.2', ca: readFileSync(cert) });
    try {
      await assert.rejects(once(obsolete, 'secureConnect'), /protocol version/i);
    } finally {
      obsolete.destroy();
    }
  } finally {
    channel?.close();
    server.close();
  }
});

test('a network listener requires a complete TLS configuration', () => {
  assert.throws(() => readConfig({ [Env.HOST]: '0.0.0.0' }), ConfigError);
  assert.throws(() => readConfig({ [Env.TLS_KEY]: '/key' }), ConfigError);
  assert.throws(() => readConfig({ [Env.TLS_CERT]: '/cert' }), ConfigError);
});

test('a competing registry writer cannot undo a rotation or revocation', () => {
  const path = join(stateDirectory(), 'devices.json');
  const first = addDevice(path, 'first');
  mkdirSync(path + '.lock');
  assert.throws(() => revokeDevice(path, first.device.id), DeviceError);
  assert.throws(() => rotateDevice(path, first.device.id), DeviceError);
  assert.throws(() => addDevice(path, 'second'), DeviceError);
  rmdirSync(path + '.lock');
  assert.equal(listDevices(path).length, 1);
  revokeDevice(path, first.device.id);
  assert.equal(listDevices(path).length, 0);
});

/** A local HTTP server that gives each request the same answer. */
async function answering(t, status, body) {
  const { createServer } = await import('node:http');
  const server = createServer(async (req, res) => {
    for await (const _ of req) { /* Read the complete request. */ }
    res.writeHead(status, { 'content-type': 'application/json' });
    res.end(typeof body === 'string' ? body : JSON.stringify(body));
  });
  server.listen(0, '127.0.0.1');
  await once(server, 'listening');
  t.after(() => server.close());
  return server.address().port;
}

test('a spent Claude account is a usage limit, and a bad request is not', async (t) => {
  const limited = 'You have reached your specified API usage limits. You will regain access on 2027-01-01 at 00:00 UTC.';
  for (const [status, type, message, code] of [
    [400, 'invalid_request_error', limited, ErrorCode.USAGE_LIMIT],
    [400, 'invalid_request_error', 'Your credit balance is too low to access the Anthropic API.', ErrorCode.USAGE_LIMIT],
    [402, 'billing_error', 'raw provider text', ErrorCode.USAGE_LIMIT],
    [400, 'invalid_request_error', 'messages: Field required', ErrorCode.PROVIDER_ERROR],
  ]) {
    const port = await answering(t, status, { type: 'error', error: { type, message } });
    const saved = { ANTHROPIC_BASE_URL: process.env.ANTHROPIC_BASE_URL, ANTHROPIC_API_KEY: process.env.ANTHROPIC_API_KEY };
    Object.assign(process.env, { ANTHROPIC_BASE_URL: `http://127.0.0.1:${port}`, ANTHROPIC_API_KEY: 'test-key' });
    try {
      const provider = claudeProvider();
      const args = { model: 'claude-test', system: ['s'], content: 'c', messages: [{ role: Turn.USER, content: 'c' }], tools: [], schema: {}, onText: silent, timeout: 2000 };
      for (const method of ['generate', 'converse']) {
        await assert.rejects(provider[method](args), (error) => {
          assert.equal(error.code, code, `${method} ${message}`);
          assert.equal(error.message.includes(message), false);
          return true;
        });
      }
    } finally {
      for (const [key, value] of Object.entries(saved)) {
        if (value === undefined) delete process.env[key];
        else process.env[key] = value;
      }
    }
  }
});
