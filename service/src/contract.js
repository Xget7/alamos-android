import { readFileSync } from 'node:fs';
import Ajv2020 from 'ajv/dist/2020.js';
import { parse } from 'yaml';

const API_DIRECTORY = new URL('../../docs/api/', import.meta.url);
const LANGUAGE_FILE = 'command-language.json';
const OPENAPI_FILE = 'alamos-service.openapi.yaml';
const OPENAPI_ID = 'alamos-service';
const COMPONENT_PATH = '#/components/schemas/';
const LANGUAGE_EXTENSION = 'x-alamos';
const PLAN = 'plan';
const REPAIR_ANSWER = 'repairAnswer';

export const Schema = Object.freeze({
  TURN_REQUEST: 'TurnRequest',
  TURN_CHUNK: 'TurnChunk',
  STREAM_ERROR: 'StreamError',
  ERROR_BODY: 'ErrorBody',
  HEALTH: 'Health',
  REPAIR_REQUEST: 'RepairRequest',
  REPAIR_ANSWER: 'RepairAnswer',
  VERIFY_REQUEST: 'VerifyRequest',
  VERIFY_ANSWER: 'VerifyAnswer',
  EXECUTE_STEP_REQUEST: 'ExecuteStepRequest',
  EXECUTE_STEP_ANSWER: 'ExecuteStepAnswer',
  CHECK_REQUEST: 'CheckRequest',
  CHECK_ANSWER: 'CheckAnswer',
});

function describe(errors) {
  return (errors ?? []).slice(0, 3).map((error) => `${error.instancePath || '/'} ${error.message}`).join('; ');
}

export function loadContract() {
  const language = JSON.parse(readFileSync(new URL(LANGUAGE_FILE, API_DIRECTORY), 'utf8'));
  const openapi = parse(readFileSync(new URL(OPENAPI_FILE, API_DIRECTORY), 'utf8'));
  const ajv = new Ajv2020({ strict: false, allErrors: true });
  ajv.addSchema(language);
  ajv.addSchema(openapi, OPENAPI_ID);
  const compiled = new Map();
  const validator = (ref) => {
    if (!compiled.has(ref)) compiled.set(ref, ajv.getSchema(ref));
    return compiled.get(ref);
  };
  const check = (ref, value) => {
    const validate = validator(ref);
    return validate(value) ? null : describe(validate.errors);
  };
  const extension = language[LANGUAGE_EXTENSION];
  return Object.freeze({
    language,
    openapi,
    extension,
    planSchema: language.$defs[PLAN],
    repairAnswerSchema: language.$defs[REPAIR_ANSWER],
    component: (name, value) => check(`${OPENAPI_ID}${COMPONENT_PATH}${name}`, value),
    plan: (value) => check(`${LANGUAGE_FILE}#/$defs/${PLAN}`, value),
    repairAnswer: (value) => check(`${LANGUAGE_FILE}#/$defs/${REPAIR_ANSWER}`, value),
    schema: (schema, value) => {
      const validate = ajv.compile(schema);
      return validate(value) ? null : describe(validate.errors);
    },
  });
}
