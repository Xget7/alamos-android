import { createCipheriv, createDecipheriv, createHmac, createPrivateKey, createPublicKey, diffieHellman, generateKeyPairSync, randomBytes } from 'node:crypto';

const KEY_BYTES = 32;
const NONCE_BYTES = 12;
const TAG_BYTES = 16;
const HASH = 'sha256';
const HASH_BYTES = 32;
const AEAD = 'aes-256-gcm';
const CURVE = 'x25519';
const DER = 'der';
const SPKI = 'spki';
const PKCS8 = 'pkcs8';
const SPKI_PREFIX = Buffer.from('302a300506032b656e032100', 'hex');
const PKCS8_PREFIX = Buffer.from('302e020100300506032b656e04220420', 'hex');
const KEM_ID = 0x0020;
const KDF_ID = 0x0001;
const AEAD_ID = 0x0002;
const MODE_AUTH = 0x02;
const HPKE_VERSION = Buffer.from('HPKE-v1');
const Label = Object.freeze({
  EAE_PRK: 'eae_prk',
  SHARED_SECRET: 'shared_secret',
  PSK_ID_HASH: 'psk_id_hash',
  INFO_HASH: 'info_hash',
  SECRET: 'secret',
  KEY: 'key',
  BASE_NONCE: 'base_nonce',
  EXPORTER: 'exp',
  EXPORT: 'sec',
});
const ANSWER_KEY = Buffer.from('key');
const ANSWER_NONCE = Buffer.from('nonce');
const LINE = '\n';
const BASE64URL = 'base64url';

export const ENVELOPE_VERSION = 'alamos-envelope-v1';
export const TOKEN_BYTES = 32;
export const SEAL_OVERHEAD = TOKEN_BYTES + TAG_BYTES;
const INFO = Buffer.from(ENVELOPE_VERSION);
const REQUEST_AAD = `${ENVELOPE_VERSION} request`;
const ANSWER_AAD = `${ENVELOPE_VERSION} answer`;
const ANSWER_EXPORT = Buffer.from(`${ENVELOPE_VERSION} answer key`);

export class EnvelopeError extends Error {}

const EnvelopeText = Object.freeze({
  ZERO_SECRET: 'The X25519 result is zero.',
  NOT_OPENED: 'The ciphertext does not open.',
  BAD_KEY: 'A key is not 32 bytes of base64url.',
});

function i2osp(value, length) {
  const out = Buffer.alloc(length);
  out.writeUIntBE(value, 0, length);
  return out;
}

const KEM_SUITE = Buffer.concat([Buffer.from('KEM'), i2osp(KEM_ID, 2)]);
const HPKE_SUITE = Buffer.concat([Buffer.from('HPKE'), i2osp(KEM_ID, 2), i2osp(KDF_ID, 2), i2osp(AEAD_ID, 2)]);

function extract(salt, ikm) {
  return createHmac(HASH, salt.length ? salt : Buffer.alloc(HASH_BYTES)).update(ikm).digest();
}

function expand(prk, info, length) {
  const blocks = [];
  let previous = Buffer.alloc(0);
  for (let counter = 1; Buffer.concat(blocks).length < length; counter += 1) {
    previous = createHmac(HASH, prk).update(Buffer.concat([previous, info, Buffer.from([counter])])).digest();
    blocks.push(previous);
  }
  return Buffer.concat(blocks).subarray(0, length);
}

function labeledExtract(suite, salt, label, ikm) {
  return extract(salt, Buffer.concat([HPKE_VERSION, suite, Buffer.from(label), ikm]));
}

function labeledExpand(suite, prk, label, info, length) {
  return expand(prk, Buffer.concat([i2osp(length, 2), HPKE_VERSION, suite, Buffer.from(label), info]), length);
}

export const X25519 = Object.freeze({
  publicKey: (raw) => createPublicKey({ key: Buffer.concat([SPKI_PREFIX, raw]), format: DER, type: SPKI }),
  privateKey: (raw) => createPrivateKey({ key: Buffer.concat([PKCS8_PREFIX, raw]), format: DER, type: PKCS8 }),
  raw: (publicKey) => publicKey.export({ format: DER, type: SPKI }).subarray(SPKI_PREFIX.length),
  pair(privateKey) {
    return { privateKey, publicKey: X25519.raw(createPublicKey(privateKey)) };
  },
  generate() {
    return X25519.pair(generateKeyPairSync(CURVE).privateKey);
  },
  fromPrivate: (raw) => X25519.pair(X25519.privateKey(raw)),
});

export function decodeKey(text) {
  const raw = typeof text === 'string' ? Buffer.from(text, BASE64URL) : Buffer.alloc(0);
  if (raw.length !== KEY_BYTES || raw.toString(BASE64URL) !== text) throw new EnvelopeError(EnvelopeText.BAD_KEY);
  return raw;
}

export function encodeKey(raw) {
  return raw.toString(BASE64URL);
}

function dh(privateKey, publicRaw) {
  const secret = diffieHellman({ privateKey, publicKey: X25519.publicKey(publicRaw) });
  if (secret.every((byte) => byte === 0)) throw new EnvelopeError(EnvelopeText.ZERO_SECRET);
  return secret;
}

function sharedSecret(dhValue, kemContext) {
  const prk = labeledExtract(KEM_SUITE, Buffer.alloc(0), Label.EAE_PRK, dhValue);
  return labeledExpand(KEM_SUITE, prk, Label.SHARED_SECRET, kemContext, KEY_BYTES);
}

