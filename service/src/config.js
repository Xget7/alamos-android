import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { DEVICES_FILE } from './devices.js';
import { LINK_STATE_FILE } from './link-state.js';
import { SERVICE_KEY_FILE } from './service-key.js';

export const Env = Object.freeze({
  PROVIDER: 'ALAMOS_PROVIDER',
  HOST: 'ALAMOS_SERVICE_HOST',
  PORT: 'ALAMOS_SERVICE_PORT',
  TLS_CERT: 'ALAMOS_TLS_CERT',
  TLS_KEY: 'ALAMOS_TLS_KEY',
  STATE: 'ALAMOS_SERVICE_STATE',
  ANSWER_MODEL: 'ALAMOS_ANSWER_MODEL',
  PLANNER_MODEL: 'ALAMOS_PLANNER_MODEL',
});

export const ProviderName = Object.freeze({
  CLAUDE: 'claude',
  MOCK: 'mock',
});

export const Default = Object.freeze({
  PROVIDER: ProviderName.CLAUDE,
  HOST: '127.0.0.1',
  PORT: 8787,
  STATE: fileURLToPath(new URL('../state/', import.meta.url)),
  ANSWER_MODEL: 'claude-sonnet-5-5',
  PLANNER_MODEL: 'claude-opus-5-5',
});

const MAX_PORT = 65535;

const ConfigText = Object.freeze({
  PROVIDER: `${Env.PROVIDER} must be ${Object.values(ProviderName).join(' or ')}.`,
  PORT: `${Env.PORT} must be a whole number from 0 to ${MAX_PORT}.`,
});

export class ConfigError extends Error {}

function choice(value, allowed, message) {
  if (!Object.values(allowed).includes(value)) throw new ConfigError(message);
  return value;
}

export function readConfig(env) {
  const provider = choice(env[Env.PROVIDER] || Default.PROVIDER, ProviderName, ConfigText.PROVIDER);
  const host = env[Env.HOST] || Default.HOST;
  const portText = env[Env.PORT] || String(Default.PORT);
  const port = Number(portText);
  if (!/^\d+$/.test(portText) || port > MAX_PORT) throw new ConfigError(ConfigText.PORT);
  const state = env[Env.STATE] || Default.STATE;
  const cert = env[Env.TLS_CERT];
  const key = env[Env.TLS_KEY];
  if (Boolean(cert) !== Boolean(key)) throw new ConfigError('Configure both ALAMOS_TLS_CERT and ALAMOS_TLS_KEY.');
  if (!cert && !['127.0.0.1', '::1'].includes(host)) throw new ConfigError('A network listener requires a TLS certificate and key.');
  return Object.freeze({
    tls: cert ? { cert, key } : null,
    provider,
    host,
    port,
    devices: join(state, DEVICES_FILE),
    linkState: join(state, LINK_STATE_FILE),
    serviceKey: join(state, SERVICE_KEY_FILE),
    answerModel: env[Env.ANSWER_MODEL] || Default.ANSWER_MODEL,
    plannerModel: env[Env.PLANNER_MODEL] || Default.PLANNER_MODEL,
  });
}
