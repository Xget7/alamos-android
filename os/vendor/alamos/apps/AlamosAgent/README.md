# AlamosAgent

The privileged app built into the image.
It listens offline for the wake phrase "Hey Alamos", then transcribes the command that follows, confirms the wake phrase from the transcript and shows the command.
It connects to the planning service through loopback HTTP or paired HTTPS. The service holds the provider keys.

## Navigation handle

On the Mi 9, press and hold the navigation handle to open the Alamos input over the current app.
Tap outside the input to dismiss it. Tap the orb to open chat. Tap the microphone to dictate
an editable draft. Tap the waveform to speak a command. During capture, the controls disappear
and the black orb follows the microphone level. Tap the orb to stop recording. Tap outside to cancel.
The search button focuses an empty field. When you enter text, only Send remains.
Clear the draft to restore the controls. A compact hands-free wake uses the same animated orb.
The gesture alone starts no recording and sends no request.

The launcher detects the hold. Android sends `LAUNCH_CONTEXTUAL_SEARCH` to the package selected by
`config_defaultContextualSearchPackageName`. The Alamos product overlay sets this resource independently
of the default assistant and Google Search. Android requires `ACCESS_CONTEXTUAL_SEARCH` to open
`ContextualSearchActivity`. The activity closes if the phone is locked.

