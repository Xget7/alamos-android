import { Prompt, Label } from './prompts.js';
import { Tool, Turn } from './wire.js';

const STATE_ENCODING = 'base64url';
const Block = Object.freeze({
  TEXT: 'text',
  TOOL_USE: 'tool_use',
  TOOL_RESULT: 'tool_result',
  THINKING: 'thinking',
  REDACTED_THINKING: 'redacted_thinking',
});
const INPUT_FIELDS = Object.freeze({
  [Block.TEXT]: ['type', 'text'],
  [Block.THINKING]: ['type', 'thinking', 'signature'],
  [Block.REDACTED_THINKING]: ['type', 'data'],
  [Block.TOOL_USE]: ['type', 'id', 'name', 'input'],
});
const Field = Object.freeze({
  TITLE: 'title',
  DESCRIPTION: 'description',
  GOAL: 'goal',
  PLAN: 'plan',
  TASK: 'task',
  RESOLVED_APPS: 'resolvedApps',
  PACKAGE: 'package',
  LABEL: 'label',
});

const PHONE_TOOL_TEXT = Object.freeze({
  [Tool.STOP_TASK]: Prompt.STOP_TASK,
  [Tool.BROWSER_OPEN]: Prompt.BROWSER_OPEN,
  [Tool.BROWSER_FOLLOW]: Prompt.BROWSER_FOLLOW,
});

export { Block };

function parseJson(text) {
  try {
    return JSON.parse(text);
  } catch {
    return null;
  }
}

export function inputBlocks(content) {
  return content
    .filter((block) => INPUT_FIELDS[block.type])
    .map((block) => Object.fromEntries(INPUT_FIELDS[block.type].map((field) => [field, block[field]])));
}

export function encodeState(content) {
  return Buffer.from(JSON.stringify(inputBlocks(content)), 'utf8').toString(STATE_ENCODING);
}

function decodeState(state) {
  if (typeof state !== 'string') return null;
  const content = parseJson(Buffer.from(state, STATE_ENCODING).toString('utf8'));
  return Array.isArray(content) && content.every((block) => block && INPUT_FIELDS[block.type]) ? inputBlocks(content) : null;
}

function rebuiltContent(message) {
  const content = [];
  if (typeof message.content === 'string' && message.content !== '') content.push({ type: Block.TEXT, text: message.content });
  for (const call of message.tool_calls ?? []) {
    const input = parseJson(call.function.arguments) ?? {};
    if (call.function.name === Tool.START_TASK) {
      content.push({
        type: Block.TOOL_USE,
        id: call.id,
        name: Tool.PLAN_TASK,
        input: { [Field.TITLE]: input[Field.TITLE], [Field.DESCRIPTION]: input[Field.DESCRIPTION], [Field.GOAL]: input[Field.PLAN]?.[Field.TASK] ?? '' },
      });
    } else {
      content.push({ type: Block.TOOL_USE, id: call.id, name: call.function.name, input });
    }
  }
  return content;
}

export function toProviderMessages(messages) {
  const out = [];
  const push = (role, blocks) => {
    const last = out.at(-1);
    if (last && last.role === role) last.content.push(...blocks);
    else out.push({ role, content: [...blocks] });
  };
  for (const message of messages) {
    if (message.role === Turn.USER) push(Turn.USER, [{ type: Block.TEXT, text: message.content }]);
    if (message.role === Turn.SYSTEM) push(Turn.USER, [{ type: Block.TEXT, text: `${Label.RUN_REPORT}: ${message.content}` }]);
    if (message.role === Turn.TOOL) push(Turn.USER, [{ type: Block.TOOL_RESULT, tool_use_id: message.tool_call_id, content: message.content }]);
    if (message.role === Turn.ASSISTANT) {
      const content = decodeState(message.state) ?? rebuiltContent(message);
      if (content.length > 0) push(Turn.ASSISTANT, content);
    }
  }
  return out;
}

export function toolNames(messages) {
  const names = new Map();
  for (const message of messages) {
    for (const call of message.tool_calls ?? []) names.set(call.id, call.function.name);
  }
  return names;
}

export function resolvedApps(messages) {
  const names = toolNames(messages);
  const apps = new Map();
  for (const message of messages) {
    if (message.role !== Turn.TOOL || names.get(message.tool_call_id) !== Tool.RESOLVE_APPS) continue;
    for (const app of parseJson(message.content)?.[Field.RESOLVED_APPS] ?? []) {
      if (typeof app?.[Field.PACKAGE] === 'string') apps.set(app[Field.PACKAGE], { package: app[Field.PACKAGE], label: String(app[Field.LABEL] ?? '') });
    }
  }
  return [...apps.values()];
}

export function userText(messages) {
  return messages.filter((message) => message.role === Turn.USER).map((message) => message.content).join('\n');
}

export function answerTools(extension) {
  const readTools = extension.readTools.map((tool) => ({ name: tool.name, description: tool.description, input_schema: tool.input_schema }));
  const phoneTools = new Map(extension.phoneTools.map((tool) => [tool.name, tool.input_schema]));
  const startTask = phoneTools.get(Tool.START_TASK).properties;
  const planTask = {
    name: Tool.PLAN_TASK,
    description: Prompt.PLAN_TASK,
    input_schema: {
      type: 'object',
      properties: {
        [Field.TITLE]: { ...startTask[Field.TITLE], description: Prompt.PLAN_TITLE },
        [Field.DESCRIPTION]: { ...startTask[Field.DESCRIPTION], description: Prompt.PLAN_DESCRIPTION },
        [Field.GOAL]: { type: 'string', description: Prompt.PLAN_GOAL },
      },
      required: [Field.TITLE, Field.DESCRIPTION, Field.GOAL],
      additionalProperties: false,
    },
  };
  const forwarded = Object.entries(PHONE_TOOL_TEXT).map(([name, description]) => ({ name, description, input_schema: phoneTools.get(name) }));
  return [...readTools, ...forwarded, planTask];
}

export const PlanTaskField = Field;
