---
status: accepted
---

# A peek task shows Claude one matched item before the loop

The `each_match` loop runs the steps after it one time for each matched pair of a row and a picture.
Claude plans in the cloud and does not see the screens that the loop acts on, such as the detail screen of one transaction and its receipt picker.
[ADR 0012](0012-the-phone-finds-controls-inside-a-match-loop.md) lets Qwen find a control inside the loop, but the goal of each loop step still comes from Claude.
In the live Blue29 trials, Claude wrote the correct goal for the mark step and wrong goals for the steps that open the record and the picker.
A wrong goal stops the run at the first pair.

This decision adds a preview: a read-only task that ends with the new cloud verb `peek`.

```json
{"do":"peek","id":"look","pairs":"pairs","screen":"bank","after":[],"purpose":"Open the first matched transaction and its receipt picker"}
```

The parts of the decision:

1. `pairs` names the `match` step, and `screen` names the screen that shows the rows, as for `each_match`.
   `peek` has no `class`: the step is always of the class `read`.
2. The checker accepts `peek` only as the last step of its plan.
   A plan with `peek` has no `each_match`, no `wait_code` and no `show`.
   Each step of the plan is `open`, `read_rows`, `read_images`, `match`, a `tap` of the class `read`, or `peek`.
   The rows of `pairs` come from the app on the screen of `peek`.
3. When no pair matched, the step ends with the result done, and the task result says that no pair matched.
4. Otherwise, the phone keeps the screen block of the list.
   It taps the row of the first pair with the row logic of `tap_row` and the class `read`.
   The tap is complete when the row label is gone or the screen changed.
   When the tap does not open the row, the run fails.
5. Then Qwen looks at the screens that the purpose of `peek` names, through the step repair of [ADR 0005](0005-qwen-repairs-a-failed-step-and-escalates-to-claude.md).
   The request has the `peek` step, the cause `delegated` and the screen block of the current screen.
   The class ceiling is `read`, and the budget is three requests (`Preview.LOOKS`).
   An answer `done` or `escalate` ends the look, and only `peek` accepts `done` before a repair step ran.
   The checker refuses a picture of `read_images` and a row of `read_rows`, the same rules as in a loop turn.
   The phone keeps the screen block after each step that ran.
6. Then the phone presses the back key until the row of the first pair shows again.
   It presses the key at most one time for each forward step, plus one time (`Preview.EXTRA_BACK_PRESSES`).
   When the list does not show again, the step still ends with the result done, and the evidence line says so.
7. The task result has the status `confirmed`.
   The evidence line gives the count of pairs and of screens, for example `Previewed the first of 4 pairs in 3 screens. Nothing changed.`
   The field `screen` gives each kept screen block under a heading line `Screen <n> of <count>: <what>`.
   `<what>` is `the list` for the first block, and `after <verb> "<label>"` for each later block, for example `after tap_row "Lyft  Nov 23  $18.40"`.
8. The field `screen` stays at or below 6000 characters, the limit `maxTurnToolResultChars` of the cloud service (`ToolText.MAX_TURN_TOOL_RESULT_CHARS`).
   The phone removes the last screens first, and the evidence line says how many it removed.
9. No result check runs after a preview, because the preview changes nothing.

The planner then writes the loop task with labels from the preview screens: `at` for each control, and goals with labels that it saw.
The loop task reads the rows and the pictures again.

We chose this for four reasons.
A goal that Claude did not see is a guess, and a step repair finds a control but does not correct the goal of the planned step.
The preview gives Claude the real labels of the item screens before it writes the loop.
The preview cannot change the app: the checker refuses each step above the class `read`, the phone checks each Qwen step with the same rules as a repair, and the phone refuses a tap whose target can change data.
The cost is one more Claude round and one more run only when a loop acts on screens that no screen block showed.

The owner chose this design on 2026-12-14 (option 1a of ticket 106).

## Considered options

- **Claude guesses each goal of the loop, and Qwen repairs the controls.**
  Rejected: this is the design of ADR 0012, and the live Blue29 trials show wrong goals for the steps that open the record and the picker.
- **The phone learns the goals from the preview without Claude.**
  Not in scope: the phone does not know what each loop step is for.
- **A preview of the screens after a change, such as the expensed state.**
  Rejected: such a preview must change the app.
  Claude writes a `gone` goal for a label that it saw instead, such as `{"gone":"MARK EXPENSED"}`.

## Consequences

- A loop task on unseen screens costs one more Claude round, one more run and up to three Qwen calls.
- The screen of the first item does not prove the screens of the other items: a detail screen can show other controls for an item in another state.
  The repair of ADR 0012 stays the fallback in the loop.
- When no repair service is available, the preview keeps the list and the first item only.
- The language version is 11.
  A plan of version 10 or earlier cannot have `peek`.
