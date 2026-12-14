import { createPrivateKey, randomUUID } from 'node:crypto';
import { linkSync, mkdirSync, unlinkSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname } from 'node:path';
import { X25519 } from './envelope.js';

export const SERVICE_KEY_FILE = 'service-key.pem';
const PEM = 'pem';
const PKCS8 = 'pkcs8';
const FILE_MODE = 0o600;
const DIRECTORY_MODE = 0o700;
const CREATE_ONLY = 'wx';
const NO_FILE = 'ENOENT';
const EXISTS = 'EEXIST';

function read(path) {
  return X25519.pair(createPrivateKey(readFileSync(path)));
}

export function loadServiceKey(path) {
  try {
    return read(path);
  } catch (error) {
    if (error.code !== NO_FILE) throw error;
  }
  const key = X25519.generate();
  mkdirSync(dirname(path), { recursive: true, mode: DIRECTORY_MODE });
  const temporary = path + '.' + randomUUID();
  writeFileSync(temporary, key.privateKey.export({ format: PEM, type: PKCS8 }), { mode: FILE_MODE, flag: CREATE_ONLY });
  try {
    linkSync(temporary, path);
  } catch (error) {
    if (error.code === EXISTS) return read(path);
    throw error;
  } finally {
    unlinkSync(temporary);
  }
  return key;
}
