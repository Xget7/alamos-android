---
status: accepted
---

# The phone finds controls inside a match loop

The `each_match` loop runs the steps after it one time for each matched pair of a row and a picture.
Claude plans in the cloud and does not see the screens of an app before the run, also not the detail screen of one transaction.
[ADR 0005](0005-qwen-repairs-a-failed-step-and-escalates-to-claude.md) gives a failed step one repair step from Qwen, and [ADR 0007](0007-the-planner-names-results-and-qwen-finds-the-controls.md) gives a result to Qwen with a `reach` step.
This decision applies both to the steps of the loop.

The parts of the decision:

1. A step after `each_match` gets the step repair of ADR 0005, except `tap_row` and `tap_image`.
   These two steps act on the row and the picture of the pair, and a repair step could act on another pair.
2. A `reach` step can stand after `each_match`, on the screen of `each_match`, with an empty `after` list.
   It runs one time for each pair, as ADR 0007 describes.
   The checker refuses a `reach` step before `each_match`, and each `reach` step in a plan with `wait_code`.
3. The repair budget of a step, its tried repairs and its one supervision request start again for each pair.
   The budget of twenty repair requests for the run does not change, and it is the limit of the whole loop.
4. Only the planned `tap_image` step attaches a receipt.
   The checker refuses a repair step whose target is a picture that `read_images` read, and the answer goes back to Qwen as a rejected answer.
   Only the planned `tap_row` step opens the row of a pair.
   The checker also refuses a repair step whose target is a row that `read_rows` read, so a repair never opens the transaction of another pair.
5. A receipt plan with `reach` steps of the class `read` or `reversible` after `each_match` can resume after a restart.
   A resumed run gets no repair.
6. Each other rule of a repair stays: the class ceiling, no `enter` key, no typing into a password field, one app, and no `open`.
   The ceiling of a `reach` step is its class.
   The ceiling of another repair is the highest class of the planned steps on its screen, and at most `reversible`.

We chose this for four reasons.
Claude cannot know the labels of a screen that it never saw.
In the expense eval case Blue29, Claude wrote a loop `tap` on `Mark as expensed`, and the fixture app shows `MARK EXPENSED`.
The tap failed with `not_found` on the first pair, and the run ended, because a loop step got no repair.
Qwen gets the accessibility tree of each detail screen, so it finds the control on the screen of each pair.
The phone check stays the only gate: a repair in the loop has no verb, no class and no target that a repair outside the loop does not have, and it never selects a picture or a row.
The receipt journal stays correct, because a repair action is recorded like a planned action of its pair:

- The phone records the turn of the pair before each action of the turn, and a repair action is such an action.
- The journal row before a repair action has the step number of the step in that turn.
  After a restart, that number marks the step of that turn as dispatched, so the phone does not send it again when its goal does not hold.
- The attachment record names the transaction and the picture of the pair, and only `tap_image` writes it.
  A repair cannot attach a picture, so no attachment exists that the record does not name.
- A resumed run gets no repair, so a restart never adds an action that the earlier run did not plan.

The owner chose this design on 2026-12-14.

## Considered options

- **Claude guesses each label of the loop.**
  Rejected: a wrong guess fails each pair with `not_found`, and the first failure ends the run before any pair is complete.
- **Two planning stages: a first task opens one matched item and returns its screen, then Claude plans the loop.**
  Rejected: it costs one more Claude round and one more run for each task with `each_match`.
  The screen of the first item does not prove the screens of the other items, because a detail screen can show other controls for an item in another state.
  [ADR 0013](0013-a-peek-task-shows-claude-one-matched-item-before-the-loop.md) later adds this preview as a choice of the planner, only for a loop on screens that no screen block showed, because the goals of such a loop were wrong in the live trials.

## Consequences

- A loop step that needs a repair costs one repair model call or more for each pair.
  A `reach` step in the loop costs one call for each step that Qwen writes, for each pair.
- The run budget of twenty repair requests can end a long loop.
  The run then escalates with the kind `no_budget`, and the pairs before that point keep their result.
- The cost of the repairs goes to Qwen on Cerebras, and no Claude round is added.