The 56 dp input and search button use a native adaptation of the
[liquidGL shader](https://github.com/naughtyduk/liquidGL/blob/88f681ab7035fd55b04f63edff1841e32c4199e9/scripts/liquidGL.js).
The app includes the [license](assets/licenses/liquidGL.txt). The orb uses its own shader.
If the user allows assistant screenshots, the lens can sample the image Android supplies with the
gesture. The lens excludes secure windows and work profiles. It does not save or transmit the image.
When no eligible image is available, the surface stays transparent with grain and moving reflections.

## Layers

The source under `src/app/alamos/agent` has one package for each layer.

| Package | Holds | May depend on |
| --- | --- | --- |
| `domain` | Rules and state in plain Kotlin: `audio`, `wake`, `turn`, `snapshot`, `orchestrator`, `planner`, `link`, `time`, `command`, `executor`, `function`. | `kotlin.*` and `java.*` only |
| `platform` | Code that calls Android, JNI or the recognizer: `wake`, `speech`, `log`, `device`, `executor`, `journal`, `link`, `function`. | `domain`, `platform` |
| `ui` | Views, surfaces and view state: `session`, `bar`, the feed of the system bar, and `task`, the feed of the Alamos screen. | `domain`, the resources, `alamos_screen`, `alamos_bar_link`, `alamos_system_bar`, `alamos_ui`, `alamos_ui_platform` |
| root | The Android components that the manifest names, and the wiring between the layers. | all layers |
| `probe` | The hidden screen experiments. | all layers; no layer depends on it |

`tools/alamos/kotlin-test-mac.sh` enforces the rule.
It compiles `domain` with no Android library, so an Android or recognizer reference in `domain` fails the compile.
It also stops when `domain` names `platform`, `ui` or `probe`, or when `ui` names `platform` or `probe`.

The probes are not exported, and each one asks for the signature permission `app.alamos.agent.permission.PROBE`.
Only the agent, root and the system can start them, so a tool runs `adb root` first on a debug build, or runs as an instrumentation of the agent.
A user build ends each probe at once.
The probes stay in the agent, because each one needs the identity of the agent: `LaneProbe` binds `RunService` in the same process, `FunctionProbe` measures the AppFunction grant of the assistant role, and `HiddenSettingsProbe` opens a ComputerControl session with the privileged permission of the agent.
`ProbeManifestTest` checks the manifest for this rule.

The three voice services stay in the root package, because a device stores their component names in its secure settings.
The voice interaction metadata must name a recognition service, so `AlamosRecognitionService` stays declared and exported.
It gives no speech recognition to other apps: it answers each start with `SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED`, because no language is available to a caller.

## Plan executor

The executor runs a checked plan of the command language on the hidden screen, one step at a time.
`domain/command` holds the language: one Kotlin source makes the Claude schema, the local schema, the checker, the command table, the screen block and the label cleaner.

1. `PlanCheck` rejects a plan that breaks the rules of the language.
   It raises the class of a step that cannot be undone, and of a step whose label orders or pays.
   The check of `start_task` takes a step that orders or pays as irreversible; the check of a repair step rejects it.
2. `PlanRunner` runs the steps of the plan on one serial executor.
   It keeps one lane for each screen of the plan, and a lane runs one step at a time.
   A step starts when each step that it waits for is done, so steps on different screens run at the same time.
   `HiddenScreens` gives the hidden screen of each lane, and two lanes never share one hidden screen.
   Results go from one step to another by the step index: a value, the rows, the pictures and the pairs.
   `ImageSlots` lets two image calls run at the same time and makes the next call wait in order.
   It reads the screen first, and again on each screen event after the action; it does not poll.
   A step whose goal already holds is skipped.
   The app of the last `open` step must stay in front, unless the goal of the step is another app.
   A failed action, a missing or doubled target and an expired deadline ask `StepRepair` for one repair step first.
   The executor reads the screen again for the request and first checks the goal of the planned step on it; when the goal holds, the step ends `done_late` with no repair request.
   `ServiceStepRepair` sends the fresh screen block, the failed step and the tried repairs to `POST /repair-step`, and the executor model answers one step, `done` or `escalate`.
   `PlanCheck.repair` checks the answer with the rules of a planned step, a class ceiling of at most `reversible` and no typing into a password field; a rejected answer goes back with its errors.
   A `reach` step runs no planned action: when its goal does not show, it fails with `delegated` and asks `StepRepair` at once.
   Each answer runs like a repair step, and the executor checks the `reach` step again after each answer; the step ends only when its goal shows, and `done` does not end it.
   The class ceiling of its answers is the class of the `reach` step.
   A step gets at most five repair requests, a `reach` step at most ten, and a run at most twenty.
   In the loop of `each_match`, each step except `tap_row` and `tap_image` gets a repair, the budget of a step starts again for each pair, and a repair answer never targets a picture that `read_images` read or a row that `read_rows` read.
   A resumed run gets no repair.
   A `show` step is the last step of a plan and starts after each other step.
   `SessionOpener` runs it on the main thread with `handOverApplications()`, which moves the apps of that hidden screen to the main screen and closes its session.
   The runner then sends `RunEvent.Shown` with the last screen that it read there, and the run ends done with no final read.
   The result check reads that screen while the user has the app; a plan of only `open` and `show` steps gets no check.
   The task state of that run says `onMainScreen`, so the Alamos screen closes; a task that `RunFeed` restores from the history does not say it.
   A `show` step that fails gets no repair and ends the run with `action_failed`.
   A `peek` step is the last step of a read-only preview plan.
   It taps the row of the first matched pair, and the tap needs a screen change.
   Then it asks `StepRepair` at most three times (`Preview.LOOKS`) with the class ceiling `read`, and `done` or `escalate` ends the look.
   Then it presses the back key until the row shows again, at most one time for each forward step plus one (`Preview.EXTRA_BACK_PRESSES`).
   The runner sends `RunEvent.Previewed` with the kept screen blocks, and the run ends done with no result check.
   `ToolResults.previewed` gives those blocks to the planner under `Screen <n> of <count>` heading lines, at most `ToolText.MAX_TURN_TOOL_RESULT_CHARS` characters.
   When no pair matched, the step ends done and opens nothing; when the row tap fails, the run fails.
   A lost app, an escalation, no answer or the end of the budget fails the step and ends the run, and the task result carries the escalation with its kind, cause and tried repairs.
   The journal writes an `escalated` row, and the task line names the failure, the count of repair steps and why the executor model stopped.
   After a failed run, it reads the screen one more time, and the task result gives that failure screen to the planner.
   When only the last work of the plan failed (`RunProgress.mayShowResult`), the result check reads that screen first, because the goal label of a `reach` step can be wrong.
   A confirmed result makes the run done, and `RunControl` then does the `show` step that the run did not get to.
   Any other answer keeps the failure and closes the app.
   Before it acts, it computes the class again from the whole label of the element that the step hits, and keeps the higher class.
   A target that ends in the cut mark can hit a longer label, so the checker alone cannot know the class.
   For a new chat or voice task, Allow All gives the run the task consent for each irreversible step.
   With Allow All off, the task card asks for Accept before the first step, and Accept gives the run the task consent.
   A restored run does not inherit the task consent.
   A hit element whose label orders or pays ends the run with `REFUSED`, unless the run has the task consent and the plan step names the order or the payment.
   A `type` or `type_value` step whose field is a password field ends the run with `REFUSED` before the action.
   `TypeRule` holds this rule for the executor and for `PlanCheck.repair`.
3. `SessionScreen` reads the hidden screen through the session and does the actions.
   The worker thread gives each visible node of a screen read its element handle; the picture threads read only the last complete set of handles, which never changes.
   Each visible node is an element with a role, flags, a hint and the labels of its children.
   A tappable row with exactly one checkable node in it is a `chk` element with the state of that node.
   A tap clicks the element by identity, and taps the centre of its bounds when the node action fails.
   An element that offers the click action is tappable, also when it is not clickable, such as a number of a clock dial.
   A gesture or a key first uses the accessibility action of the element: long click, scroll, drag and drop, set progress, global back or IME enter.
   When the element does not offer that action, the session injects the touch at the bounds of the element: a long press, two taps, a swipe across the bounds, a swipe from one element to another, or a tap at the place of the level.
   An element with range information gets its level, its minimum and its maximum.
   A text field that shows its hint has no text.
   A text field that another view labels gets the text of that view as its name.
   It refuses to tap or touch a control whose text, description or resource ID orders or pays, unless the executor passes that permission with the action.
   A drag checks both its source and its target.
   The screen events come from the `computercontrol-screen-events` patch to `frameworks/base`.
4. `HandlerDeadlines` keeps the deadline of each step: 10 s for `open` and `call`, 5 s for `tap`, `reach`, `show`, the gesture steps and `key`, and 3 s for `type` and `set`.
   When the time ends, it posts an expired event, which the runner drops when the step is already finished.
5. `SqliteJournal` writes the rows of each step in the `steps` table of `journal.db` in the no-backup directory.
   A step that acts has a `before` row before the action and one `after` row with the result.
   A step that ends with no action, because its goal already holds or because it fails or stops before the action, has one `no_action` row with the result.
   An action that lands after its step ended adds a `late_action` row after the `after` row of that step.
   The journal changes an older `journal.db` through the database version: version 1 removes the old `journal` table and gives the old rows the row kinds above.
   Version 4 adds the task tables and leaves the step rows as they are.
   Each row has the version of the language, the step number and the app of the lane.
   It never stores typed text.
6. `RunFeed` gives the Alamos screen of `alamos_screen` each `TaskState` on the main thread, in order.
   `start()` sets the first state before it returns, so an observer that comes after it sees the run.
   `ask(request)` takes a `UserRequest` and sets its state before it returns: the thread has the message of the user and the step row says "Deciding how to respond".
   It writes the request ID and the text to the `TaskLedger` before it gives the request to the `AgentTurns` of the turn loop, and takes the turn events on the main thread.
   If the ledger cannot write the turn or the session, `ask()` refuses the request and ends it with a cause; it sends nothing, because a request with no durable turn has no duplicate guard.
   Each entry point states its intent.
   A wake is `WAKE`: it continues the conversation on the screen, and it starts a new task when no task is selected.
   A typed command and an external request are `NEW`.
   A typed reply is `CONTINUE` with the task ID that the screen showed; a `RESUME` names the task of its interrupted run.
   A reply that names another task is refused as stale and changes no task.
   A text event grows the last message of the thread, and a read tool sets the step row to "Checking device information".
   The feed is the `TaskPort` of the loop: `start_task` shows the task card and runs the plan in the same task, and the run end goes back to the loop one time.
   A turn that fails ends the task `INCOMPLETE` with its cause, and a locked phone ends it with the lock cause.
   Stop while Alamos answers cancels the turn and ends the task `STOPPED`; `close()` cancels it and clears the task.
   An event that comes after the cancel changes nothing.
   One turn is open at a time: `ask()` and `start()` refuse while a turn is open or a run works, except a message for the open run, which goes to the loop.
   The last line about a run is also a turn: Alamos writes it after the run ended, and the text input shows Stop until it ends.
   A message that the user sends in that time waits, and the loop gets it when the open turn ends.
   Stop also ends the message that waits.
   `working` is true while the phone does a task, checks its result or waits for Accept.
   While `working` is true, the chat stays open: `open()` and `newChat()` refuse.
   With no task at work, `open()` and `newChat()` stop the open turn, so a late event cannot write in the chat that the user opened.
   When the user selects two chats, only the last one opens.
   A request ID that already ran is refused, so a repeated dispatch cannot run a completed action again.
   `load()` takes the selected task of the previous process and shows it as done or interrupted.
   It gives no state when no task is open.
   An incomplete task names only the cause in `step`.
   Each step shows the app of the last `open` step before it.
   A finished or stopped task gets one `SummaryResult` line from the goal of its last confirmed step, such as "Use Data Saver is off."
7. `RunService` owns the run: the session, the runner, the journal, the `TaskLedger` and `RunFeed`.
   A client binds it in the same process and gets `RunBinder`: `feed`, `start()`, `ask()`, `onConsent()` and `onAsking()`.
   Call `RunBinder` on the main thread only.
   `RunService` gives `RunFeed` its turn loop on one line.
   It is `CloudPlanners.agent()`, the `AgentTurnLoop` over the cloud link, the device tools and `SqliteAgentSessions`.
   Call `start()` and `ask()` while an Alamos window is visible, because the system denies a session to an app with no visible window.
   `SessionOpener` requests one session for each screen of the plan, one after the other, before the first step starts.
   The targets of a session are the apps that the plan opens on that screen, and a plan of version 1 to 4 has one screen.
   The name of a session is `Alamos ` and the screen name, because the system refuses a second open session with the same name.
   It gives each consent screen to the latest `onConsent()` listener.
   When one request fails, it closes the sessions that it opened and no step runs.
   When the system refuses a session because too many sessions are open, the run fails with the cause `SCREEN_LIMIT`.
   When the system closes one session, the run gets one close event.
   A sign-in on a hidden screen ends the run with the cause `SIGN_IN_NEEDED`, and a system request ends it with `SYSTEM_REQUEST`.
   The app stays on its hidden screen, and no state of the task waits for the user.
   With no listener, it keeps the consent screen for the next one.
   It gives the consent screen once, because a started consent screen cannot start again.
   `onAsking()` tells each listener on the main thread if the run waits for the consent answer: once when it attaches, then at each change.
   A window that covers the screen can use it to step aside for the consent screen.
   When the system closes the session, the run ends with its own cause.
   The service runs without a foreground notification.
   Emulator result: the system binding of the assistant service keeps the process at `oom_score_adj` 100 with no Alamos window and during a run.
   It stops itself when no run is active and a client calls `feed.clear()`, so a window that opens after the run still gets the final state.
   The client that shows the final state calls `feed.clear()` when the user closes it.
8. `RunNotice` in `RunService` posts one task notification while `RunFeed` has a state, and removes it when the state goes.
   `noticeOf` makes its content: the task title, "2 of 5" or the status word, the step, the cause or the summary line, and a progress bar while the task runs.
   Planning and the final check show their phase name and a progress bar without a step count.
   The channel "Tasks" has low importance: no sound and no heads-up.
   The small icon is the AlamOS mark `alamos_mark`, the voice bars of the bar.
   The app icon `app_icon` is an adaptive icon of the same mark on Blue, with the glyph at 26/56 of the shown tile, the same as the home tile of AlamOS in `AppMarks`.
   The notification stays while the task runs.
   After the end, the user can swipe it away, which calls `feed.clear()`.
   It stays while the Alamos screen is in front.
   A tap sends a broadcast to `RunNoticeReceiver`, which calls `showSession`, so the session shows the Alamos screen.
   After the end, the session shows the final state until the user closes or hides it.
   While the session shows the Alamos screen and a system bar is linked (`BarFeed.linked`), its window asks the system to hide the navigation bar, so the launcher bar is not there.
   With no linked system bar, the navigation bar stays, so the gesture handle of the system shows on the Alamos screen.
   The request belongs to the session window only: the area of the bar comes back when the session hides, when another window takes the focus and while the keyboard shows.
   `BarFeed.front` also tells the bar host to hide the bar, so the area below the keyboard has no voice pill and no keyboard pill while the Alamos screen is in front.
   Back and the home gesture close the Alamos screen.
   The Launcher3 patch `zz-swipe-home-closes-system-windows.patch` makes the swipe up over the home screen close the system windows, as the Home key does; without it, that swipe only starts the home screen, which is already below the session.
   A voice turn that starts while the Alamos screen shows keeps the screen: the text input becomes the hearing row, cancel discards the turn, stop keeps the transcript as a draft and send makes the request.
   `noticeChange` posts a notice only when its content changes, and each status has its own notification tag.
   Android drops updates of a posted notification above its rate limit, but it does not limit a new tag, so a new status always shows.
   `RunService` removes all task notifications when it starts and when it stops, and `RunNoticeReceiver` removes them when `RunService` does not run, so a notification left by a process that died goes.

On a debug build, `probe/LaneProbe` checks a plan from the `plan` extra, starts it through `RunService`, shows the assistant session at the next event until the system accepts it, and logs each task state with the tag `AlamosLaneProbe`.
The probe accepts each version of the command language. For example, use `{"v":1,"steps":[{"do":"open","app":"com.android.settings"}]}`:

```sh
adb root
adb shell am start -n app.alamos.agent/.probe.LaneProbe --es title "<title>" --es plan '<plan JSON>'
```

## AppFunction call

`platform/function/AppFunctionCaller` executes an Android AppFunction of a different app through `AppFunctionManager` and gives a `FunctionOutcome`.
`platform/function/AppFunctionCatalog` reads the published functions with `searchAppFunctions`, and their parameters, class and target app from the metadata document of each function.
It leaves out a function that `getAppFunctionStates` reports as disabled, or a function that is disabled by default when the states do not read.
`platform/function/AppFunctionWatch` follows `observeAppFunctions`.
`RunService` reads the catalog on the thread `AlamosFunctions` when it starts and each time the functions or their states change.
`domain/function/FunctionList` keeps the last read in memory, and a read that answers late does not replace a newer read.
It offers only the functions of the AlamOS standard that fit the limits of the turn request.
The executor runs a `call` step of a version 6 plan through the caller, and `LaneProbe` checks such a plan against the catalog.
AlamosAgent holds `EXECUTE_APP_FUNCTIONS_SYSTEM` and `DISCOVER_APP_FUNCTIONS` through the assistant role.
The patch `packages__modules__Permission/assistant-app-functions.patch` adds both permissions to that role.
With `EXECUTE_APP_FUNCTIONS_SYSTEM`, the system does not read the agent allowlist for a call.
The build gate checks the flags `enable_app_function_permission_v2`, which defines both permissions, and `enable_dynamic_app_functions`, which gates the search.
On a debug build, `probe/FunctionProbe` calls one function with one string parameter and logs the grant, the outcome and the time of each call with the tag `AlamosFunctionProbe`.
The fixture in `tools/alamos/fixtures/appfunction` gives a target app and the commands.

## Activation path

[Activation diagrams](../../../../../docs/wake-word/activation-graph-pipeline.md) show the Android services, JNI calls, the verifier step and the re-arm logic.

1. The system binds `AlamosVoiceInteractionService` while the app holds the assistant role.
   Listening runs from `onReady` to `onShutdown`.
2. `WakeListener` reads 16 kHz mono 16-bit audio from one `AudioRecord` on its own thread, requesting 10 ms at a time and forwarding every complete PCM sample returned.
   A fresh wake cascade processes low-level noise before capture starts, for as long as the engine's startup window needs for the model's stride (four seconds for the bundled model).
   Microphone sample indices and pre-roll begin at the first live sample.
3. `WakeEngine` passes each chunk to `libalamos_wake_jni`, which runs the microWakeWord model on TensorFlow Lite Micro (`native/alamos_wake`).
4.
   The [wake verifier](#wake-verifier) scores each trigger of that model, and only an accepted trigger is an activation.
5.
   On an activation the service sets `TurnDisplay` to `LISTENING`, and the system bar in the taskbar shows the recording.
   With **Compact listening** on, a hands-free wake keeps the current app in focus.
   When the system bar is unavailable, the black Ask Alamos orb appears above the navigation bar.
   The orb grows and its reflections move faster as speech gets louder. A steady pulse indicates processing.
   Silence closes the indicator.
   To open chat at every wake, turn off **Compact listening** in **Speech recognition**.
6.
   `ActivationLog` writes the `AlamosWake` log lines and one trace slice per activation.

No speech recognizer or language model runs while the assistant waits for the wake phrase, and the cloud link makes no call.

## Command turn

An activation starts one command turn.

1.
   On the capture thread, `WakeListener` asks the service for a `CommandAudio`.
   It gives it the two seconds of audio that the wake cascade buffered before the activation, then every chunk read after it.
   All the audio comes from the same `AudioRecord`, so the turn holds the wake phrase and the first word of the command with no gap.
   A second wake phrase is ignored until the turn has ended, which includes the time the recognizer works.
2.
   `CommandTurn` copies each chunk into a queue and returns; the capture thread never waits for a model.
3.
   `CommandTranscriber` runs two worker threads.
   `AlamosCommand` loads the recognizer when the turn begins, so the load runs while the user speaks.
   `AlamosEndpoint` buffers the audio and runs the voice activity detector on the audio after the activation.
4.
   The turn ends 0.8 s after the speaker stops, or after 3 s when nothing was said.
   A turn also ends after 30 s of audio, when the user closes the session, and when the microphone stream fails.
5.
   The recognizer transcribes the whole turn at once.
   Each activation gives one turn result; the transcript does not confirm the activation.
   When the transcript has a spelling of the wake phrase, the command is the text after it.
   When it has none, the command is the whole transcript.
6.
   The service forwards each step to `TurnDisplay` on the main thread.
   The [system bar](../../libs/systembar/README.md) shows the turn through the [bar link](../../libs/barlink/README.md); see [Turn display](#turn-display).
7.
   The recognizer is released 60 s after the last turn, or at once when Android asks a background process to trim memory.

`CommandTranscriber`'s `onStep(turn, step, text)` reports exactly one of `TurnStep.FINAL`, `NO_SPEECH` and `FAILED` per turn, and nothing for a cancelled turn.
`FINAL` carries the command, which always has words.
`NO_SPEECH` means that nothing was said after the activation or that the transcript has no words after the wake phrase, and `FAILED` that a model did not load or run.
`TurnDisplay` holds one state for the turn and calls every listener, so more than one surface can show it.
`AlamosVoiceInteractionService.onStep` receives it on the main thread; `turn.detectedAtNanos` identifies the turn within one boot.

With compact listening over another app, the phone checks the final transcript once.
“Next song”, “Previous track”, “Pause music” and “Resume playback” go to Android's media controls.
They work offline with the media player that handles Android media keys. The player decides whether to perform the action.
The user must unlock the phone. A local request ends without a chat entry, including when no music is playing.
For other commands, `TurnDisplay.onCommand` gets the complete request.
For the wake phrase on an unlocked device, Android assist captures the foreground app before the voice session appears.
Android 17 can withhold assist data when the voice interaction service starts its own session over a locked or idle screen with no user signal.
The app asks through the declared assist path and continues with the text when the platform withholds the image; it does not set a compatibility override.
The service makes a `UserRequest` with source `VOICE`. The intent `WAKE` continues the selected conversation or starts one if none is selected.
Start a request with “In a new chat, …” to select `NEW` and omit prior context. `RunRequests` gives the request to `RunBinder.ask()`.
A typed reply in the Alamos screen takes the intent `CONTINUE` and the task ID that the screen showed, so it reaches the task that asked the question.
`RunRequests` binds `RunService` for the request only; `ask()` starts the service, so the service stays after the unbind.
When `ask()` refuses the request, `TurnDisplay.returned()` puts its words back in the text input, so the user can send them again.
The session then shows the Alamos screen with the request.
On a debug build, a turn with no audio takes the same path:

```sh
adb shell dumpsys activity service app.alamos.agent/.AlamosVoiceInteractionService turn listening
adb shell dumpsys activity service app.alamos.agent/.AlamosVoiceInteractionService turn final Turn on Data Saver
```

The command is captured through the stream opened for standby, which uses the hotword source in the image build.

## Turn display

Two surfaces show the turn.
The system bar is in the taskbar of the launcher, in its own window, and it always shows.
`BarFeed` in `ui/bar` follows `TurnDisplay` and sends each state to the bar over the [bar link](../../libs/barlink/README.md); `barModeOf` in `ui/bar/BarScene.kt` maps each phase to a `BarMode`.
`AlamosSession` shows the command as the words of the user, above the bar; `sceneOf` in `ui/session/TurnScene.kt` maps each phase to what it shows.

| Phase | From | The bar shows | The session shows | It ends when |
| --- | --- | --- | --- | --- |
| `LISTENING` | The activation, or talk on the bar | One pill with the time, the line of the voice and stop. | Nothing. | The speaker stops, or the user presses stop. |
| `TRANSCRIBING` | `TurnStep.TRANSCRIBING` | The mark of the request at the centre. | Nothing. | The recognizer gives its result. |
| `DONE` | `FINAL` with a command | The last used apps and the pills. | The command, as the words of the user, until the Alamos screen with the request takes its place. | The user touches the screen or goes home, the screen locks, or a new turn starts. |
| `NOT_HEARD` | `NO_SPEECH`, `FAILED` | The mark for nothing heard at the centre. | Nothing. | The same events as `DONE`. |
| `IDLE` | A cancelled turn | The last used apps and the pills. | Nothing: the session hides at once. | |

No state ends on a timer.
The session window paints no background for the status bar and the navigation bar, so the app under the session shows there.
The session window takes no touches.
It takes the input focus only while the turn listens or transcribes, so back closes the turn then; after the turn, the keys and back go to the app under the session.
Each touch goes to the app under the session; the session also receives it as an outside touch, and that closes `DONE` and `NOT_HEARD`.
The table is for a wake while a system bar is linked.
With no linked system bar, the Alamos screen shows the turn as it does after a touch: the hearing row while the turn listens, the request when the turn has a command, and the notice when nothing was heard.
The Alamos screen then stays open after a turn with no command, until the user closes it.
Swipe down from the status bar to open the Android notification shade while Alamos is open.
Open Alamos from the launcher or from Recents to return to chat.
Swiping the chat away from Recents closes its activity.
Android keeps the selected voice service available for the next wake phrase.
Talk on the bar starts a turn with no wake phrase: `WakeListener` opens a command turn at the next chunk, with no audio from before the touch, and the command is the whole transcript.
Talk does nothing while a turn is open.
Stop closes the audio of the turn (`CommandTurn.finish`), so the recognizer transcribes what it has; speech that is still in progress counts as speech.
Stop acts only on the turn that the bar showed.
The line of the voice reads the level cell, which `CommandTurn` writes on the capture thread from each live chunk (`VoiceLevel`).
The type and task actions of the bar have no handler yet.

## Offline command recognizer setup

Open **Alamos → Menu → Settings → Speech recognition** to select the model for the next voice command.
Canary 180M Flash is the default English recognizer and comes with the app.
The other choices are Whisper small.en, Parakeet 110M with the CTC or TDT decoder, and Moonshine Medium Streaming.
The first selection of an optional model downloads its files.
The app checks their sizes and SHA-256 digests before it changes the selection.
An interrupted or invalid download leaves the previous selection in effect.
After download, recognition runs on the phone.

The wake model listens for the wake phrase.
The selected recognizer transcribes a command after activation.
Silero detects the end of speech.
Canary, Whisper and Parakeet use sherpa-onnx.
Moonshine processes the audio as it arrives and returns the final text when the command ends.

The builder sync and Mac APK scripts run `tools/alamos/prepare-recognizer.py` and `tools/alamos/prepare-moonshine.py`.
Run both before copying a manually prepared source tree into AOSP.
They verify the downloaded runtimes and place the Android libraries under `AlamosAgent/prebuilts/`.
The Moonshine package uses a separate native library name for its ONNX Runtime so both runtime versions can load in one process.
The APK contains Canary, the voice activity detector, the wake models and the speech model catalog.
Distribute the [third-party notices](../../../../../NOTICE) with the APK.

## Wake phrase

The wake phrase is "Hey Alamos".
The image holds its wake model and its wake verifier.

`WakePhrase` in the domain layer holds the identifier of the wake phrase and the spellings that the recognizer writes for it.
The identifier is also the name of its files in `assets/wake/`.
The recognizer is an English model, so the spellings of "Hey Alamos" include forms such as "Hey Alamo's" and "Hey Allah Moss".
The spellings only remove the wake phrase from the command; a transcript with an unknown spelling keeps all its words, and the planner reads the command with the wake phrase in it.
On synthetic clips of "Hey Alamos" and an English command, the spellings find the wake phrase in 116 of 120 transcripts of English voices and in 83 of 114 transcripts of Spanish voices.
These are Mac results with the recognizer model of the image; they are not phone measurements.
The recognizer gets the 2 s of audio before the activation, with the wake phrase in it.
On the same clips, a recognizer that got only the audio after the activation wrote the exact command for 94 of 120 English voices; with the audio before the activation it wrote 110 of 120.

To replace the wake phrase, train the new one with [`tools/alamos/wake-training`](../../../../../tools/alamos/wake-training/README.md), install its files with the two scripts below, change the entry in `WakePhrase` and change the clips of the host tests.

## Wake model

`assets/wake/<phrase>.json` is the microWakeWord v2 manifest that training exports.
It names the model file beside it and carries the cutoff and score window for that model when it runs alone.
Replace the two together with `tools/alamos/install-wake-model.sh <phrase> <export directory>`, then run the host tests.
The script changes the files of that wake phrase only.
`bundled_model_test.cpp` checks each shipped pair against synthetic clips.

| Wake phrase | Training run | Wake clips in training |
| --- | --- | --- |
| "Hey Alamos" | Upstream notebook, 10,000 updates, 2026-12-07 | 3,000 English Piper renders, 997 Spanish Piper renders and 448 paid clips of training voices |

The alone settings of the "Hey Alamos" model are not calibrated; the image runs it with its verifier.
The training data of the model has not been cleared for redistribution.

## Wake verifier

`assets/wake/<phrase>_verifier.json` names a second model, which confirms each trigger of the wake model.
While it is present, the wake model runs at the looser cutoff and window in that manifest, and an activation needs a verifier score at or above its `threshold`.
The native cascade gives the verifier the 2 s of audio that end at the trigger and runs it on the ONNX Runtime library that the recognizer AAR brings.
A rejected trigger starts no turn and no cooldown.
Without the two verifier files the wake model runs alone at the settings in its own manifest.

The verifier belongs to the wake model it was trained on: it learns from that model's triggers.
Replace the two verifier files together with `tools/alamos/install-wake-verifier.sh <phrase> <export directory>`, then run the host tests; `onnx_verifier_test.cpp` checks each shipped cascade against synthetic clips.

On the synthetic test voices, the "Hey Alamos" cascade accepted 712 of 751 English wake clips and 100 of 105 Spanish wake clips, and gave no activation in 5.34 h of LibriSpeech test-other.
It accepted 85 of 987 English and 15 of 147 Spanish phrases that sound near the wake phrase.
No human voice and no phone microphone is in these counts.

## Log lines

The times in this example are emulator results on a Mac, not phone measurements.

```
AlamosWake: Listening for "Hey Alamos" source=HOTWORD cutoff=0.5 window=3 verifier=0.124
AlamosWake: verifier accepted score=0.994 feedMs=11.7
AlamosWake: activation sample=151520 captureToDetectionMs=3.0
AlamosWake: feedback frame detectionToFrameMs=23.1
AlamosWake: recognizer loaded loadMs=1252.4
AlamosWake: transcript words=2 afterWakePhrase=true detectionToTranscriptMs=1985.9
```

- `verifier accepted` or `verifier rejected` follows each trigger of the wake model; `feedMs` is the time of that wake cascade call, which includes the verifier.
- `sample` counts the samples fed to the wake cascade since listening started.
- `captureToDetectionMs` is the time from the capture of that sample to the wake cascade's decision.
- `activation by touch` takes the place of the activation line for a turn that talk on the bar started.
- `detectionToFrameMs` is the time from the decision to the commit of the first frame of the bar in the taskbar, which the bar reports with `drawn`.
- `loadMs` is the recognizer load, on the first turn of a process and on the first turn after an idle release.
- `detectionToTranscriptMs` is the time from the decision to the final command, which includes the speech itself and the 0.8 s of silence that ends it.
- `words` counts the words of the command; `afterWakePhrase` is `false` when the transcript has no known spelling of the wake phrase, and for a turn that talk on the bar started.
  No log line holds the text of the transcript or of the command.

A recoverable capture failure after the stream gave sound opens the stream and the wake cascade again at once.
Three seconds of exact zeros after sound count as such a failure: a working microphone has noise in its lowest bits, so the stream is cut off.
A stream that never gave sound stays open and is read until sound comes; this is the state while Android blocks the microphone.
A capture failure before any sound waits for an audio change: another app starts or stops a recording, or an audio device is added or removed.
No timer opens the microphone again.
Removing the assistant role ends the wait.
A missing permission, model, native library or microphone stream is logged as `Not listening: ...` or `Stopped listening: ...`.

## Privileges

| Item | Why |
| --- | --- |
| `RECORD_AUDIO` | Read the microphone. The assistant role does not grant it, so `default-permissions-app.alamos.agent.xml` grants it on first boot, not fixed: the user can revoke it. |
| `POST_NOTIFICATIONS` | Post the task notification. `default-permissions-app.alamos.agent.xml` grants it on first boot, not fixed: the user can revoke it. Without it, a run posts nothing and the Alamos screen still shows the run. |
| `CAPTURE_AUDIO_HOTWORD` | Select the hotword source for standby. Android arbitrates capture when another client records. Privileged, allowlisted in `privapp-permissions-app.alamos.agent.xml`. |
| `WRITE_SECURE_SETTINGS` | Write the device setting Allow All (`alamos_allow_all` in `Settings.Global`) from the switch on the Tasks tab. Privileged, allowlisted in `privapp-permissions-app.alamos.agent.xml`. |
| `INTERNET` | Send requests to the configured Alamos backend. The backend calls the cloud providers. |
| Assistant role | The system binds and restarts the service. The framework overlay sets `config_defaultAssistant` to `app.alamos.agent`, so the app holds the role from the first boot, also after a wipe. |
| Screen automation | On the AlamOS development image, Android sets the screen automation AppOp to Allowed on the built-in assistant's first valid local request. Android verifies the system app, permission and package signature first. You can turn off screen automation in Settings. |
| `app.alamos.agent.permission.SYSTEM_BAR` | Defined by the app, `signature\|privileged`. `BarLinkService` requires it, so only the privileged launcher reads the turn state and the voice level. |
| Notification listener access | Receive the notifications of every app. The overlay gives it on first boot, after a wipe, and for a new user. |
| Device state permissions | Read the phone for the planner input. The lists are in `privapp-permissions-app.alamos.agent.xml` and `default-permissions-app.alamos.agent.xml`; the runtime grants are fixed, so the user cannot revoke them. Most are reserved and not used yet. |

Without `CAPTURE_AUDIO_HOTWORD` the app falls back to the voice recognition source and logs it.
This fallback applies to the standalone demo package. Android can silence it when a foreground app records. See [microphone source, indicator and assist data](../../../../../docs/wake-word/activation-graph-pipeline.md#4-microphone-source-indicator-and-assist-data).

## Planner input

`PlannerContext.forRequest(text)` is the only code that builds the input of a model call.

| Part | Content |
| --- | --- |
| `stable` | Apps, locale, time zone. It is first, so the prompt cache can hit. |
| `current` | Network, power, sound, lock, and the newest 30 notifications. |
| `request` | The text of the user. |

- `AlamosNotificationListener` stores 200 notifications in memory and keeps the dismissed ones.
- App labels, network names and notification text are third-party text. They are escaped, put on one line and cut at 300 characters. Send `stable` and `current` as data, never as instructions.
- One-time codes are not masked.

```sh
# Print the input on a debug image
adb shell dumpsys activity service app.alamos.agent/.AlamosNotificationListener "Connect to the wifi Peter sent me."
# Give listener access on an image that did not get it at first boot
adb shell cmd notification allow_listener app.alamos.agent/app.alamos.agent.AlamosNotificationListener
# Host tests
KOTLIN_HOME=<kotlin compiler directory> tools/alamos/kotlin-test-mac.sh
```

## Alamos turn

AlamosAgent sends each completed voice or chat message to the external cloud orchestrator with one `POST /turn`.
The service holds the provider keys.
Claude answers and plans, Jev chooses the Claude model for a round that follows a tool call, and Claude Haiku only executes, repairs and verifies steps.
The service keeps no conversation: the phone owns the session and sends it with each request.

`HttpsCloudLink` is a direct link from the phone to a provider with a key from a key slot; no part of the turn path builds it.
`RouterUrl` gives the URL of the Jev router for that link: the default URL when no value is set, or a set `https` URL with no user information, query or fragment.
An invalid value gives no router URL.

1. `RunFeed` writes the request in the task ledger and gives it to `AgentTurnLoop`.
2. The loop checks the lock screen, reads the device context and adds the user message to the session.
   `TurnContext` holds the input source, the locale, the time zone, the local time, the foreground app, the device state, the notification index and the text of the screen that the assistant session received.
   It holds `allowCloudVision` and `allowAll` only when the device setting is on.
3. `CloudServiceHttp` posts the request ID, the session ID, the messages, the context and the offered AlamOS functions, and reads the answer as a server-sent event stream.
   `EventStreamParser` reads the events and `TurnChunk` reads each `chat.completion.chunk`.
   Each post has its own request ID, and the stream ends with `[DONE]`.
   A request to the service that fails writes one line with the tag `AlamosLink` to the log: the path, the fault kind of `LinkFault`, the HTTP status and one detail.
   A stream that the loop refuses writes `turn stream` and the fault of `TurnFault`.
   The lines hold no text of the user and no text of the answer.
4. `ChatThread` adds each text delta to the last message on the Alamos screen, so the answer grows while it arrives.
5. When the answer has tool calls, `DeviceAgentTools` runs them and the loop posts again with the results.
   The read tools read the device, `resolve_apps` finds installed apps, `start_task` runs a plan and `stop_task` stops the open run.
   `browser_open` and `browser_follow` read a web page in the hidden browser of the phone.
   One user message or run report gets at most 16 model rounds, the same cap as the backend, and the backend gives the last round with no tools, so the turn ends with the plain account of Alamos.
   Two failed tasks in a row at the same step and screen also end the message with a round with no tools.
6. `start_task` gives the title, the description and the plan of the task card.
   Android validates the plan with `PlanCheck` before it shows the card, and the plan opens only an app that `resolve_apps` returned in this session.
   A `call` step runs an offered AlamOS function and needs no `resolve_apps` result, so a plan of only `call` steps runs with no screen.
   `AppResolver` returns an installed launcher app in three cases: the user message names the app, the user message names its role (browser, messages, phone or home screen) and the app holds that role, or Allow All is on.
   For each other app it answers `Not authorized`, and no Android permission is part of that answer.
   With Allow All off, a plan with an irreversible step waits for Accept or Decline on the task card before its first step, and Decline gives `consent_declined`.
7. The result of `start_task` arrives when the run and its result check end: `confirmed`, `not_confirmed`, `failed`, `stopped`, `consent_declined` or `rejected`.
   The result has `calls` with the text that each function returned or its failure reason, so Alamos can answer from a read function.
   The loop posts it, and Alamos writes the closing line.
8. A message that arrives during a run answers the open `start_task` call with `running`.
   The run end then goes to the loop as a `run_report` system message, and Alamos writes the closing line.
   The row of the task keeps the running state until the run ends, and then shows the result of the run.

Alamos answers in the language of the latest user message.
The locale of the phone does not select the language.

`AgentSession` is the conversation on the screen: the user messages, the assistant messages with their tool calls and their opaque `state`, the tool results and the run reports.
The phone sends `state` back without a change.
`SqliteAgentSessions` stores the session in `journal.db`.
The loop sends the newest whole turns that fit in 96,000 characters and stores four times that amount.
The stored session cuts the text of each message to 16,000 characters, and then removes the oldest whole turns until the session fits.
When the newest turn alone does not fit, the session halves the limit for each message until the turn fits or the limit is 256 characters.
When the turn still does not fit, the session is stored with no messages.
A cut never changes `state` or the arguments of a tool call.
A dismissed chat, an external request and a saved plan each start a new session.

A turn ends with a reply, a service failure, a stop, a locked phone or a session that the phone cannot save.
Stop cancels the open post and the open tool call.
The `AlamosPerf` log line `turn=<request> first_text_ms=<ms> first_activity_ms=<ms> complete_ms=<ms> rounds=<count> models=<list> end=<kind>` records each turn.
`first_activity_ms` is the time to the first web search or page row, and `-` when the turn has none.

### Web search and the hidden browser

The service runs the web search.
`TurnChunk` reads each `delta.activity` of the stream as a `SearchActivity`, and `ChatThread` shows one row for each search: running, done with its sources, or failed.
The session stores the searches of an answer in `activities`, so the row is there when the chat opens again; the phone does not send `activities` back to the service.

`HiddenBrowser` in `platform/web` is the hidden browser: one WebView that is not attached to a window, so the Alamos screen stays in front and the tabs of the browser app do not change.
It loads one page at a time, runs the JavaScript of the page, and reads the title, the final address, the visible text and up to 40 links when the page finished its load.
It opens only public `https` addresses: `WebAddress` refuses other schemes, local names and addresses with user information, also after a redirect.
`NetAddress` reads a numeric host as a browser does, also in octal, hexadecimal and short forms, and refuses each IPv4 and IPv6 range that is not public: loopback, private, link-local, CGNAT, multicast, unspecified, unique-local, IPv4-mapped, documentation and translation ranges.
A public IPv6 literal is allowed.
Before the WebView loads a page or a part of a page, `shouldInterceptRequest` resolves the host name and gives a blocked answer when one of the addresses is not public, so a name such as `127.0.0.1.nip.io` does not reach the phone or the local network.
Not established: the WebView resolves the name again for its connection, and it does not ask `shouldInterceptRequest` for a redirect, a WebSocket or WebRTC.
It loads no images, accepts no third-party cookies, and gives no file or content access.
A load ends after 25 seconds at most.
A turn has one browser session: `AgentTurnLoop` releases the tools at each end of a turn, and the release destroys the WebView with its page and its link list.
Stop cancels the open load.
`ChatThread` shows one row for each page call: running, read with the host name, or not opened.
A tap on a source of a row opens the address in the browser app and closes the Alamos screen.

`RunFeed` keeps the earlier requests of the task with their plans, run IDs and check results.
A request continues the selected task, from voice or from text.
The task ends when the user dismisses it, or when a saved plan or an external request starts another task.

### Task identity

`TaskLedger` is the durable identity of this user profile, in the `task_session`, `tasks` and `task_selection` tables of `journal.db`:

| Record | Content |
| --- | --- |
| Session ID | One opaque UUID for the profile. It is created on first use and never leaves the app except as a correlation field. |
| Task | The task ID, the source, the creation time and the turns. |
| Turn | The request ID, the text, the source, the run ID, the plan, the state, the reached step, the failure and the check result. |

- A request writes its ID and text before the app sends the turn request.
- The ledger keeps the newest 20 turns of a task and cuts the text and the reply of a turn to 8,000 characters, so a long turn never removes its task.
- A wake continues the selected task. An external request, a saved plan or a request after a dismiss starts a new task.
- A reply that names another task is refused and changes no task.
- A request ID that already ran is never sent or run again. A request ID that is written but has no answer is sent again.
- The service restart loads the selected task and shows it as done or interrupted. The next request continues it.
- The database version 4 adds the tables. The step rows of an older database keep no task link, because the app cannot know which task owned them.

The turn request carries `requestId` and `sessionId`.
The IDs are correlation data, not authority.

The phone sends no request until it has a pairing.
The backend gives each phone its own pairing file with the origin, device ID, device token and pinned service public key.
Push it to `noBackupFilesDir/alamos-backend.json`.
`PairingStore` reads the file when the agent service starts, deletes it, and keeps the pairing in `alamos-backend.sealed`, which an AES-256-GCM key of the Android Keystore encrypts.
A bad pushed file removes the pairing.
The origin is HTTPS with a certificate that Android trusts, or `http://127.0.0.1:<port>` behind `adb -s <serial> reverse tcp:8787 tcp:8787`.
[docs/service-api.md](../../../../../docs/service-api.md) gives the pairing file format.
The service logs the request ID and the stages of each turn in its terminal.
Stopping the request disconnects any open POST.
Android verifies each step on the hidden display.
When a shown-text goal needs image evidence, the session uses the configured
frame verifier. The default verifier reads the frame with local OCR over gRPC
Binder. Select `cloud` in the `alamos_fast_inference` global setting to send
a bounded JPEG and the target label to the backend. The backend sends both to
Claude Haiku. Each session keeps its verifier until it closes.
For a step of a version 5 plan, the request also has `contract` and `context`.
`contract` is the version of the fixed instruction text of the verifier, `verify-1`.
`context` has the app, the task of the plan and the purpose of the step.
It has no earlier step, no action and no result: the verdict is for this frame only, and a stored instruction prefix is not a record of the run.
A request for a plan of version 1 to 4 has neither key.
`read_images` reads the text of one picture: the session crops the picture area
from the same frame and asks the verifier for its lines. A cloud verifier gives
a verdict and no text, so `read_images` needs local OCR. `verifyImage` checks one
picture area with the same verifier as a shown-text goal.
After a successful voice or chat run, and after a run that failed at its last work,
Android reads the final screen before it closes the display. It sends the original request, plan, run outcome, and screen
to `POST /check` with the same request ID.
The task shows the check result. Stop cancels a pending check.
Saved plans run through the executor without a cloud check.

### Chat navigation

Opening AlamOS resumes a saved conversation. Swipe right to open History or left to open Tasks. Swipe back to return to the conversation. The menu also opens History and contains a Tasks button. Choose New in History to start a separate conversation.

| View | Content | Source |
| --- | --- | --- |
| Chat | Messages, draft, and current turn | `RunFeed` |
| History | Saved chats, search, and New | `AgentSessions.list()` |
| Tasks | Active jobs, jobs that need attention, and previous work | `TaskLedger.list()` |

`StoredChats` reads both stores on the journal thread and answers on the main thread.
The chat of a task has the id `ses_` plus the task id (`ChatLinks`).
A chat opens only while the phone does no task, so the task at work keeps its chat.
The history drawer locks and unlocks its other chats when that changes.
The actions of a turn show as one turn row of the Alamos screen, and a tap opens the row to the actions in the order of the events.
A saved chat keeps the actions and not the times, so its turn rows show no time.
The row `Waiting for <name>` is for a `ToolActivity` of the kind `AGENT`; no tool of the turn loop makes one.

## Running a sideloaded copy

`tools/alamos/sideload-mac.sh <serial>` builds and installs a debug copy without Soong.
The build compiles `alamos_ui`, `alamos_ui_platform`, `alamos_system_bar`, `alamos_bar_link` and `alamos_screen` with the app, so it needs the framework header jar that the [design system check](../../libs/ui/README.md#check) names.
The script adds `usesNonSdkApi` to the manifest of the copy, as Soong does for a module with `platform_apis`.
Without it, the image blocks the hidden APIs for the copy.
`ALAMOS_VERSION_CODE=<number>` sets the version code of the copy.
An image that holds the app accepts only a copy with a higher version code, signed with the key of the image.
`ALAMOS_SIGN_KEY=<key.pk8> ALAMOS_SIGN_CERT=<cert.x509.pem>` sign the copy with that key in place of the debug key.
A userdebug image signs the app with the test key, `build/make/target/product/security/testkey` in the source tree on the builder.
The image also accepts the update only when `persist.disable_install_time_fsverity_check` and `persist.allow_unknown_system_app_updates` are `1`; set them as root.
`ALAMOS_DEBUGGABLE=1` makes a debuggable copy.
A copy installed as an update of the image copy keeps the role and the grant.
A copy on a guest without the image copy needs them by hand:

```sh
adb shell cmd role add-role-holder android.app.role.ASSISTANT app.alamos.agent
adb shell pm grant app.alamos.agent android.permission.RECORD_AUDIO
adb shell pm grant app.alamos.agent android.permission.WRITE_SECURE_SETTINGS
adb shell am force-stop app.alamos.agent
```
