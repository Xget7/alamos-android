import { ErrorCode, Status } from './wire.js';

export const ErrorText = Object.freeze({
  MISSING_KEY: 'The backend has no working model credentials.',
  TIMEOUT: 'The model did not answer in time.',
  REFUSED: 'The model refused the request.',
  TRUNCATED: 'The model answer is cut at the token limit.',
  BAD_PLAN: 'The planner did not write a valid plan.',
  UNAUTHORIZED: 'The request does not come from a paired device.',
  REPLAYED: 'The request repeats a sequence number of this device.',
  BAD_ENVELOPE: 'The envelope headers are missing or not valid.',
  TOO_LARGE: 'The request body is larger than 256 KiB.',
  NOT_FOUND: 'The backend has no such endpoint.',
  METHOD_NOT_ALLOWED: 'The endpoint does not accept this method.',
  UNSUPPORTED_MEDIA_TYPE: 'The request body must be application/octet-stream.',
  NOT_JSON: 'The request body is not a JSON object.',
  PROVIDER_ERROR: 'The model provider returned an error.',
  USAGE_LIMIT: 'The model provider account reached its usage limit.',
  BAD_ANSWER: 'The model answer does not follow the contract.',
  INTERNAL: 'The backend failed.',
});

export class ServiceError extends Error {
  constructor(code, status, message) {
    super(message);
    this.code = code;
    this.status = status;
  }
}

export class AbortedError extends Error {}

export const serviceErrors = Object.freeze({
  missingKey: () => new ServiceError(ErrorCode.MISSING_KEY, Status.BAD_GATEWAY, ErrorText.MISSING_KEY),
  timeout: () => new ServiceError(ErrorCode.TIMEOUT, Status.GATEWAY_TIMEOUT, ErrorText.TIMEOUT),
  refused: () => new ServiceError(ErrorCode.REFUSED, Status.BAD_GATEWAY, ErrorText.REFUSED),
  truncated: () => new ServiceError(ErrorCode.TRUNCATED, Status.BAD_GATEWAY, ErrorText.TRUNCATED),
  badPlan: (detail) => new ServiceError(ErrorCode.BAD_PLAN, Status.BAD_GATEWAY, `${ErrorText.BAD_PLAN} ${detail}`),
  unauthorized: () => new ServiceError(ErrorCode.UNAUTHORIZED, Status.UNAUTHORIZED, ErrorText.UNAUTHORIZED),
  replayed: () => new ServiceError(ErrorCode.REPLAYED, Status.CONFLICT, ErrorText.REPLAYED),
  tooLarge: () => new ServiceError(ErrorCode.TOO_LARGE, Status.TOO_LARGE, ErrorText.TOO_LARGE),
  notFound: () => new ServiceError(ErrorCode.NOT_FOUND, Status.NOT_FOUND, ErrorText.NOT_FOUND),
  methodNotAllowed: () => new ServiceError(ErrorCode.METHOD_NOT_ALLOWED, Status.METHOD_NOT_ALLOWED, ErrorText.METHOD_NOT_ALLOWED),
  unsupportedMediaType: () => new ServiceError(ErrorCode.UNSUPPORTED_MEDIA_TYPE, Status.UNSUPPORTED_MEDIA_TYPE, ErrorText.UNSUPPORTED_MEDIA_TYPE),
  badEnvelope: () => new ServiceError(ErrorCode.BAD_REQUEST, Status.BAD_REQUEST, ErrorText.BAD_ENVELOPE),
  badRequest: (message) => new ServiceError(ErrorCode.BAD_REQUEST, Status.BAD_REQUEST, message),
  providerError: (status) => new ServiceError(ErrorCode.PROVIDER_ERROR, status, ErrorText.PROVIDER_ERROR),
  usageLimit: () => new ServiceError(ErrorCode.USAGE_LIMIT, Status.UNAVAILABLE, ErrorText.USAGE_LIMIT),
  badAnswer: (detail) => new ServiceError(ErrorCode.BAD_ANSWER, Status.BAD_GATEWAY, `${ErrorText.BAD_ANSWER} ${detail}`),
  internal: () => new ServiceError(ErrorCode.INTERNAL, Status.INTERNAL, ErrorText.INTERNAL),
});
