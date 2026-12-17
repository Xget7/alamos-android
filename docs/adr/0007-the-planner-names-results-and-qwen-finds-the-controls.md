---
status: accepted
---

# The planner names results, and Qwen finds the controls

Claude plans in the cloud and does not see the screens of an app before the run.
Qwen gets the fresh accessibility tree of the hidden screen in each step repair request.
Command language version 9 divides the work between them with the `reach` step:

```json
{"do":"reach","id":"alarm","goal":{"shown":"7:30 AM"},"class":"reversible","screen":"main","after":[],"purpose":"Set an alarm for 7:30 AM on weekdays and save it."}
```

The parts of the decision:

1. Claude writes `at` only for a label that a screen block or a task result in the conversation showed.
   For each other result that the user can see, Claude writes one `reach` step.
   Its `purpose` holds the full result with every value, and its `goal` is what the screen shows when the result is complete.
   When the user asks to see or know something, the goal names the heading that only the result screen has.
   It does not name a value that the step enters, such as the destination of a ride, because the input and the suggestions show that value before the result.
2. A listed app function comes first.
   When a function does the work, Claude writes a `call` step and no `reach` step.
3. An action that cannot be undone stays its own step after the `reach` step, with its own class.
   The checker refuses `irreversible` on a `reach` step.
   When no screen showed the last button of an order or a payment, the first plan ends at the review, and the task result gives Claude its labels.
   The second plan opens the app again, reaches the same review and presses the button one time.
   Before the button, it has one `reach` step for each value that the user set, such as the recipient and the amount, with the goal `{"shown":BUTTON,"as":"btn","in":VALUE}`.
   The phone skips such a step when the review shows the value, and it never presses the button when a value is missing.
4. The phone skips a `reach` step whose goal already shows.
   Otherwise it runs no planned action: the step fails with the cause `delegated`, and the executor sends the step repair request of [ADR 0005](0005-qwen-repairs-a-failed-step-and-escalates-to-claude.md) at once.
5. Qwen answers one step at a time.
   The phone checks each answer with the rules of a repair step and runs it.
   After an answer that reaches only its own goal, the phone checks the `reach` step again and asks for the next step.
6. The step is complete only when its goal shows on the screen.
   An answer `done` does not end a `reach` step; it goes back to Qwen as a rejected answer.
   When the last `reach` step of a plan fails, the result check of [ADR 0005](0005-qwen-repairs-a-failed-step-and-escalates-to-claude.md) can still find the result on the screen.
   No step starts after that check except `show`.
7. The class ceiling of the answers is the class of the `reach` step.
8. A `reach` step gets at most ten requests, and a run at most twenty.
   Each value is one named constant next to the repair budget of one step.
   A `reach` step in the loop of `each_match` gets ten requests for each pair ([ADR 0012](0012-the-phone-finds-controls-inside-a-match-loop.md)).
9. Each rule of a repair stays: one app, no step above the ceiling, no `enter` key, no typing into a password field, and an escalation for a sign-in, a password, a permission prompt or a payment screen.

We chose this for four reasons.
A label that Claude guesses for a screen that it never saw fails with `not_found`, and each guess spends one repair of a budget of five.
Qwen sees the tree, so it can relate the parts of one screen, such as the hour, the minute and the AM or PM control of a time picker and then the save button.
The phone check stays the only gate: a `reach` step gives Qwen no verb and no class that a repair step does not have.
A goal that the phone checks on the screen keeps the next steps safe: a step that cannot be undone never starts after a result that a model only claims.

The owner chose this design on 2026-12-05.
The second plan of part 3 came on 2026-12-16, when the owner asked for a transfer that runs to its end with no question.

## Considered options

- **Claude writes each tap, and Qwen repairs each failed tap.**
  Rejected: Claude guessed labels such as `Alarm`, `PM`, `hour` and resource IDs that the screen did not show.
  Each guess failed with `not_found`, and the repair budget of five ended before the result.
- **`done` from Qwen ends a `reach` step.**
  Rejected: the goal of a `reach` step is the only proof of the result that the phone has.
  A false `done` would start the next step, which can be a step that cannot be undone, on an incomplete result.
  When the goal of Claude does not match the screen, Qwen escalates.
  Claude writes a new plan with the screen block of the task result, if the result check did not find the result.
- **The checker refuses a goal that repeats a value of the purpose.**
  Rejected: `7:30 AM` for an alarm, the name of a chat and the query of an app search are correct goals, and each one is also a value that the step enters.
  The planner prompt holds the rule, and the result check finds a run that ended on the suggestions.
- **A recipe for each kind of control in the command table, such as the time picker.**
  Rejected: a recipe works for one app version only, and it teaches Claude a screen that it does not see.
- **The ceiling of a `reach` step is the highest class on its screen, as for a repair.**
  Rejected: the class of the `reach` step is what Claude declared for that result, so it is the ceiling.

## Consequences

- A payment fills its form two times, because a hidden app closes when its task ends.
  Nothing is sent the first time.
- A run of a `reach` step costs one Qwen call for each step that Qwen writes, and at most ten.
- A plan with `wait_code` cannot have a `reach` step, because such a run gets no repair.
- In a plan with `each_match`, a `reach` step stands only after `each_match`, and it runs one time for each pair ([ADR 0012](0012-the-phone-finds-controls-inside-a-match-loop.md)).
- When no repair service is available, a `reach` step fails with `delegated` and the run ends.
- Before a loop on screens that it did not see, Claude can start a preview task that ends with `peek`, and then write the goals of the loop with labels that it saw ([ADR 0013](0013-a-peek-task-shows-claude-one-matched-item-before-the-loop.md)).
