---
status: accepted
---

# A plan gives its app to the user with a last `show` step

A plan with screen steps runs its apps on hidden screens, and the Alamos screen stays on the main screen.
When the run ends, the hidden screens close.
Some tasks do not end with a sentence: the user asked to see a screen of an app, or the next action belongs to the user.
Command language version 10 gives the planner one step for that end:

```json
{"do":"show","id":"give","screen":"main","after":[],"purpose":"Show Settings on the main screen."}
```

The parts of the decision:

1. `show` names a hidden screen and nothing else.
   It has no `at`, no `goal` and no `class`; its class is `read`.
   Only the cloud planner writes it.
2. `show` is the last step of the plan.
   The checker refuses a `show` step that has a step after it, and it makes each other step a dependency of `show`.
3. The phone runs `show` with `ComputerControlSession.handOverApplications()` on the main thread.
   The system moves each app of that hidden screen to the top of the main screen and closes the session of that hidden screen.
4. The run ends done after `show`, and the user has the app at once.
   The phone then asks for a result check with the last screen that the run read before the hand over.
   When the last action belongs to the user, the check confirms the prepared state, and its summary says what the user still has to do.
   A plan of only `open` and `show` steps gets no check, because the phone proves itself that the app is open.
5. The runner sends one event when the apps moved.
   The task state of that run says that the task is on the main screen, and the Alamos screen closes one time, as it does for a function that shows its app.
   A task that the phone restores from the history has no such event, so it does not close the Alamos screen.
6. A `show` step that fails gets no repair.
   The run ends with `action_failed`, and the Alamos screen stays open with the failure.
7. The planner prompt holds the rule for the use of `show`:
   - Use it when the result that the user asked for is a screen of an app.
   - Use it when the next action belongs to the user: a choice that needs their judgment, or the last button of an order that the user must press.
   - Do not use it for a fact; read the fact and answer.
   - Do not use it for an effect that one sentence confirms, such as an alarm, a setting or an event.
   - Do not use it after a `call` step of a function with `shows`.
   - Do not plan a sign-in; the phone finds it and ends the task with that cause.

We chose this for three reasons.
The planner knows the intent of the user, and the phone does not: only the planner can tell a task that ends with a sentence from a task that ends with an app.
A step has a place in the step list of the task, so the user sees "Show the app on your screen" before it runs.
After the hand over, the phone cannot act on those apps, so a rule that makes `show` the last step removes each plan that would act after it.

The owner chose this design on 2026-12-05.
Part 4 first said that the phone asks for no result check.
The owner changed it on 2026-12-16, after a run that looked for the fares of a ride ended as `confirmed` on the search page: the goal named the destination, and the list of recent places showed it.

## Considered options

- **The phone moves the app to the main screen at the end of each run.**
  Rejected: most tasks end with a sentence, and an app that comes to the front after "Set an alarm" takes the main screen from the user for no reason.
- **A field of the plan, such as `"ends":"main"`, and no step.**
  Rejected: a plan can use more than one hidden screen, so the field needs a screen name, an order and a line in the step list.
  Those are the parts of a step.
- **`show` at each position of a plan.**
  Rejected: the session of a hidden screen closes with the hand over, and each later step on that screen would fail.
- **No result check for a plan that ends with `show`.**
  Rejected on 2026-12-16: without it, the goal label of the last `reach` step is the only proof, and the planner writes that label before it sees the app.
  The check needs no closed screen, because the run keeps the screen that it read before the hand over.
  The user does not wait for it; only the closing line of Alamos does.

## Consequences

- The other hidden screens of the plan close when the run ends, as before.
- The phone has no signal for the moment when the app is drawn on the main screen.
  The Alamos screen starts its exit when the system accepted the hand over.
- A plan that stops before an order or pay button can end with `show`, so the user presses that button on the main screen.
