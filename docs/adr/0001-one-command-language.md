---
status: accepted
---

# One command language for the cloud planner and the local model

Claude and the local Qwen model write steps in one versioned JSON language.
One Kotlin source makes the Claude strict schema, the Qwen grammar, the checker, the prompt table and the screen line format.
We chose this for three reasons.
Both models use the same words.
The phone checks every step without a model.
The forms of the language cannot become different.
The owner decided this on 2026-11-26, epic ORCH.

The language has these properties:

- A plan is `{"v":1,"steps":[...]}`: a flat list of steps, run in order.
- Version 1 has four verbs: `open`, `tap`, `type`, and `escalate` (local model only, with the cause `off_screen`, `ambiguous` or `blocked`).
- A target is an element number or a label.
  A writer can use a number only in its first step, on the screen that it received.
  Later steps use the cleaned label.
- A goal is a typed object with one key (`shown`, `gone`, `on`, `off`, `app`).
  The executor checks it on the next screen snapshot, with no model call.
- The screen goes to both models as one line for each element: number, role, cleaned label and flags from fixed lists.
  Cleaning removes quotes, angle brackets and line breaks, so an app's text cannot break out of its quotes or out of the untrusted block.
- A model can raise a step's class, never lower it.
- A `call` step runs one function that an app publishes, with no screen.
  It has no goal: it is complete when the function returns, and the text that the function returned is its result.
  The executor cannot check the effect on a screen, so the step is `reversible` at least and the function must be in the list that the system gives.

## Considered options

- **A free-text DSL.** Rejected: neither Claude strict output nor the llama.cpp grammar checks it, so only a parser finds a bad step.
- **Goals as strings such as `"has:Sent"`.** Rejected: Claude strict output does not check text patterns, so a malformed goal passes the schema.
- **A "screen changed" goal.** Rejected: any change, such as a toast, satisfies it, so it proves nothing.
- **Keeping lanes, `pre` and `invariant` in the model output.** Rejected for version 1: they cost tokens on each step, and the executor gets the same safety from one rule (the app of the last `open` stays in front).

## Consequences

- Two apps in parallel and values passed between apps need a later version with a read-and-bind step.
- Each change of keys, verbs, goals, causes, roles or flags makes a new version, and the checker refuses versions it does not know.
- The glossary terms Plan, Step and Lane follow the Kotlin source, and the App rule takes the place of the written invariant.
