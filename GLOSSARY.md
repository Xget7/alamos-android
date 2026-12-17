# AlamOS

The terms of AlamOS, an Android image with a phone assistant.
Each term has one meaning in the code, the docs and the tracker.

## Language

**AlamOS**:
The Android image of this project, with the agent Alamos and its own apps.
Code names have the prefix `alamos`, such as `os/vendor/alamos`, `app.alamos.agent` and `AlamosKeyboard`.
_Avoid_: alamoOS, Blue, Blue OS

**Wake phrase**:
The words that start a spoken command turn.
The wake phrase is "Hey Alamos".
Its identifier, `hey_alamos`, is the name of its model files.
_Avoid_: wake word, hotword

**Wake model**:
The small model that listens all the time for the active wake phrase and gives a trigger.
_Avoid_: detector for the whole wake path, hotword engine

**Wake verifier**:
The second model, which scores the audio that ends at a trigger and accepts or rejects it.
_Avoid_: second detector, speaker verification

**Wake cascade**:
The wake model and the wake verifier together, in the native library.

**Trigger**:
The wake model's decision that it heard the wake phrase.
A trigger is not yet an activation.

**Activation**:
A trigger that the wake verifier accepted.
It starts one command turn.
_Avoid_: wake, detection, trigger

**Alamos**:
The autonomous agent of AlamOS. It runs on the phone and in the AlamOS image, with every capability that the phone and the OS give it.
Claude is its model: Claude answers each message in the language of the user, calls the device tools and writes the plan of each task.
The small models only execute and verify steps.
It uses no outside agent product; AlamosAgent sends each message to the Alamos service, which makes the cloud model calls.
_Avoid_: dots, Grok Bot, the assistant

**AlamosAgent**:
The privileged app that runs Alamos on the phone.
It listens for the wake phrase, turns speech into commands, keeps the session, runs the device tools and the tasks, and sends each message to the Alamos service.
_Avoid_: assistant app

**Pairing file**:
The JSON file that the Alamos service gives one phone: the service origin, device ID, device token and pinned service public key.
AlamosAgent reads it once, keeps it in storage that a key of the Android Keystore encrypts, and deletes the file.
Without a pairing, the phone sends no request.
_Avoid_: backend config, token file

**Device token**:
The secret of 64 hexadecimal digits that names one phone to the Alamos service.
Each phone has its own device token. The service keeps only its hash, and can rotate or revoke it for one phone.
_Avoid_: service token, shared token, API key

**Agent domain**:
The SELinux domain `alamos_agent` in which the AlamosAgent process runs, in the place of `priv_app`.
_Avoid_: agent sandbox, agent context

**Agent orchestrator**:
The part that carries out a multi-app task: a cloud planner writes commands, the phone runs and checks each one, and small local models help when a step is unclear. It uses an external inference service by design.
_Avoid_: local assistant, autonomous local model

**Jev**:
TypeSafe's decision model, the router of the agent orchestrator.
It answers one typed choice question with one of the options that it gets, and it writes no text.
_Avoid_: router model, classifier

**Route**:
The Claude model that Jev chooses for the model rounds after a tool call: Claude Sonnet or Claude Opus, with the visual source of the run.
The first round of each message uses Claude Sonnet and no Jev call, so a chat reply has no route.
Jev chooses the route once for each user message.
_Avoid_: mode, path, tier

**Task**:
The work that the agent orchestrator carries out for the user.
A task starts with one request and holds one task ID.
A later request that continues the selected task, from voice or from text, keeps the task ID until the user dismisses it.
An external request, a saved plan or a request after a dismiss starts another task.
Each request owns one plan, one run and one thread on the Alamos screen.
A task works or it has ended: no state of a task waits for the user.
_Avoid_: job, session

**Task ledger**:
The durable record of the session ID, the selected task and its turns in `journal.db`.
It keeps the task ID, each request ID, each run link, the plan, the state and the check result.
_Avoid_: database cache, task table

**Session ID**:
One opaque value for the user profile that the app creates on first use.
It correlates the requests of the profile with the service.
It grants nothing.
_Avoid_: device ID, account ID

**Task ID**:
The opaque value that names one task in the task ledger.
_Avoid_: thread ID, conversation ID

**Request ID**:
The value that names one request of a task, such as `VOICE:<uuid>`.
Android writes it before it sends the turn request.
Each post of a turn has its own value, such as `TURN:<uuid>`, for the logs of the service.
_Avoid_: message ID, turn ID

