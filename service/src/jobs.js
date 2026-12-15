import { Block } from './conversation.js';
import { serviceErrors } from './errors.js';
import { Label, Prompt, sections } from './prompts.js';
import { CheckStatus, Endpoint, Job, JPEG, Limit, ProviderTimeoutMs, Verdict } from './wire.js';

const BASE64 = 'base64';
const IMAGE = 'image';

function closed(properties) {
  return { type: 'object', properties, required: Object.keys(properties), additionalProperties: false };
}

const VERDICT_SCHEMA = closed({ verdict: { type: 'string', enum: Object.values(Verdict) } });
const CHECK_SCHEMA = closed({ status: { type: 'string', enum: Object.values(CheckStatus) }, summary: { type: 'string' } });
const actionSchema = (actions) => closed({ action: { type: 'string', enum: actions } });

function image(jpeg) {
  return { type: IMAGE, source: { type: BASE64, media_type: JPEG, data: jpeg } };
}

function text(value) {
  return { type: Block.TEXT, text: value };
}

async function generate(endpoint, job, request, { provider, config, signal }, fields) {
  const { value } = await provider.generate({
    job,
    model: config.answerModel,
    think: false,
    input: request,
    signal,
    timeout: ProviderTimeoutMs[endpoint],
    ...fields,
  });
  return value;
}

export async function repairStep(request, dependencies) {
  const { contract } = dependencies;
  const verbs = contract.extension.repairVerbs.map(({ name, description }) => ({ name, description }));
  const causes = contract.extension.causes.map(({ wire, meaning }) => `${wire}: ${meaning}`).join('\n');
  const value = await generate(Endpoint.REPAIR_STEP, Job.REPAIR, request, dependencies, {
    system: [`${Prompt.REPAIR}\n${JSON.stringify(verbs)}\n\n${sections([Label.CAUSES, causes])}`],
    content: [text(sections(
      [Label.TASK, request.task ?? ''],
      [Label.GOAL, request.goal],
      [Label.PURPOSE, request.purpose ?? ''],
      request.notifications ? [Label.NOTIFICATIONS, request.notifications] : null,
      [Label.STEP, request.step],
      [Label.CAUSE, request.cause],
      [Label.TRIED, request.tried],
      [Label.SCREEN, request.screen],
    ))],
    schema: contract.repairAnswerSchema,
  });
  const invalid = contract.repairAnswer(value);
  if (invalid) throw serviceErrors.badAnswer(invalid);
  return { requestId: request.requestId, step: value.step };
}

export async function verify(request, dependencies) {
  const context = request.context;
  const value = await generate(Endpoint.VERIFY, Job.VERIFY, request, dependencies, {
    system: [Prompt.VERIFY],
    content: [image(request.screenshotJpeg), text(sections(
      [Label.GOAL, request.goal],
      context ? [Label.PACKAGE, context.package] : null,
      context ? [Label.TASK, context.task ?? ''] : null,
      context ? [Label.PURPOSE, context.purpose ?? ''] : null,
    ))],
    schema: VERDICT_SCHEMA,
  });
  if (!Object.values(Verdict).includes(value?.verdict)) throw serviceErrors.badAnswer(Endpoint.VERIFY);
  return { requestId: request.requestId, verdict: value.verdict };
}

export async function executeStep(request, dependencies) {
  const value = await generate(Endpoint.EXECUTE_STEP, Job.EXECUTE, request, dependencies, {
    system: [Prompt.EXECUTE],
    content: [
      ...(request.screenshotJpeg ? [image(request.screenshotJpeg)] : []),
      text(sections(
        [Label.TASK, request.task],
        [Label.PURPOSE, request.purpose],
        request.notifications ? [Label.NOTIFICATIONS, request.notifications] : null,
        [Label.OBSERVATION, request.observation],
        [Label.SCREEN, request.screen],
        [Label.ACTIONS, request.actions],
      )),
    ],
    schema: actionSchema(request.actions),
  });
  if (!request.actions.includes(value?.action)) throw serviceErrors.badAnswer(Endpoint.EXECUTE_STEP);
  return { requestId: request.requestId, action: value.action };
}

export async function check(request, dependencies) {
  const value = await generate(Endpoint.CHECK, Job.CHECK, request, dependencies, {
    system: [Prompt.CHECK],
    content: [text(sections(
      [Label.REQUEST, request.request],
      [Label.PLAN, request.plan],
      [Label.RUN, request.run],
      [Label.SCREEN, request.screen],
    ))],
    schema: CHECK_SCHEMA,
  });
  const summary = typeof value?.summary === 'string' ? value.summary.trim().slice(0, Limit.SUMMARY_CHARACTERS) : '';
  if (!Object.values(CheckStatus).includes(value?.status) || summary === '') throw serviceErrors.badAnswer(Endpoint.CHECK);
  return { requestId: request.requestId, status: value.status, confirmed: value.status === CheckStatus.CONFIRMED, summary };
}
