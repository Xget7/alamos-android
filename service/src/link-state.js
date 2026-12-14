import { closeSync, fsyncSync, mkdirSync, openSync, readFileSync, renameSync, writeFileSync } from 'node:fs';
import { dirname } from 'node:path';

export const LINK_STATE_FILE = 'link-state.json';
export const REPLAY_WINDOW = 64;
const STATE_VERSION = 1;
const PARTIAL = '.partial';
const FILE_MODE = 0o600;
const DIRECTORY_MODE = 0o700;
const NO_FILE = 'ENOENT';

export const Admission = Object.freeze({
  ACCEPTED: 'accepted',
  OTHER_KEY: 'other_key',
  REPLAYED: 'replayed',
});

const LinkStateText = Object.freeze({
  BAD_STATE: (path) => `${path} is not a link state file.`,
});

export class LinkStateError extends Error {}

function load(path) {
  let text;
  try {
    text = readFileSync(path, 'utf8');
  } catch (error) {
    if (error.code === NO_FILE) return new Map();
    throw error;
  }
  const state = JSON.parse(text);
  if (state?.version !== STATE_VERSION || typeof state.devices !== 'object' || state.devices === null) throw new LinkStateError(LinkStateText.BAD_STATE(path));
  return new Map(Object.entries(state.devices).map(([id, entry]) => [id, { ...entry, floor: entry.highest, seen: new Set() }]));
}

export function openLinkState(path) {
  const devices = load(path);
  const save = (changedId, changed) => {
    const out = {};
    for (const [id, { key, tokenHash, highest }] of devices) out[id] = { key, tokenHash, highest };
    out[changedId] = { key: changed.key, tokenHash: changed.tokenHash, highest: changed.highest };
    mkdirSync(dirname(path), { recursive: true, mode: DIRECTORY_MODE });
    const partial = `${path}${PARTIAL}`;
    const fd = openSync(partial, 'w', FILE_MODE);
    try {
      writeFileSync(fd, JSON.stringify({ version: STATE_VERSION, devices: out }));
      fsyncSync(fd);
    } finally {
      closeSync(fd);
    }
    renameSync(partial, path);
    const parent = openSync(dirname(path), 'r');
    try {
      fsyncSync(parent);
    } finally {
      closeSync(parent);
    }
  };
  const current = (device) => {
    const entry = devices.get(device.id);
    return entry && entry.tokenHash === device.tokenHash ? entry : null;
  };
  return Object.freeze({
    enrolledKey(device) {
      return current(device)?.key ?? null;
    },
    admit(device, key, sequence) {
      const entry = current(device) ?? { key, tokenHash: device.tokenHash, highest: 0, floor: 0, seen: new Set() };
      if (entry.key !== key) return Admission.OTHER_KEY;
      if (sequence > entry.highest) {
        save(device.id, { ...entry, highest: sequence });
        entry.highest = sequence;
        entry.seen.add(sequence);
        for (const seen of entry.seen) if (seen <= sequence - REPLAY_WINDOW) entry.seen.delete(seen);
        devices.set(device.id, entry);
        return Admission.ACCEPTED;
      }
      if (sequence <= entry.floor || sequence <= entry.highest - REPLAY_WINDOW || entry.seen.has(sequence)) return Admission.REPLAYED;
      entry.seen.add(sequence);
      return Admission.ACCEPTED;
    },
  });
}
