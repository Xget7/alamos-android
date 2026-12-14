import Anthropic from '@anthropic-ai/sdk';
import { AbortedError, ServiceError, serviceErrors } from '../errors.js';
import { Status, Turn } from '../wire.js';

const MAX_TOKENS = 16000;
const ADAPTIVE_THINKING = Object.freeze({ type: 'adaptive' });
const CACHED = Object.freeze({ type: 'ephemeral' });
const JSON_SCHEMA = 'json_schema';
const TEXT = 'text';
const TEXT_EVENT = 'text';
const StopReason = Object.freeze({
  REFUSAL: 'refusal',
  MAX_TOKENS: 'max_tokens',
});
const UNSUPPORTED_SCHEMA_KEYWORDS = new Set(['minLength', 'maxLength', 'minimum', 'maximum', 'pattern', 'minItems', 'maxItems', '$schema', '$id']);

function structured(schema) {
  if (Array.isArray(schema)) return schema.map(structured);
  if (schema === null || typeof schema !== 'object') return schema;
  return Object.fromEntries(Object.entries(schema).filter(([key]) => !UNSUPPORTED_SCHEMA_KEYWORDS.has(key)).map(([key, value]) => [key, structured(value)]));
}

function system(parts) {
  return parts.map((text, index) => (index === 0 ? { type: TEXT, text, cache_control: CACHED } : { type: TEXT, text }));
}

function mapped(error) {
  if (error instanceof ServiceError) return error;
  if (error instanceof Anthropic.APIUserAbortError) return new AbortedError();
  if (error instanceof Anthropic.APIConnectionTimeoutError) return serviceErrors.timeout();
  if (error instanceof Anthropic.AuthenticationError || error instanceof Anthropic.PermissionDeniedError) return serviceErrors.missingKey();
  if (error instanceof Anthropic.RateLimitError) return serviceErrors.providerError(Status.UNAVAILABLE);
  if (error instanceof Anthropic.APIError) return serviceErrors.providerError(Status.BAD_GATEWAY);
  return error;
}

export function claudeProvider() {
  let client = null;
  const connect = () => {
    if (client) return client;
    try {
      client = new Anthropic();
    } catch {
      throw serviceErrors.missingKey();
    }
    return client;
  };

  return Object.freeze({
    async converse({ model, system: parts, messages, tools, onText, signal, timeout }) {
      try {
        const stream = connect().messages.stream(
          { model, max_tokens: MAX_TOKENS, thinking: ADAPTIVE_THINKING, system: system(parts), messages, tools },
          { signal, timeout },
        );
        stream.on(TEXT_EVENT, (delta) => onText(delta));
        const message = await stream.finalMessage();
        return { content: message.content, stopReason: message.stop_reason, usage: message.usage, model: message.model };
      } catch (error) {
        throw mapped(error);
      }
    },

    async generate({ model, system: parts, content, schema, think, signal, timeout }) {
      try {
        const message = await connect().messages.create(
          {
            model,
            max_tokens: MAX_TOKENS,
            ...(think ? { thinking: ADAPTIVE_THINKING } : {}),
            system: system(parts),
            messages: [{ role: Turn.USER, content }],
            output_config: { format: { type: JSON_SCHEMA, schema: structured(schema) } },
          },
          { signal, timeout },
        );
        if (message.stop_reason === StopReason.REFUSAL) throw serviceErrors.refused();
        if (message.stop_reason === StopReason.MAX_TOKENS) throw serviceErrors.truncated();
        const text = message.content.find((block) => block.type === TEXT)?.text;
        try {
          return { value: JSON.parse(text), model: message.model };
        } catch {
          throw serviceErrors.badAnswer(model);
        }
      } catch (error) {
        throw mapped(error);
      }
    },
  });
}