function nonceFor(base, sequence) {
  const nonce = Buffer.from(base);
  const counter = Buffer.alloc(8);
  counter.writeBigUInt64BE(BigInt(sequence));
  for (let index = 0; index < counter.length; index += 1) nonce[NONCE_BYTES - 8 + index] ^= counter[index];
  return nonce;
}

function aead(key, baseNonce) {
  return Object.freeze({
    seal(sequence, aad, plaintext) {
      const cipher = createCipheriv(AEAD, key, nonceFor(baseNonce, sequence), { authTagLength: TAG_BYTES });
      cipher.setAAD(aad);
      return Buffer.concat([cipher.update(plaintext), cipher.final(), cipher.getAuthTag()]);
    },
    open(sequence, aad, ciphertext) {
      if (ciphertext.length < TAG_BYTES) throw new EnvelopeError(EnvelopeText.NOT_OPENED);
      const decipher = createDecipheriv(AEAD, key, nonceFor(baseNonce, sequence), { authTagLength: TAG_BYTES });
      decipher.setAAD(aad);
      decipher.setAuthTag(ciphertext.subarray(ciphertext.length - TAG_BYTES));
      try {
        return Buffer.concat([decipher.update(ciphertext.subarray(0, ciphertext.length - TAG_BYTES)), decipher.final()]);
      } catch {
        throw new EnvelopeError(EnvelopeText.NOT_OPENED);
      }
    },
  });
}

function keySchedule(shared, info) {
  const pskIdHash = labeledExtract(HPKE_SUITE, Buffer.alloc(0), Label.PSK_ID_HASH, Buffer.alloc(0));
  const infoHash = labeledExtract(HPKE_SUITE, Buffer.alloc(0), Label.INFO_HASH, info);
  const context = Buffer.concat([Buffer.from([MODE_AUTH]), pskIdHash, infoHash]);
  const secret = labeledExtract(HPKE_SUITE, shared, Label.SECRET, Buffer.alloc(0));
  const key = labeledExpand(HPKE_SUITE, secret, Label.KEY, context, KEY_BYTES);
  const baseNonce = labeledExpand(HPKE_SUITE, secret, Label.BASE_NONCE, context, NONCE_BYTES);
  const exporterSecret = labeledExpand(HPKE_SUITE, secret, Label.EXPORTER, context, HASH_BYTES);
  const cipher = aead(key, baseNonce);
  return Object.freeze({
    key,
    baseNonce,
    exporterSecret,
    seal: (aad, plaintext, sequence = 0) => cipher.seal(sequence, aad, plaintext),
    open: (aad, ciphertext, sequence = 0) => cipher.open(sequence, aad, ciphertext),
    export: (exporterContext, length) => labeledExpand(HPKE_SUITE, exporterSecret, Label.EXPORT, exporterContext, length),
  });
}

export function setupAuthSender({ recipient, sender, info, ephemeral = X25519.generate() }) {
  const dhValue = Buffer.concat([dh(ephemeral.privateKey, recipient), dh(sender.privateKey, recipient)]);
  const shared = sharedSecret(dhValue, Buffer.concat([ephemeral.publicKey, recipient, sender.publicKey]));
  return { enc: ephemeral.publicKey, ephemeral, sharedSecret: shared, context: keySchedule(shared, info) };
}

export function setupAuthReceiver({ enc, recipient, sender, info }) {
  const dhValue = Buffer.concat([dh(recipient.privateKey, enc), dh(recipient.privateKey, sender)]);
  const shared = sharedSecret(dhValue, Buffer.concat([enc, recipient.publicKey, sender]));
  return { sharedSecret: shared, context: keySchedule(shared, info) };
}

function requestAad({ device, path, sequence }) {
  return Buffer.from([REQUEST_AAD, device, path, String(sequence)].join(LINE));
}

function answerAad({ device, path, sequence }, status) {
  return Buffer.from([ANSWER_AAD, device, path, String(sequence), String(status)].join(LINE));
}

function answerCipher(context, phoneEnc, answerEnc, aad) {
  const exported = context.export(ANSWER_EXPORT, KEY_BYTES);
  const prk = extract(Buffer.concat([phoneEnc, answerEnc]), exported);
  const cipher = aead(expand(prk, ANSWER_KEY, KEY_BYTES), expand(prk, ANSWER_NONCE, NONCE_BYTES));
  return Object.freeze({
    seal: (index, plaintext) => cipher.seal(index, aad, plaintext),
    open: (index, ciphertext) => cipher.open(index, aad, ciphertext),
  });
}

export function sealRequest({ serviceKey, deviceKey, token, binding, body, ephemeral }) {
  const sender = setupAuthSender({ recipient: serviceKey, sender: deviceKey, info: INFO, ephemeral });
  const { enc, context } = sender;
  const plaintext = Buffer.concat([token, body]);
  const sealed = context.seal(requestAad(binding), plaintext);
  plaintext.fill(0);
  return {
    enc,
    body: sealed,
    answer: (status, answerEnc) => answerCipher(context, enc, answerEnc, answerAad(binding, status)),
  };
}

export function openRequest({ serviceKey, deviceKey, enc, binding, body }) {
  const { context } = setupAuthReceiver({ enc, recipient: serviceKey, sender: deviceKey, info: INFO });
  const plaintext = context.open(requestAad(binding), body);
  if (plaintext.length < TOKEN_BYTES) throw new EnvelopeError(EnvelopeText.NOT_OPENED);
  return {
    token: plaintext.subarray(0, TOKEN_BYTES),
    body: plaintext.subarray(TOKEN_BYTES),
    answer(status, nonce = randomBytes(KEY_BYTES)) {
      return { enc: nonce, ...answerCipher(context, enc, nonce, answerAad(binding, status)) };
    },
  };
}
