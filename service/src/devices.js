import { createHash, randomBytes, timingSafeEqual } from 'node:crypto';
import { mkdirSync, readFileSync, renameSync, rmdirSync, statSync, writeFileSync } from 'node:fs';
import { dirname } from 'node:path';

export const DEVICES_FILE = 'devices.json';
const REGISTRY_VERSION = 1;
const TOKEN_BYTES = 32;
const ID_BYTES = 6;
const ID_PREFIX = 'dev_';
const HASH = 'sha256';
const HEX = 'hex';
const PARTIAL = '.partial';
const FILE_MODE = 0o600;
const DIRECTORY_MODE = 0o700;
const NO_FILE = 'ENOENT';
const NAME_PATTERN = /^[A-Za-z0-9][A-Za-z0-9 ._-]{0,63}$/;

export const DeviceText = Object.freeze({
  BAD_NAME: 'A device name has 1 to 64 letters, digits, spaces, dots, dashes or underscores.',
  NO_DEVICE: (id) => `No device has the ID ${id}.`,
  BAD_REGISTRY: (path) => `${path} is not a device registry.`,
});

export class DeviceError extends Error {}

export const DEVICE_ID_PATTERN = new RegExp(`^${ID_PREFIX}[0-9a-f]{${ID_BYTES * 2}}$`);

export function hashToken(token) {
  return createHash(HASH).update(token).digest(HEX);
}

function empty() {
  return { version: REGISTRY_VERSION, devices: [] };
}

function readRegistry(path) {
  let text;
  try {
    text = readFileSync(path, 'utf8');
  } catch (error) {
    if (error.code === NO_FILE) return empty();
    throw error;
  }
  const registry = JSON.parse(text);
  if (registry?.version !== REGISTRY_VERSION || !Array.isArray(registry.devices)) throw new DeviceError(DeviceText.BAD_REGISTRY(path));
  return registry;
}

function writeRegistry(path, registry) {
  mkdirSync(dirname(path), { recursive: true, mode: DIRECTORY_MODE });
  const partial = `${path}${PARTIAL}`;
  writeFileSync(partial, `${JSON.stringify(registry, null, 2)}\n`, { mode: FILE_MODE });
  renameSync(partial, path);
}

function changeRegistry(path, change) {
  mkdirSync(dirname(path), { recursive: true, mode: DIRECTORY_MODE });
  const lock = path + '.lock';
  try {
    mkdirSync(lock, { mode: DIRECTORY_MODE });
  } catch (error) {
    if (error.code === 'EEXIST') throw new DeviceError('The device registry is locked.');
    throw error;
  }
  try {
    const registry = readRegistry(path);
    const result = change(registry);
    writeRegistry(path, registry);
    return result;
  } finally {
    rmdirSync(lock);
  }
}

function issue() {
  const token = randomBytes(TOKEN_BYTES).toString(HEX);
  return { token, tokenHash: hashToken(token) };
}

function summary(device) {
  return { id: device.id, name: device.name, created: device.created, rotated: device.rotated ?? null };
}

export function addDevice(path, name, now = new Date()) {
  if (typeof name !== 'string' || !NAME_PATTERN.test(name)) throw new DeviceError(DeviceText.BAD_NAME);
  return changeRegistry(path, (registry) => {
    const { token, tokenHash } = issue();
    const device = { id: `${ID_PREFIX}${randomBytes(ID_BYTES).toString(HEX)}`, name, tokenHash, created: now.toISOString() };
    registry.devices.push(device);
    return { device: summary(device), token };
  });
}

export function listDevices(path) {
  return readRegistry(path).devices.map(summary);
}

export function rotateDevice(path, id, now = new Date()) {
  return changeRegistry(path, (registry) => {
    const device = registry.devices.find((entry) => entry.id === id);
    if (!device) throw new DeviceError(DeviceText.NO_DEVICE(id));
    const { token, tokenHash } = issue();
    device.tokenHash = tokenHash;
    device.rotated = now.toISOString();
    return { device: summary(device), token };
  });
}

export function revokeDevice(path, id) {
  return changeRegistry(path, (registry) => {
    const kept = registry.devices.filter((entry) => entry.id !== id);
    if (kept.length === registry.devices.length) throw new DeviceError(DeviceText.NO_DEVICE(id));
    registry.devices = kept;
    return { id };
  });
}

function fileVersion(path) {
  try {
    const stat = statSync(path);
    return `${stat.mtimeMs}:${stat.size}:${stat.ino}`;
  } catch (error) {
    if (error.code === NO_FILE) return null;
    throw error;
  }
}

export function openRegistry(path) {
  let version;
  let byId = new Map();
  const refresh = () => {
    const current = fileVersion(path);
    if (current === version) return;
    const devices = current === null ? [] : readRegistry(path).devices;
    byId = new Map(devices.map((device) => [device.id, Object.freeze({ id: device.id, name: device.name, tokenHash: device.tokenHash })]));
    version = current;
  };
  return Object.freeze({
    find(id) {
      refresh();
      return byId.get(id) ?? null;
    },
  });
}

export function tokenMatches(device, token) {
  const sent = Buffer.from(hashToken(token.toString(HEX)), HEX);
  return timingSafeEqual(sent, Buffer.from(device.tokenHash, HEX));
}
