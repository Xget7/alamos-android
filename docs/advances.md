# What AlamOS adds to Android

AlamOS builds on ComputerControl, the Android 17 framework that lets an agent operate apps on a virtual display.
This document lists what AlamOS changes in the platform, and the decisions that shape the agent.
Each item names the patch or the decision record that holds the detail.

## Changes to the platform

Each change is a patch file in the series of the Mi 9 build.
[Build AlamOS](build.md) gives the rule for platform patches.

### Two hidden screens at once

Android 17 limits ComputerControl to one session at a time.
AlamOS raises the limit to two, so steps in two apps run at the same time.

Source: [`computercontrol-two-sessions`](../tools/alamos/builder/mi9/patches/frameworks__base/computercontrol-two-sessions.patch).

### Screen events, no polling

A ComputerControl session sends each accessibility event to the agent.
The executor reads the screen again on the next event, and it does not poll.

Source: [`computercontrol-screen-events`](../tools/alamos/builder/mi9/patches/frameworks__base/computercontrol-screen-events.patch).

### Only drawn frames

A screenshot waits until the app has drawn its frame, so the agent never checks a half-drawn screen.

Source: [`zz-screenshot-draw-readiness`](../tools/alamos/builder/mi9/patches/frameworks__base/zz-screenshot-draw-readiness.patch).

### Rights by role

The default assistant gets ComputerControl access, and the assistant role holds the App Functions permissions.
The user can revoke the grant in Settings.

Sources:
[`zz-computercontrol-default-assistant-access`](../tools/alamos/builder/mi9/patches/frameworks__base/zz-computercontrol-default-assistant-access.patch)
and [`assistant-app-functions`](../tools/alamos/builder/mi9/patches/packages__modules__Permission/assistant-app-functions.patch).

## Decisions of the agent

### Functions before screens

The apps of AlamOS publish Android AppFunctions by the AlamOS function standard.
The planner writes a `call` step when a function does the task.

Sources: [ADR 0006](adr/0006-native-apps-publish-functions-that-alamos-calls-before-screen-steps.md) and the [function standard](../os/vendor/alamos/libs/appfunctions/README.md).

### The app comes to you

The last step of a plan moves the app from the hidden screen to your screen.

Source: [ADR 0008](adr/0008-a-plan-gives-its-app-to-the-user-with-a-last-show-step.md).

### One language for each model

One Kotlin source makes the planner schema, the repair schema, the checker and the screen format.

Sources: [ADR 0001](adr/0001-one-command-language.md) and the [command language](command-language.md).

### Gestures with no model check

A gesture uses the accessibility action of the element first.
The executor checks the result with no model.

Source: [ADR 0004](adr/0004-gestures-act-semantic-first-and-check-without-a-model.md).

### Repair, then escalate

A failed step gets one repair step from Claude Haiku.
When Haiku cannot repair it, it escalates to the planner with a cause.

Source: [ADR 0005](adr/0005-qwen-repairs-a-failed-step-and-escalates-to-claude.md).

### Safety classes

The checker raises the class of a step whose label orders or pays.
Before it acts, the executor finds the class again from the element that the step hits.

Source: [the plan executor of AlamosAgent](../os/vendor/alamos/apps/AlamosAgent/README.md#plan-executor).
