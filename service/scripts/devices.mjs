#!/usr/bin/env node
import { parseArgs } from 'node:util';
import { ConfigError, Default, readConfig } from '../src/config.js';
import { addDevice, DeviceError, listDevices, revokeDevice, rotateDevice } from '../src/devices.js';
import { encodeKey } from '../src/envelope.js';
import { loadServiceKey } from '../src/service-key.js';

const Command = Object.freeze({ ADD: 'add', LIST: 'list', ROTATE: 'rotate', REVOKE: 'revoke' });
const ORIGIN = 'origin';
const DEFAULT_ORIGIN = `http://127.0.0.1:${Default.PORT}`;
const NO_DATE = '-';
const COLUMN = '\t';
const ARGUMENT_ERROR = 'ERR_PARSE_ARGS_';

const Text = Object.freeze({
  USAGE: [
    'Usage: npm run device -- <command>',
    `  ${Command.ADD} <name> [--${ORIGIN} <origin>]     add a device and write its pairing file to standard output`,
    `  ${Command.LIST}                               list the devices`,
    `  ${Command.ROTATE} <id> [--${ORIGIN} <origin>]    give the device a new token and write its new pairing file`,
    `  ${Command.REVOKE} <id>                        remove the device`,
  ].join('\n'),
  added: (device) => `Added ${device.id} (${device.name}). Push the pairing file to the phone, then delete it.`,
  rotated: (device) => `Rotated ${device.id} (${device.name}). Its old token no longer works.`,
  revoked: (id) => `Revoked ${id}.`,
  failed: (message) => `alamos-service: ${message}`,
});

function pairing(origin, device, token, serviceKey) {
  return JSON.stringify({ origin, device: device.id, token, serviceKey: encodeKey(serviceKey.publicKey) });
}

function run(argv) {
  const { values, positionals } = parseArgs({ args: argv, allowPositionals: true, options: { [ORIGIN]: { type: 'string' } } });
  const [command, argument] = positionals;
  const config = readConfig(process.env);
  const { devices } = config;
  const origin = values[ORIGIN] ?? DEFAULT_ORIGIN;
  if (command === Command.ADD && argument) {
    const serviceKey = loadServiceKey(config.serviceKey);
    const { device, token } = addDevice(devices, argument);
    console.log(pairing(origin, device, token, serviceKey));
    console.error(Text.added(device));
    return 0;
  }
  if (command === Command.LIST && !argument) {
    for (const device of listDevices(devices)) console.log([device.id, device.name, device.created, device.rotated ?? NO_DATE].join(COLUMN));
    return 0;
  }
  if (command === Command.ROTATE && argument) {
    const serviceKey = loadServiceKey(config.serviceKey);
    const { device, token } = rotateDevice(devices, argument);
    console.log(pairing(origin, device, token, serviceKey));
    console.error(Text.rotated(device));
    return 0;
  }
  if (command === Command.REVOKE && argument) {
    console.error(Text.revoked(revokeDevice(devices, argument).id));
    return 0;
  }
  console.error(Text.USAGE);
  return 2;
}

try {
  process.exit(run(process.argv.slice(2)));
} catch (error) {
  if (!(error instanceof DeviceError || error instanceof ConfigError || String(error?.code).startsWith(ARGUMENT_ERROR))) throw error;
  console.error(Text.failed(error.message));
  process.exit(1);
}
