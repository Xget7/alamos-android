export const Endpoint = Object.freeze({
  SESSION: '/session',
  HEALTH: '/healthz',
  TURN: '/turn',
  REPAIR_STEP: '/repair-step',
  VERIFY: '/verify',
  EXECUTE_STEP: '/execute-step',
  CHECK: '/check',
});

export const ErrorCode = Object.freeze({
  MISSING_KEY: 'missing_key',
  TIMEOUT: 'timeout',
  REFUSED: 'refused',
  TRUNCATED: 'truncated',
  BAD_PLAN: 'bad_plan',
  UNAUTHORIZED: 'unauthorized',
  REPLAYED: 'replayed',
  BAD_REQUEST: 'bad_request',
  TOO_LARGE: 'too_large',
  NOT_FOUND: 'not_found',
  METHOD_NOT_ALLOWED: 'method_not_allowed',
  UNSUPPORTED_MEDIA_TYPE: 'unsupported_media_type',
  PROVIDER_ERROR: 'provider_error',
  USAGE_LIMIT: 'usage_limit',
  BAD_ANSWER: 'bad_answer',
  INTERNAL: 'internal',
});

export const Status = Object.freeze({
  OK: 200,
  BAD_REQUEST: 400,
  UNAUTHORIZED: 401,
  NOT_FOUND: 404,
  CONFLICT: 409,
  METHOD_NOT_ALLOWED: 405,
  TOO_LARGE: 413,
  UNSUPPORTED_MEDIA_TYPE: 415,
  INTERNAL: 500,
  BAD_GATEWAY: 502,
  UNAVAILABLE: 503,
  GATEWAY_TIMEOUT: 504,
});

export const Http = Object.freeze({
  GET: 'GET',
  POST: 'POST',
  CONTENT_TYPE: 'content-type',
  CONTENT_LENGTH: 'content-length',
  ACCEPT: 'accept',
  CACHE_CONTROL: 'cache-control',
  NO_CACHE: 'no-cache',
  JSON: 'application/json',
  OCTET_STREAM: 'application/octet-stream',
  JSON_UTF8: 'application/json; charset=utf-8',
  EVENT_STREAM: 'text/event-stream',
  EVENT_STREAM_UTF8: 'text/event-stream; charset=utf-8',
  MEDIA_TYPE_PARAMETER: ';',
  BASE64URL: 'base64url',
  UTF8: 'utf8',
});

export const EnvelopeHeader = Object.freeze({
  DEVICE: 'alamos-device',
  DEVICE_KEY: 'alamos-device-key',
  SEQUENCE: 'alamos-sequence',
  ENC: 'alamos-enc',
});

export const Limit = Object.freeze({
  REQUEST_BYTES: 256 * 1024,
  ANSWER_BYTES: 512 * 1024,
  EVENT_BYTES: 512 * 1024,
  ERROR_BYTES: 16 * 1024,
  STREAM_BYTES: 8 * 1024 * 1024,
  ROUNDS: 16,
  SUMMARY_CHARACTERS: 300,
  PLAN_ATTEMPTS: 2,
});

export const ProviderTimeoutMs = Object.freeze({
  [Endpoint.TURN]: 100000,
  [Endpoint.CHECK]: 30000,
  [Endpoint.REPAIR_STEP]: 9000,
  [Endpoint.EXECUTE_STEP]: 9000,
  [Endpoint.VERIFY]: 1800,
});

export const Turn = Object.freeze({
  REQUEST_PREFIX: 'TURN:',
  CHUNK_OBJECT: 'chat.completion.chunk',
  DONE: '[DONE]',
  ASSISTANT: 'assistant',
  USER: 'user',
  TOOL: 'tool',
  SYSTEM: 'system',
  RUN_REPORT: 'run_report',
  FUNCTION: 'function',
  FIRST_CHOICE: 0,
});

export const Finish = Object.freeze({
  STOP: 'stop',
  TOOL_CALLS: 'tool_calls',
  LENGTH: 'length',
});

export const Tool = Object.freeze({
  START_TASK: 'start_task',
  STOP_TASK: 'stop_task',
  BROWSER_OPEN: 'browser_open',
  BROWSER_FOLLOW: 'browser_follow',
  RESOLVE_APPS: 'resolve_apps',
  PLAN_TASK: 'plan_task',
});

export const Step = Object.freeze({
  OPEN: 'open',
  CALL: 'call',
  SHOW: 'show',
  ESCALATE: 'escalate',
});

export const Verdict = Object.freeze({
  MATCH: 'match',
  MISMATCH: 'mismatch',
  UNCERTAIN: 'uncertain',
});

export const CheckStatus = Object.freeze({
  CONFIRMED: 'confirmed',
  NOT_CONFIRMED: 'not_confirmed',
  UNCHECKED: 'unchecked',
});

export const RunOutcome = Object.freeze({
  DONE: 'done',
});

export const WIRE_PLAN_VERSION = 1;
export const JPEG = 'image/jpeg';

export const Job = Object.freeze({
  PLAN: 'plan',
  REPAIR: 'repair',
  VERIFY: 'verify',
  EXECUTE: 'execute',
  CHECK: 'check',
});