**Session**:
The conversation on the Alamos screen as a list of messages: the user messages, the answers of Alamos with their tool calls, the tool results and the run reports.
Android stores it and sends it with each turn request; the Alamos service keeps no conversation.
Each session has its own ID, such as `ses_<uuid>`, which the turn request carries as `sessionId`.
A dismissed chat, an external request and a saved plan each start a new session.
_Avoid_: history, context, memory, session record

**Agent turn**:
The work of Alamos for one user message: one or more model rounds, each a `POST /turn` to the Alamos service, until Alamos ends with text.
An agent turn has at most 16 model rounds.
A command turn is a different thing: the capture of one spoken command.
_Avoid_: exchange

**Turn row**:
The one row of the thread that holds the tool steps of one agent turn and the text between them.
It shows the running step while the turn runs, and the kinds of step when the turn ends.
A tap opens it to the steps in their order.
_Avoid_: work header, tool group

**Task consent**:
The permission of one run to do the steps of its plan that cannot be undone, also a step that orders or pays.
A run has it while Allow All is on, or after the user accepts the proposed task.
_Avoid_: confirmation prompt

**Allow All**:
The device setting that the user turns on or off on the Tasks tab of the Alamos screen.
While it is on, Alamos can open each installed launcher app, and a task with a step that cannot be undone, such as a step that sends, deletes, orders or pays, starts with no question.
_Avoid_: full access, god mode

**Proposed task**:
A task with a step that cannot be undone, before its first step, while Allow All is off.
Its task card names the steps that cannot be undone and shows Accept and Decline.
Accept gives the task consent to this one task. Decline ends the task before its first step.
_Avoid_: pending task, confirmation

**Hidden screen**:
An Android display the user cannot see, where the agent orchestrator runs apps while the chat stays on the main screen.
A version 5 plan gives a name to each hidden screen that it uses.
_Avoid_: background app, screenshot loop

**Main screen**:
The display that the user sees and uses.
Alamos gives the main screen to an app when a function that shows its app returns, and when a plan ends with a `show` step.
The Alamos screen closes at that moment.
_Avoid_: foreground, front display

**Command language**:
The one versioned language in which the cloud planner and the local model write steps, and which the phone checks and runs.
One Kotlin definition holds its plans, steps, goals and screen block, and the planners, the checker and the executor use it.
Each plan carries the version of the language in its `v` key.
_Avoid_: plan schema, tool format, schema, DSL, format

**Plan**:
The checked list of steps that a planner writes for one task, in the command language.
The phone rejects a plan that breaks the rules of the language, before any step runs.
_Avoid_: script, prompt

**Step graph**:
The steps of a plan with the dependencies between them.
A step depends on the steps that it names in `after`, on the steps whose result it reads, and on the step before it on the same hidden screen.
A version 5 plan declares the graph; an earlier plan is one chain on one hidden screen.
_Avoid_: DAG, workflow, thread plan

**Result reference**:
The ID of an earlier step whose result a step reads: a value, rows, images or pairs.
The checker refuses a reference to a step that gives another kind of result.
_Avoid_: variable, pipe

**Lane**:
The steps of a plan from one `open` step to the next `open` step on the same hidden screen.
They run in the app of that `open` on that hidden screen.

**Step**:
One verb of a plan, such as `open`, `tap`, `type`, `long_press`, `set`, `key` or `call`, with its target, its goal and its step class.
The verb sets the deadline of the step.
A screen step is done only when its goal holds on the screen, not when the action returns.
A call step is done when its function returns.
_Avoid_: command, action

**Gesture step**:
A step that moves one finger on one element like a person: `long_press`, `double_tap`, `swipe` or `drag`.
The executor uses the accessibility action of the element when the element offers it, and otherwise injects the touch at the bounds of the element.
A gesture step gets its step class by the rule of a tap.
_Avoid_: touch command, raw gesture, coordinates

**Range control**:
An element that shows a level between a minimum and a maximum, such as a slider or a volume bar.
A `set` step moves it to a whole number level, and its goal is that level.
_Avoid_: seek bar, progress

**Last screen**:
The screen block of the screen where a run stopped or ended.
The task result gives it to the planner, so the next plan can use the labels that the screen really shows.
_Avoid_: failure screen, error dump, last screenshot

