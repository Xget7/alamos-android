---
status: accepted
---

# Gestures act by the semantic action first and are checked without a model

The executor can do each one-finger action that a person does on a phone: tap, long press, double tap, swipe, drag, set a level, and press Back or Enter.
Command language version 7 adds these as steps.
Each step names an element by its label, and the executor acts on that element in two ways, in this order:

1. The accessibility action of the element, when the element offers it, such as click, long click, scroll, drag and drop, or set progress.
2. A touch that the Computer Control session injects at the bounds of the element.

We chose this for three reasons.
The semantic action does not depend on the place of the element, the size of the screen or the speed of an animation.
The touch fallback still works on a custom view that offers no action.
The planner writes no coordinates, so a plan stays valid on another screen size.

Each step has a goal that the phone checks on the screen, with no model call.
Version 7 adds the `selected` goal and the level of a range control for this purpose.
A tap on a tab selects that tab, so the goal `{"selected":"Timer"}` shows that the tab is open.
The Android clock dial does not mark the selected hour in the afternoon, so a time picker is set in its text input mode, where the typed text is the evidence.

The task result carries the last screen of a run that failed, and of a done run that the result check read.
The planner can then correct a label that it guessed, or name the last button of the request, in place of a second blind plan.

The owner asked for this on 2026-12-04, after a demo in which the agent could not set an alarm on the clock dial.

## Considered options

- **Coordinates in the plan.** Rejected: a model cannot see the screen size and the positions, and a step with coordinates cannot get a class from a label.
- **A touch only, with no semantic action.** Rejected: a swipe of 500 ms with no hold does not start a long-press drag, and a touch on a moving list can hit the wrong row.
- **A `drag` along a path of points.** Rejected for version 7: one source and one target element cover the clock dial and a list reorder, and a path needs positions inside an element.
- **A visual goal for a selected value.** Rejected: the accessibility tree already marks the selected number, so a picture adds cost and gives no stronger proof.

## Consequences

- Pinch and other two-finger gestures are not possible, because the session injects one finger only.
- A drag that needs a long press before the move is not possible, because the session swipe has no hold.
- Enter is `irreversible`, because it can send a message or a search; a plan that holds it needs Allow All.
- A drag gets the class of both of its labels, so a drag onto `Delete` or onto a label that orders or pays needs Allow All.
- The last screen goes to the cloud planner with cut labels, because the planner copies them into a plan and the phone matches the cut form.
  The result check gets whole labels, because it reads them as evidence: a cut name does not prove the subject of a request.
