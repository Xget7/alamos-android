#!/usr/bin/env node
import { ConfigError, ProviderName, readConfig } from './config.js';
import { loadContract } from './contract.js';
import { openRegistry } from './devices.js';
import { createService } from './http.js';
import { openLinkState } from './link-state.js';
import { loadServiceKey } from './service-key.js';
import { claudeProvider } from './providers/claude.js';
import { mockProvider } from './providers/mock.js';

const providers = Object.freeze({
  [ProviderName.CLAUDE]: claudeProvider,
  [ProviderName.MOCK]: mockProvider,
});

const Text = Object.freeze({
  listening: (config, address) => `alamos-service: provider ${config.provider}, answer model ${config.answerModel}, planner model ${config.plannerModel}, listening on ${config.tls ? 'https' : 'http'}://${address}`,
  configError: (message) => `alamos-service: ${message}`,
});

function hostPort(address) {
  return address.family === 'IPv6' ? `[${address.address}]:${address.port}` : `${address.address}:${address.port}`;
}

let config;
try {
  config = readConfig(process.env);
} catch (error) {
  if (!(error instanceof ConfigError)) throw error;
  console.error(Text.configError(error.message));
  process.exit(1);
}

const server = createService({
  config,
  provider: providers[config.provider](),
  contract: loadContract(),
  devices: openRegistry(config.devices),
  linkState: openLinkState(config.linkState),
  serviceKey: loadServiceKey(config.serviceKey),
  log: (line) => console.error(line),
});
server.listen(config.port, config.host, () => console.error(Text.listening(config, hostPort(server.address()))));
