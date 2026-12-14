import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import { X25519, decodeKey, openRequest, sealRequest, setupAuthSender } from '../src/envelope.js';

const fixture = (name) => JSON.parse(readFileSync(new URL(`./fixtures/envelope/${name}.json`, import.meta.url)));
const hex = (s) => Buffer.from(s, 'hex');
const rfc = fixture('rfc9180-auth');
const key = (s) => X25519.fromPrivate(hex(s));
const recipient = key(rfc.skRm);
const sender = key(rfc.skSm);
const ephemeral = key(rfc.skEm);

test('authenticated HPKE matches the RFC vectors for encryption and export', () => {
  const setup = setupAuthSender({ recipient: recipient.publicKey, sender, ephemeral, info: hex(rfc.info) });
  for (const sample of rfc.encryptions) {
    assert.deepEqual(setup.context.seal(hex(sample.aad), hex(sample.pt), sample.seq), hex(sample.ct));
  }
  for (const sample of rfc.exports) {
    assert.deepEqual(setup.context.export(hex(sample.exporter_context), sample.L), hex(sample.exported_value));
  }
});

test('the published application vector binds request path, sequence and response status', () => {
  const v = fixture('session-v1');
  const req = sealRequest({ serviceKey: recipient.publicKey, deviceKey: sender, ephemeral, token: hex(v.tokenHex),
    binding: v.binding, body: Buffer.from(v.body) });
  assert.deepEqual(req.body, hex(v.requestHex));
  const args = { serviceKey: recipient, deviceKey: sender.publicKey, enc: req.enc, binding: v.binding, body: req.body };
  assert.throws(() => openRequest({ ...args, binding: { ...v.binding, path: '/turn' } }));
  assert.throws(() => openRequest({ ...args, binding: { ...v.binding, sequence: 43 } }));
  assert.throws(() => openRequest({ ...args, serviceKey: X25519.generate() }));
  const answer = openRequest(args).answer(v.status, decodeKey(v.responseNonce));
  assert.deepEqual(answer.seal(0, Buffer.from(v.answer)), hex(v.responseHex));
  assert.throws(() => req.answer(500, answer.enc).open(0, hex(v.responseHex)));
  assert.throws(() => req.answer(v.status, answer.enc).open(1, hex(v.responseHex)));
});
