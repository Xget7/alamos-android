import { readFileSync } from 'node:fs';
import { randomUUID } from 'node:crypto';
import { Schema } from '../src/contract.js';
import { CheckStatus, Endpoint, Finish, Http, Limit, Step, Tool, Turn } from '../src/wire.js';

const FIXTURES = new URL('../test/fixtures/', import.meta.url);
const LINE_BREAK = /\r\n|\r|\n/;
const COMMENT = ':';
const DATA = 'data';
const SINGLE_LINE = /^[^\r\n]*\S[^\r\n]*$/;
const TITLE_LIMIT = 80;
const DESCRIPTION_LIMIT = 300;
const NOT_AVAILABLE = 'This tool is not available in the contract check.';
const NO_TASK = 'No task is running.';

export const Fixture = Object.freeze({
  TURN_CHAT: 'turn-chat.json',
  TURN_OPEN_APP: 'turn-open-app.json',
  RESOLVE_APPS: 'resolve-apps-settings.json',
  TASK_CONFIRMED: 'task-confirmed.json',
  REPAIR_STEP: 'repair-step.json',
  VERIFY: 'verify.json',
  EXECUTE_STEP: 'execute-step.json',
  CHECK: 'check.json',
});

export function fixture(name) {
  return JSON.parse(readFileSync(new URL(name, FIXTURES), 'utf8'));
}

class CheckFailure extends Error {}

function expect(condition, message) {
  if (!condition) throw new CheckFailure(message);
}

function expectValid(contract, schema, value, what) {
  const invalid = contract.component(schema, value);
  expect(!invalid, `${what} does not follow ${schema}: ${invalid}`);
}

export function parseEvents(text) {
  const events = [];
  let data = null;
  for (const line of text.split(LINE_BREAK)) {
    if (line === '') {
      if (data !== null) events.push(data.join('\n'));
      data = null;
      continue;
    }
    if (line.startsWith(COMMENT)) continue;
    const colon = line.indexOf(':');
    const field = colon < 0 ? line : line.slice(0, colon);
    if (field !== DATA) continue;
    const value = colon < 0 ? '' : line.slice(colon + 1).replace(/^ /, '');
    data = [...(data ?? []), value];
  }
  return events;
}

async function answer(contract, response, schema, what) {
  const type = response.headers.get(Http.CONTENT_TYPE) ?? '';
  expect(type.startsWith(Http.JSON), `${what} has the content type ${type}`);
  const text = await response.text();
  expect(Buffer.byteLength(text) <= Limit.ANSWER_BYTES, `${what} is larger than 512 KiB`);
  const body = JSON.parse(text);
  expectValid(contract, schema, body, what);
  return body;
}

async function round(contract, http, body) {
  const response = await http.post(Endpoint.TURN, body, { [Http.ACCEPT]: Http.EVENT_STREAM });
  if (response.status !== 200) {
    const error = await response.json().catch(() => null);
    throw new CheckFailure(`/turn answered ${response.status} ${JSON.stringify(error)}`);
  }
  const type = response.headers.get(Http.CONTENT_TYPE) ?? '';
  expect(type.startsWith(Http.EVENT_STREAM), `/turn has the content type ${type}`);
  const text = await response.text();
  expect(Buffer.byteLength(text) <= Limit.STREAM_BYTES, 'the stream is larger than 8 MiB');
  const events = parseEvents(text);
  expect(events.at(-1) === Turn.DONE, 'the stream does not end with [DONE]');
  expect(events.indexOf(Turn.DONE) === events.length - 1, 'an event comes after [DONE]');
  const result = { text: '', calls: [], finish: null, state: null };
  for (const data of events.slice(0, -1)) {
    expect(Buffer.byteLength(data) <= Limit.EVENT_BYTES, 'an event is larger than 512 KiB');
    const chunk = JSON.parse(data);
    if (chunk.error) {
      expectValid(contract, Schema.STREAM_ERROR, chunk, 'an error event');
      throw new CheckFailure(`/turn sent the error ${chunk.error.code}: ${chunk.error.message}`);
    }
    expectValid(contract, Schema.TURN_CHUNK, chunk, 'a chunk');
    expect(chunk.id === body.requestId, `a chunk has the id ${chunk.id}, not ${body.requestId}`);
    const choice = chunk.choices.find((entry) => entry.index === Turn.FIRST_CHOICE);
    const delta = choice?.delta ?? {};
    const late = result.finish !== null && (Boolean(delta.content) || Boolean(delta.tool_calls?.length) || Boolean(choice?.finish_reason));
    expect(!late, 'a chunk adds text, a tool call or a finish after the finish');
    result.text += delta.content ?? '';
    result.calls.push(...(delta.tool_calls ?? []));
    result.state = delta.state ?? result.state;
    result.finish = choice?.finish_reason ?? result.finish;
  }
  const ids = result.calls.map((call) => call.id);
  expect(new Set(ids).size === ids.length, 'a tool call id repeats');
  expect(result.finish !== null, 'the round has no finish_reason');
  expect((result.finish === Finish.TOOL_CALLS) === (result.calls.length > 0), `finish_reason ${result.finish} does not agree with ${result.calls.length} tool calls`);
  return result;
}

