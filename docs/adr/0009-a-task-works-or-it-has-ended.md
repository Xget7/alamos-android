---
status: accepted
---

# A task works or it has ended

A task on the phone has two kinds of state after its first step: it works, or it has ended.
The ended states are done, incomplete, stopped and interrupted.
Before its first step, a task with a step that cannot be undone is proposed while Allow All is off.
A proposed task waits for one answer of the user: Accept or Decline.
After the first step, no state waits for the user, and no card, button or prompt of Alamos asks the user to continue a task.

The parts of the decision:

1. A plan with a step that cannot be undone needs the task consent.
   With Allow All on, the run has the task consent and does the step with no question.
   With Allow All off, the task card shows the plan with Accept and Decline before the first step, and names the steps that cannot be undone.
   Accept gives this one task the rights of Allow All, also for a step that orders or pays, and the task runs to its end with no other question.
   Decline, stop or a closed Alamos screen end the task before its first step, and `start_task` returns `consent_declined`.
2. A sign-in or a system request on a hidden screen ends the run.
   The cause is `SIGN_IN_NEEDED` or `SYSTEM_REQUEST`, and the task is incomplete with that cause.
   The phone does not move the app to the main screen for it.
3. A transfer that a restart of the agent interrupted starts again with no action of the user.
   A restored run has no task consent.
4. While the task works, the task card has no action button other than stop.
5. The task pill of the system bar has two states: the task runs, or the task is finished.

We chose this for three reasons.
The product is autonomous: the user gives one request and reads one result, and a task that waits in the middle is a task that the user must watch.
An ended task with its cause is a complete answer, and the user or the planner can start the next task from it; a waiting task holds its hidden screens and its session open for a time that nobody controls.
A proposed task holds no hidden screen and no session step, and one answer before the start lets the user with Allow All off give a task that sends, orders or pays.

The owner chose this design on 2026-12-08.

## Considered options

- **Reject a plan with a step that cannot be undone while Allow All is off.**
  Rejected: the user with Allow All off cannot give a task that sends a message, makes a call, orders or pays.
- **An Accept that covers the steps that cannot be undone but not an order or a payment.**
  Rejected: the user would need a second answer or Allow All for an order, and one Accept for the whole task is simpler to read.
- **Move the app with the sign-in to the main screen and continue after a Resume button.**
  Rejected: the task waits for a time that nobody controls, and the hidden screens of the other steps stay open during that time.
- **Run each step that cannot be undone with Allow All off.**
  Rejected: Allow All would lose its meaning for a message, a call or a deletion.

## Consequences

- With Allow All off, the phone sends no message, makes no call, deletes nothing, orders nothing and pays nothing before the user accepts the task.
- After a sign-in ended a task, the user opens the app, signs in and asks again.
- The system consent screen of ComputerControl is not part of this decision; the built-in assistant has its screen automation access without it.
