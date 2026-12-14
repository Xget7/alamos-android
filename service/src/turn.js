import { Block, encodeState, PlanTaskField, resolvedApps, toProviderMessages, userText } from './conversation.js';
import { serviceErrors } from './errors.js';
import { Label, Prompt, sections } from './prompts.js';
import { Endpoint, Finish, Job, Limit, ProviderTimeoutMs, Step, Tool } from './wire.js';

const StopReason = Object.freeze({
  REFUSAL: 'refusal',
  MAX_TOKENS: 'max_tokens',
});
const VOICE = 'voice';
const PlanText = Object.freeze({
  NO_APP: 'No resolved app or offered function is in the session. Call resolve_apps first.',
  FIRST_STEP: 'The first step must be open or call.',
  UNKNOWN_APP: (app) => `The package ${app} is not a resolved app.`,
  UNKNOWN_FUNCTION: (app, id) => `The function ${app}/${id} is not offered.`,
  SEPARATOR: '; ',
});

function contextText(request) {
  const context = request.context;
  return sections(
    [Label.INPUT_SOURCE, context.inputSource],
    [Label.LOCALE, context.locale],
    [Label.TIME_ZONE, context.timeZone],
    [Label.LOCAL_TIME, context.localTime],
    [Label.FOREGROUND_APP, context.foregroundApp ?? ''],
    context.allowAll ? [Label.ALLOW_ALL, Label.ON] : null,
    [Label.DEVICE_STATE, context.deviceState],
    [Label.NOTIFICATIONS, context.notifications],
    [Label.SCREEN, context.screen],
    request.functions?.length ? [Label.FUNCTIONS, request.functions] : null,
  );
}

function planErrors(plan, apps, functions, contract) {
  const schema = contract.plan(plan);
  if (schema) return schema;
  const errors = [];
  const packages = new Set(apps.map((app) => app.package));
  const offered = new Set(functions.map((entry) => `${entry.app}/${entry.id}`));
  if (![Step.OPEN, Step.CALL].includes(plan.steps[0]?.do)) errors.push(PlanText.FIRST_STEP);
  for (const step of plan.steps) {
    if (step.do === Step.OPEN && !packages.has(step.app)) errors.push(PlanText.UNKNOWN_APP(step.app));
    if (step.do === Step.CALL && !offered.has(`${step.app}/${step.function}`)) errors.push(PlanText.UNKNOWN_FUNCTION(step.app, step.function));
  }
  return errors.length ? errors.join(PlanText.SEPARATOR) : null;
}

async function startTask(use, request, { provider, contract, config, tools, sink, signal }) {
  const tool = tools.find((entry) => entry.name === Tool.PLAN_TASK);
  const invalid = contract.schema(tool.input_schema, use.input);
  if (invalid) throw serviceErrors.badPlan(invalid);
  const { title, description, goal } = use.input;
  const apps = resolvedApps(request.messages);
  const functions = request.functions ?? [];
  if (apps.length === 0 && functions.length === 0) throw serviceErrors.badPlan(PlanText.NO_APP);
  const system = [`${Prompt.PLANNER}\n\n${contract.extension.table}`];
  let errors = null;
  for (let attempt = 0; attempt < Limit.PLAN_ATTEMPTS; attempt += 1) {
    sink.keepAlive();
    const text = sections(
      [Label.REQUEST, userText(request.messages)],
      [Label.TITLE, title],
      [Label.GOAL, goal],
      [Label.APPS, apps],
      functions.length ? [Label.FUNCTIONS, functions] : null,
      [Label.FOREGROUND_APP, request.context.foregroundApp ?? ''],
      [Label.SCREEN, request.context.screen],
      errors ? [Label.ERRORS, errors] : null,
    );
    const { value } = await provider.generate({
      job: Job.PLAN,
      model: config.plannerModel,
      system,
      content: [{ type: Block.TEXT, text }],
      schema: contract.planSchema,
      think: true,
      input: { title, goal, apps, functions, errors },
      signal,
      timeout: ProviderTimeoutMs[Endpoint.TURN],
    });
    errors = planErrors(value, apps, functions, contract);
    if (!errors) {
      return { id: use.id, name: Tool.START_TASK, arguments: JSON.stringify({ [PlanTaskField.TITLE]: title, [PlanTaskField.DESCRIPTION]: description, [PlanTaskField.PLAN]: value }) };
    }
  }
  throw serviceErrors.badPlan(errors);
}

export async function runTurn(request, dependencies) {
  const { provider, config, tools, sink, signal } = dependencies;
  const system = [Prompt.TURN, request.context.inputSource === VOICE ? `${Prompt.VOICE}\n\n${contextText(request)}` : contextText(request)];
  sink.start();
  const reply = await provider.converse({
    model: config.answerModel,
    system,
    messages: toProviderMessages(request.messages),
    tools,
    onText: (text) => sink.text(text),
    signal,
    timeout: ProviderTimeoutMs[Endpoint.TURN],
  });
  if (reply.stopReason === StopReason.REFUSAL) throw serviceErrors.refused();
  const state = encodeState(reply.content);
  if (reply.stopReason === StopReason.MAX_TOKENS) {
    sink.finish({ calls: [], finish: Finish.LENGTH, state, usage: reply.usage, model: reply.model });
    return;
  }
  const calls = [];
  for (const block of reply.content) {
    if (block.type !== Block.TOOL_USE) continue;
    if (block.name === Tool.PLAN_TASK) calls.push(await startTask(block, request, dependencies));
    else calls.push({ id: block.id, name: block.name, arguments: JSON.stringify(block.input ?? {}) });
  }
  sink.finish({ calls, finish: calls.length ? Finish.TOOL_CALLS : Finish.STOP, state, usage: reply.usage, model: reply.model });
}
