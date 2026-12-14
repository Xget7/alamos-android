import { Block } from '../conversation.js';
import { CheckStatus, Job, RunOutcome, Step, Tool, Turn, Verdict, WIRE_PLAN_VERSION } from '../wire.js';

export const MOCK_MODEL = 'mock';

const StopReason = Object.freeze({
  END_TURN: 'end_turn',
  TOOL_USE: 'tool_use',
});
const OPEN_REQUEST = /^\s*(?:open|abr[ií]|abre|abrir)\s+(.+?)[.!]?\s*$/i;
const STOP_REQUEST = /^\s*(?:stop|par[aá]|detener)\b/i;
const TOOL_ID_PREFIX = 'toolu_mock_';
const MAIN_SCREEN = 'main';
const OPEN_ID = 'app';
const SHOW_ID = 'give';
const MAX_SENTENCE = 120;
const ESCALATE_CAUSE = 'no_way';
const USAGE = Object.freeze({ input_tokens: 0, output_tokens: 0 });

const Text = Object.freeze({
  answer: (request) => `Mock answer: ${request}`,
  noApp: 'No installed app matches the request.',
  taskEnded: (status) => `The task ended with the status ${status}.`,
  toolDone: 'The tool call ended.',
  openTitle: (label) => `Open ${label}`,
  openDescription: (label) => `Open ${label} and show it on the main screen.`,
  openGoal: (label) => `Open ${label}.`,
  showPurpose: (label) => `Show ${label} on the main screen.`,
  checked: (outcome) => `The run ended with the outcome ${outcome}.`,
});

function sentence(text) {
  return text.length <= MAX_SENTENCE ? text : text.slice(0, MAX_SENTENCE);
}

function parseJson(text) {
  try {
    return JSON.parse(text);
  } catch {
    return null;
  }
}

function lastUserBlock(messages) {
  return messages.at(-1)?.content.at(-1) ?? null;
}

function toolUse(messages, id) {
  for (const message of messages) {
    if (message.role !== Turn.ASSISTANT) continue;
    const found = message.content.find((block) => block.type === Block.TOOL_USE && block.id === id);
    if (found) return found;
  }
  return null;
}

function reply(text, onText) {
  const words = text.split(' ');
  const middle = Math.ceil(words.length / 2);
  for (const part of [words.slice(0, middle).join(' '), ` ${words.slice(middle).join(' ')}`]) {
    if (part.trim() !== '') onText(part);
  }
  return { content: [{ type: Block.TEXT, text }], stopReason: StopReason.END_TURN, usage: USAGE, model: MOCK_MODEL };
}

function call(messages, name, input) {
  return {
    content: [{ type: Block.TOOL_USE, id: `${TOOL_ID_PREFIX}${messages.length}`, name, input }],
    stopReason: StopReason.TOOL_USE,
    usage: USAGE,
    model: MOCK_MODEL,
  };
}

function converse({ messages, onText }) {
  const block = lastUserBlock(messages);
  if (block?.type === Block.TOOL_RESULT) {
    const used = toolUse(messages, block.tool_use_id);
    const result = parseJson(block.content) ?? {};
    if (used?.name === Tool.RESOLVE_APPS) {
      const app = result.resolvedApps?.[0];
      if (!app) return reply(Text.noApp, onText);
      return call(messages, Tool.PLAN_TASK, { title: Text.openTitle(app.label), description: Text.openDescription(app.label), goal: Text.openGoal(app.label) });
    }
    if (used?.name === Tool.PLAN_TASK) return reply(Text.taskEnded(result.status), onText);
    return reply(Text.toolDone, onText);
  }
  const text = block?.text ?? '';
  const open = OPEN_REQUEST.exec(text);
  if (open) return call(messages, Tool.RESOLVE_APPS, { names: [open[1]] });
  if (STOP_REQUEST.test(text)) return call(messages, Tool.STOP_TASK, {});
  return reply(Text.answer(text), onText);
}

function plan({ apps }) {
  const app = apps[0];
  const label = app.label || app.package;
  return {
    v: WIRE_PLAN_VERSION,
    task: sentence(Text.openGoal(label)),
    steps: [
      { do: Step.OPEN, id: OPEN_ID, app: app.package, screen: MAIN_SCREEN, after: [], purpose: sentence(Text.openGoal(label)) },
      { do: Step.SHOW, id: SHOW_ID, screen: MAIN_SCREEN, after: [], purpose: sentence(Text.showPurpose(label)) },
    ],
  };
}

const generators = Object.freeze({
  [Job.PLAN]: plan,
  [Job.REPAIR]: () => ({ step: { do: Step.ESCALATE, why: ESCALATE_CAUSE } }),
  [Job.VERIFY]: () => ({ verdict: Verdict.UNCERTAIN }),
  [Job.EXECUTE]: ({ actions }) => ({ action: actions[0] }),
  [Job.CHECK]: ({ run }) => ({
    status: run.outcome === RunOutcome.DONE ? CheckStatus.CONFIRMED : CheckStatus.NOT_CONFIRMED,
    summary: Text.checked(run.outcome),
  }),
});

export function mockProvider() {
  return Object.freeze({
    async converse(request) {
      return converse(request);
    },
    async generate({ job, input }) {
      return { value: generators[job](input), model: MOCK_MODEL };
    },
  });
}
