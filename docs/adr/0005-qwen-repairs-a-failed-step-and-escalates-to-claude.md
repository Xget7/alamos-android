---
status: accepted
---

# Qwen repairs a failed step on the phone and escalates to Claude with a cause

When a planned step cannot proceed, the executor asks Qwen for one repair step before the run fails.
Qwen is `qwen-3.8-27b` on Cerebras, and the cloud service calls it through `POST /repair-step`.

Since 17 December 2026 the executor model is Claude Haiku 5.5 on the Claude API, and the service uses no Cerebras key.
Read Claude Haiku where this file and the later ADRs say Qwen; the order of the repair and the phone check stay the same.
The repair eval gave Haiku 63 of 73 correct answers with a median of 2.0 seconds.
Qwen had 61 of 70 after the retries, with an older prompt and a median below one second, so each repair step is about one second slower.

Command language version 8 adds the repair answer: one step, `done`, or `escalate` with a cause.

The repair works in this order:

1. A step fails with `not_found`, `several_found`, `action_failed` or `timeout`.
2. The executor reads the screen of the lane again.
   For a read or reversible action, it first checks the goal of the planned step on this fresh screen.
   When the goal holds, the step ends with the result `done_late`: no repair request, no count against the repair budgets, and the journal row of the step has this result.
   This is correct for all four failures, because the executor skips a step whose goal holds before its action, so a goal that holds on the later read means that the step is complete.
   When the goal does not hold, the executor writes the failed result and sends the user goal, the task, the failed step, its purpose, the cause, the screen block and the repair steps that already ran.
3. Qwen answers one step of the local verbs: `tap`, `type`, `scroll`, `long_press`, `double_tap`, `swipe`, `drag`, `set` and `key`, or `done`, or `escalate`.
4. The plan checker checks the answer with the same rules as a planned step, on the screen that Qwen got.
5. A valid step runs on the hidden screen.
   When its goal is not the goal of the failed step, the executor runs the failed step again after it.
6. A rejected answer goes back to Qwen with the errors of the check, and the phone did not run it.
7. An escalation, a rejection after the last try, or no answer ends the run.
   When only the last work of the plan failed, the result check then reads the screen, because the goal of that step can have a wrong label.
   The check judges the screen and not the failure text, and a result that it finds makes the task `confirmed`.
   A plan with `each_match` or with a step that cannot be undone keeps its failure.
   In all other cases, the task result carries the escalation: its kind, its cause and the tried repairs.
   Claude reads it and writes a corrected plan or asks the user.
8. The escalation stays visible on each entry path, also on a plan run that `LaneProbe` starts:
   - the journal gets an `escalated` row with the kind, the cause and the count of tried repairs, after the result row of the step;
   - the task line names the failure, the count of repair steps and why Qwen stopped, in one plain sentence;
   - the service log of `step_repair` writes the cause, the meaning of the cause, the failure of the step and the count of tried repairs.
   The meaning of the cause comes from the command language, so the answer of Qwen has no free-text reason field.

We chose this for four reasons.
Many failed steps need one local step that the planner could not see, such as a mode switch, a scroll or a closed dialog.
A repair costs one Qwen call, with a median below one second in the eval, and a second plan costs one Claude round of many seconds.
The phone check stays the only gate: a repair step cannot do more than a planned step.
An escalation with a cause and the tried steps gives Claude evidence in place of a blind second plan.

The owner asked for this on 2026-12-04.
The result check in step 7 came on 2026-12-16, after two searches ended as failed with their results on the screen.

## Limits of a repair

- At most five repair requests for one step, ten for a `reach` step, and twenty for one run.
  A goal that holds on the fresh read is not a repair request.
  In the loop of `each_match`, the budget of a step starts again for each pair, and the budget of the run stays twenty ([ADR 0012](0012-the-phone-finds-controls-inside-a-match-loop.md)).
- An approved irreversible tap can need a new control reference before dispatch.
  The old rule stopped the task even when the phone had sent no tap.
  For `not_found`, Qwen or Claude can select the same named tap with the same goal and class.
  The phone checks consent, the dispatch journal, the app, the exact label and the screen context.
  It requires one enabled target and checks the screen again before it acts.
  The WhatsApp confirmation must follow the verified recipient chat and match the original dialog.
  After dispatch, the phone never repairs that tap, even if the result is unknown.
- Only a step on a screen gets a repair: `tap`, `type`, a gesture, `set`, `key`, `scroll`, `read_value`, `type_value` and `reach`.
  A plan with `wait_code`, a value transfer plan that can resume after a restart, and a resumed run get no repair.
  In a plan with `each_match`, only the steps after `each_match` get a repair, except `tap_row` and `tap_image`, which act on the pair ([ADR 0012](0012-the-phone-finds-controls-inside-a-match-loop.md)).
  In that loop, a repair step never targets a picture that `read_images` read or a row that `read_rows` read.
- For all other repairs, the class ceiling is the highest class of the planned steps on the same screen, and at most `reversible`.
  For a `reach` step, the ceiling is the class of the `reach` step ([ADR 0007](0007-the-planner-names-results-and-qwen-finds-the-controls.md)).
  A tap whose label sends, deletes, empties, discards, starts a call, orders or pays gets the class `irreversible` from the class rule, so the checker refuses it.
- `key` `enter` is `irreversible`, so a repair cannot press it.
- A repair never types into a password field, and the executor asks no repair while a password field is on the screen.
- An `on` or `off` goal needs exactly one check box with that label on the screen, because the phone reads the state only from such a check box.
- `done` needs a tried repair step with the result `done`, and it never ends a `reach` step.
- A repair runs only on a screen that the phone can show: no private content, no lock screen.
  It does not depend on the cloud vision setting.
- A repair step acts only in the app of its lane; `open` is not a repair verb.
- The Cerebras call has an 8-second deadline. A late or missing answer escalates with the kind `unavailable`.

## Considered options

- **A second Claude plan for each failed step.** Rejected: it costs a full planner round, and the planner cannot see the screen until the run fails.
- **App recipes in the prompt.** Rejected: a recipe works for one app version only, and the eval would measure the recipe and not the agent.
  The fixed instructions teach kinds of controls and name no app, no package and no app label; a test proves that no task, label or value of an eval case is in them.
- **A tool list for each verb.** Rejected: the strict answer schema with a verb guide gave more correct answers in the first eval.
- **A failed last step always fails the task.**
  Rejected on 2026-12-16: Claude names the goal before it sees the app, so a wrong name would fail a task that did its work, and a second plan would do the same work again.
- **A repair without the phone check.** Rejected: the phone check is the only place that knows the screen, the class rule and the ceiling.

## Consequences

- A run can take up to five more model calls for one step, and up to ten for a `reach` step.
  A `peek` step uses the same service to look at the screens of one matched item, with the class ceiling `read` and at most three calls ([ADR 0013](0013-a-peek-task-shows-claude-one-matched-item-before-the-loop.md)).
  In the loop of `each_match`, this is true for each pair, and the budget of twenty for the run is the limit of the whole loop.
- A list or menu in a popup window is not in the screen block of the hidden screen, so a repair on such a list escalates.
- The repair eval in the cloud service scores each answer through the Kotlin checker of this repository, so a change to the checker changes the scores.