function checkStartTask(contract, call, resolved) {
  const input = JSON.parse(call.function.arguments);
  expect(typeof input.title === 'string' && input.title.length <= TITLE_LIMIT && SINGLE_LINE.test(input.title), 'start_task has a bad title');
  expect(typeof input.description === 'string' && input.description.length <= DESCRIPTION_LIMIT && SINGLE_LINE.test(input.description), 'start_task has a bad description');
  const invalid = contract.plan(input.plan);
  expect(!invalid, `the plan does not follow the plan schema: ${invalid}`);
  expect([Step.OPEN, Step.CALL].includes(input.plan.steps[0].do), 'the first step is not open or call');
  for (const step of input.plan.steps.filter((entry) => entry.do === Step.OPEN)) {
    expect(resolved.has(step.app), `the plan opens ${step.app}, which resolve_apps did not resolve`);
  }
  return input.plan;
}

export async function playTurn(contract, http, request) {
  const messages = [...request.messages];
  const resolved = new Set();
  const plans = [];
  const tools = [];
  for (let rounds = 1; rounds <= Limit.ROUNDS; rounds += 1) {
    const body = { ...request, requestId: `${Turn.REQUEST_PREFIX}${randomUUID()}`, messages };
    const result = await round(contract, http, body);
    messages.push({
      role: Turn.ASSISTANT,
      content: result.calls.length > 0 && result.text === '' ? null : result.text,
      ...(result.calls.length ? { tool_calls: result.calls.map(({ id, type, function: call }) => ({ id, type, function: call })) } : {}),
      ...(result.state !== null ? { state: result.state } : {}),
    });
    if (result.finish !== Finish.TOOL_CALLS) return { rounds, finish: result.finish, text: result.text, plans, tools, messages };
    for (const call of result.calls) {
      tools.push(call.function.name);
      let content;
      if (call.function.name === Tool.RESOLVE_APPS) {
        content = fixture(Fixture.RESOLVE_APPS);
        content.resolvedApps.forEach((app) => resolved.add(app.package));
      } else if (call.function.name === Tool.START_TASK) {
        plans.push(checkStartTask(contract, call, resolved));
        content = fixture(Fixture.TASK_CONFIRMED);
      } else if (call.function.name === Tool.STOP_TASK) {
        content = { ok: false, text: NO_TASK };
      } else {
        content = { ok: false, text: NOT_AVAILABLE };
      }
      messages.push({ role: Turn.TOOL, tool_call_id: call.id, content: JSON.stringify(content) });
    }
  }
  throw new CheckFailure('the turn did not end in 16 rounds');
}

export function contractChecks({ http, contract }) {
  const job = (name, endpoint, fixtureName, schema, more = () => {}) => ({
    name,
    run: async () => {
      const request = fixture(fixtureName);
      const response = await http.post(endpoint, request);
      expect(response.status === 200, `${endpoint} answered ${response.status} ${await response.clone().text()}`);
      const body = await answer(contract, response, schema, endpoint);
      expect(body.requestId === request.requestId, `${endpoint} answered the requestId ${body.requestId}`);
      more(body, request);
    },
  });
  return [
    {
      name: 'GET /healthz answers ok',
      run: async () => {
        const response = await http.get(Endpoint.HEALTH);
        expect(response.status === 200, `/healthz answered ${response.status}`);
        await answer(contract, response, Schema.HEALTH, Endpoint.HEALTH);
      },
    },
    {
      name: 'a request without an envelope gets an error body',
      run: async () => {
        const response = await http.unsealed(Endpoint.CHECK, fixture(Fixture.CHECK));
        expect(response.status === 415, `the request without a token answered ${response.status}`);
        await answer(contract, response, Schema.ERROR_BODY, 'the error');
      },
    },
    {
      name: 'a request that breaks the schema gets an error body',
      run: async () => {
        const response = await http.post(Endpoint.CHECK, { requestId: randomUUID() });
        expect(response.status >= 400 && response.status < 500, `the bad request answered ${response.status}`);
        await answer(contract, response, Schema.ERROR_BODY, 'the error');
      },
    },
    {
      name: 'POST /turn answers a chat message with text',
      run: async () => {
        const turn = await playTurn(contract, http, fixture(Fixture.TURN_CHAT));
        expect(turn.finish === Finish.STOP, `the chat turn ended with ${turn.finish}`);
        expect(turn.text.trim() !== '', 'the chat answer is empty');
      },
    },
    {
      name: 'POST /turn opens an app with resolve_apps and start_task',
      run: async () => {
        const turn = await playTurn(contract, http, fixture(Fixture.TURN_OPEN_APP));
        expect(turn.tools.includes(Tool.RESOLVE_APPS), 'the turn did not call resolve_apps');
        expect(turn.plans.length === 1, `the turn started ${turn.plans.length} tasks`);
        expect(turn.finish === Finish.STOP, `the turn ended with ${turn.finish}`);
      },
    },
    job('POST /repair-step answers one repair step', Endpoint.REPAIR_STEP, Fixture.REPAIR_STEP, Schema.REPAIR_ANSWER),
    job('POST /verify answers a verdict', Endpoint.VERIFY, Fixture.VERIFY, Schema.VERIFY_ANSWER),
    job('POST /execute-step answers one offered action', Endpoint.EXECUTE_STEP, Fixture.EXECUTE_STEP, Schema.EXECUTE_STEP_ANSWER, (body, request) => {
      expect(request.actions.includes(body.action), `the action ${body.action} is not offered`);
    }),
    job('POST /check answers a result check', Endpoint.CHECK, Fixture.CHECK, Schema.CHECK_ANSWER, (body) => {
      expect(body.confirmed === (body.status === CheckStatus.CONFIRMED), 'confirmed does not agree with status');
    }),
  ];
}
