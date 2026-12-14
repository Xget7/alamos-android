---
status: accepted
---

# Claude answers chat messages first, and Jev routes device work only

Claude Sonnet reads each chat message first, as Alamos.
Compact listening checks a completed voice transcript for a playback command before it creates a message.
An exact match sends a media key to Android on the unlocked phone. It creates no chat entry and makes no network request.
Any additional instruction goes through the normal chat path.
Jev, TypeSafe's decision model, runs one time for a message that needs phone reads, while the phone reads.
Jev chooses the model that writes the plan, `claude-sonnet-5-5` or `claude-opus-5-5`, and the source of visual evidence.
Qwen is an executor: it chooses a control on one screen and verifies one label.
A failed Jev call ends the turn with a visible cause.
The owner decided this on 2026-11-30, epic AGENT.
It replaces the decision of 2026-11-26, epic ORCH.

## Considered options

- **Jev before every message.**
  The decision of 2026-11-26.
  Rejected: a chat reply waits for a second service and gets nothing from it.
- **Qwen as a planner route.**
  Rejected: Claude writes every plan and every text for the user.
- **A general local planner before the first model call.**
  The local exception covers only explicit playback commands during compact listening.
- **A local rule when Jev does not answer within a time.**
  Rejected: the turn has no timed fallback.

## Consequences

- A chat reply makes one model call.
- A message that needs phone reads makes one call to `api.typesafe.ai`, at the same time as the reads.
- A task that needs no read uses Claude Sonnet and device evidence.
- The executor does not call Jev.