**Call step**:
A step that runs one function that an app publishes as an Android AppFunction, with string arguments and no hidden screen.
The text that the function returns is its result.
_Avoid_: tool call, API step, intent

**Function**:
One complete task of an app that Alamos runs without a screen, such as "add an alarm".
An app publishes it as an Android AppFunction with a description, string parameters, a JSON result and a step class.
_Avoid_: tool, MCP tool, API, intent, skill

**AlamOS function standard**:
The rules that a function of a native app obeys: one definition file, the parameter formats, the result form, the failure reasons and the class.
`os/vendor/alamos/libs/appfunctions` holds it with the library.
_Avoid_: MCP standard, function protocol

**Definition file**:
`alamos_functions.json` in the assets of an app, the one written source of its functions.
The tool makes the metadata that the phone indexes from it.
_Avoid_: manifest, schema, tool list

**Function list**:
The functions of the AlamOS standard that the phone offers to the planner with each turn request, and that the cloud and phone checks accept in a call step.
The phone reads it when the run service starts and when the published functions change.
_Avoid_: tool list, function catalog, function registry

**Adapter app**:
An AlamOS app that publishes functions for an app without source, through the public intents and providers of that app.
_Avoid_: bridge, wrapper, plugin

**Goal**:
The screen condition that shows that a step is done: a label is shown or gone, a switch is on or off, an element is selected, an app is in front, a field holds the typed text, or a range control shows its level.
The executor checks the goal first and skips a step whose goal already holds.
A gone goal holds only after its label showed during the same step.
After the action, it checks the goal again on each screen event.
_Avoid_: expected result, post-check poll

**Screen block**:
The current screen of the hidden screen, given to a model as one line for each element, marked as untrusted data.
_Avoid_: tree dump, screenshot

**Element number**:
The number of an element in one screen block.
It is valid only for that block.
_Avoid_: node ID, index

**Label**:
The cleaned text by which a step names an element on a screen that the writer has not seen.
_Avoid_: selector, locator

**Executor model**:
The small cloud model that writes a repair step or chooses one offered action on one screen, and never plans.
Since 17 December 2026 it is Claude Haiku 5.5; before that day it was Qwen, and older ADRs use that name.
_Avoid_: Qwen, local model, planner

**Repair**:
One step that the executor model writes, through the cloud service, when a plan step does not match the screen or does not reach its goal.
The phone checks it like a planned step before it runs.
_Avoid_: retry, fix-up

**Reach step**:
A plan step that names one result that the user can see, with its full purpose and the goal that the screen shows when it is complete, and no control.
The executor model finds the controls on the fresh screen and writes one checked step at a time until the goal shows.
_Avoid_: sub-goal, macro, delegated tap

**Preview**:
A read-only task that ends with a `peek` step.
The phone opens the first matched item, the executor model opens the screens that the purpose names with steps of the class `read`, and the phone goes back to the list.
The task result gives each screen to the cloud planner, so that it writes the loop with labels that it saw.
_Avoid_: dry run, probe, scout

**Escalation**:
The handover of a failed step from the executor model to the cloud planner, with its cause, the tried repairs and the current screen block.
_Avoid_: fallback, bounce

**App rule**:
The app of the last `open` step on a hidden screen stays in front of that hidden screen.
When another app comes to the front, the step fails.
_Avoid_: invariant

**Deadline**:
The longest time that a step can take before it fails: 10 s for `open` and `call`, 5 s for `tap`, `reach`, `show`, the gesture steps and `key`, and 3 s for `type` and `set`.
Only the platform adapter keeps the time; it sends an expired event that the executor drops when the step is already finished.
_Avoid_: timeout poll, read ceiling

**Journal**:
The durable record of each step: one row before the action and one row with the result.
It never stores typed text.
_Avoid_: log

**Run**:
One execution of a plan by `RunService`, from start to done, stopped or failed.
A run gives each task state to the Alamos screen on the main thread.
_Avoid_: session, job

**Summary result**:
One plain sentence from the goal of the last confirmed step.
The step row shows it when a task is done or stopped.
_Avoid_: report, log line

**System bar**:
The 56dp bar at the bottom of every screen.
It shows the last used apps, the voice pill, the keyboard pill and the task pill.
It replaces the navigation bar in gesture navigation.
_Avoid_: dock, navigation bar

**Alamos screen**:
The screen of Alamos.
It shows the title, the status, the thread, the step row and the text input.
_Avoid_: task screen, task window, chat window, overlay
