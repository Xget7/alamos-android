#!/usr/bin/env node
import { readFileSync } from 'node:fs';
import { X25519 } from '../src/envelope.js';
import { http2Client } from './http2-client.js';
import { linkClient } from './link-client.js';
import { loadContract } from '../src/contract.js';
import { contractChecks } from './contract-checks.js';

const USAGE = 'Usage: node scripts/contract-check.mjs <new dedicated pairing file>';

const [file] = process.argv.slice(2);
if (!file) {
  console.error(USAGE);
  process.exit(2);
}

const pairing = JSON.parse(readFileSync(file, 'utf8'));
let sequence = 0;
const channel = new URL(pairing.origin).protocol === 'https:' ? await http2Client(pairing.origin) : null;
const http = linkClient({ fetch: channel?.fetch, baseUrl: pairing.origin, pairing, deviceKey: X25519.generate(), nextSequence: () => ++sequence });
const contract = loadContract();
let failed = 0;
for (const check of contractChecks({ http, contract })) {
  try {
    await check.run();
    console.log(`ok - ${check.name}`);
  } catch (error) {
    failed += 1;
    console.log(`not ok - ${check.name}: ${error.message}`);
  }
}
channel?.close();
console.log(failed === 0 ? 'The backend follows the contract.' : `${failed} checks failed.`);
process.exit(failed === 0 ? 0 : 1);
