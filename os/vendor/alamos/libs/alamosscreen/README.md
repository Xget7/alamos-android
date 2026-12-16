# Alamos screen

`alamos_screen` draws the Alamos screen.
It is built from the [AlamOS design system](../ui/README.md) and uses the public API only.

```kotlin
val screen = AlamosScreen(context)
screen.onClose = { finish() }
screen.onSend = { text -> /* a new request */ }
screen.onStop = { /* stop the task */ }
screen.onAction = { id -> /* the choice of the user */ }
screen.onDiscard = { /* end the recording and send nothing */ }
screen.onReview = { /* end the recording and keep its text as a draft */ }
screen.onSendVoice = { /* end the recording and send it */ }
screen.onTalk = { /* start a recording */ }
screen.level = { 0.4f }                      // the loudness of the voice; the screen reads it on each frame while it records
screen.showVoice(AlamosVoice.HEARING)        // NONE, HEARING or THINKING
screen.notice(VoiceNotice.NOT_HEARD)         // NOT_HEARD, NO_MICROPHONE or null
screen.draft("Set a timer")                  // puts the text in the text input and opens the keyboard
screen.compose("")                           // a chat with no task: "" is the empty chat, a text is the sent request
screen.show(TaskState(title, status, thread, step, steps, reached, actions, result))
```

`AlamosScreen.show` draws one snapshot.
The screen holds no task logic: the owner of the task makes each `TaskState`.

## Layout

| Part | Content | Rule |
| --- | --- | --- |
| Header | With a task card: the name of the task, the close button, the status chip, and for a proposed task the step that Alamos cannot undo with Accept and Decline. During chat: a menu button at the start and a voice button at the end | It stays in place. Messages scroll behind the header. At rest, the first message clears the controls. The voice button hides while the screen records or thinks. |
| Empty chat | The greeting, the question, the suggestion stack | It shows after `compose("")`, in the middle of the space between the header and the text input. It hides while the keyboard is open, and shows again when the keyboard closes on an empty chat. |
| Thread | The messages, then the task group: the step row, the written reply, the step screenshots, the step list and the result card | It scrolls below the header and passes under the text input. |
| Launcher keyboard shortcut | A compact input sheet above the keyboard | Home stays visible until the user enters text. The chat opens with the same editor and draft. A tap outside the empty sheet dismisses it. |
| Text input | One line of text and one button | It has a graphite surface over the black conversation. It moves with the keyboard. |

The task card heads the screen while a task is proposed, while a task works on a screen of the phone, and for a task with no messages.
A task that only calls functions keeps the chat header, because it ends at once.

The thread draws messages directly on the conversation background. User text aligns to the end. Replies can use Markdown headings, emphasis, lists, links, quotes, fenced code and tables. The catalog scene `chat-typography` shows a sample reply.
While Alamos writes a reply, the thread shows only the steady part of the text.
An unfinished table waits until its first row is complete, and then grows one complete row at a time.
A table row with a different number of cells than the header shows as plain cells: it gets no tiles and no bars.
Unfinished emphasis, code and links show with their style and without their marker.
The catalog scene `chat-writing` shows a reply that Alamos writes.

An ambiguous app lookup shows the installed choices with their icons. A tap continues the current request.

The work of Alamos for one user message shows as one turn row.
The turn row holds the tool steps and the text that Alamos writes between them, and the reply shows below the row.
While the turn runs, the row shows the running step or the thinking label with its icon, a shine and the time, for example "Looking up apps · 4s".
The time counts each second while the row is on the screen.
When the turn ends, the row names the first two kinds of step with their last state, for example "Looked up apps and started a task", and counts the other steps.
A turn with no steps shows "Working for 4s" while it runs.
When that turn ends after 10 seconds or more, the row shows "Worked for 12s" and stays; when it ends sooner, the row fades out and the rows below move up.
A tap on a row with steps opens it: the steps and the text between them show under the row in their order.
Each one is a short grey line in line with the text of the row, with no icon and no chevron, and the lines are 24dp apart.
The catalog scene `work-reasoning` shows a turn row with text between its steps.
A second tap closes it.
The row has no divider line.
Only the last message of the user has a time under it. The row of the time comes with the message, and the time comes into it when Alamos reads the message. The row does not move to a later message: the earlier row goes and a new row comes with the new message.

New rows come down into their place from top to bottom.
A row that goes fades out, and the rows below it move up to their new place.
When the thread is at its end, the rows below stay and the rows above move down, so the end of the thread does not jump.
A row that enters above other rows starts to show after `Motion.MAKE_ROOM_MS`, when the rows below have moved more than half away, so the new row does not show on top of them.
The thread follows its end: when the height of the content changes, the screen scrolls to the end.
A scroll of the user away from the end stops the follow, and a scroll back to the end starts it again.
A reply that is longer than the screen stops the follow one time: the screen scrolls to the start of the reply and stays there, so the user reads from the first line.
A scroll of the user to the end starts the follow of that reply again.
A reply that a chat opens with does not stop the follow.
The catalog scenes `chat-long-0` and `chat-long-1` show a long reply that arrives.
The open step list stops the follow, so the list stays in view.
A new message of the user, a new chat and the close of the step list start the follow again.
The thinking row goes at once, because the next row comes into its place.
Each movement is a spring of `alamos_ui` and stops when animations are off.

The groups are 24dp apart, and the parts of one group are 8dp apart.
The screen fills its window from edge to edge and keeps the system bars clear by itself.

## State

| Field | Meaning |
| --- | --- |
| `title` | The name of the task. A new title starts a new thread. |
| `status` | `PROPOSED`, `RUNNING`, `DONE`, `INCOMPLETE`, `STOPPED` or `INTERRUPTED`. Only `PROPOSED` waits for the user: the task has not started and the actions are Accept and Decline. After the first step, a task works or it has ended. |
| `thread` | The messages. While the title is the same, the thread only grows, and a new message comes in with a movement. In an open turn row, a message with one `ToolActivity` that has a `web` value shows as an activity row: one line with the state of the web search or the page, which moves while the state is `RUNNING`. A tap opens the query or the address and the sources, and a tap on a source calls `onOpenLink`. A row changes its state in place. |
| `step` | The phase of the task, a short fact about the end such as "9 steps in 41 s", or the cause of a stop. It does not repeat the status. While the task works, the text stays on one line; after the end it shows in full. |
| `steps`, `reached` | The plan and the index of the current step. With a plan, a tap on the step row opens and closes the step list. While the task works, the step row ends with the counter, for example "2 of 5". |
| `snapshots` | Each completed execution step has its own number, action, outcome and optional screenshot. Use the previous and next arrows to see its image. The screen follows new steps until the user selects an earlier step. The screenshot has its full size as soon as the step shows. The screenshot of the step before stays until the new image is ready, and the new image fades in over it, so the rows below do not move. |
| `actions` | The choices of the user now. `primary` marks one choice at most. The task card shows them: the primary choice is a white button and the other choice is text with no fill. |
| `result` | What the task found. `SummaryResult` is one plain sentence, such as "Data Saver is on."; the conversation shows it as an assistant reply after the run ends. `RideResult` shows as a card, and the choices go into the card. With no step text, the step row is hidden. |

The status sets the chip and the mark of the step row.
The chip, the step row and the step list are white and grey only.
The button stops while the status is `RUNNING` or `answering` is true, and sends the text if not.
`answering` is true when the task ended and Alamos still writes its answer.
With `textInput` false, the text input shows only while the task can be stopped, and it takes no text; only Stop acts.
The step list shows each step under the name of its app, with a mark for done, current and not started.
Nothing moves in the list: the step row has the one moving indicator.
A message does not repeat what the result card shows.
`TaskState.kt` uses no Android class; its tests run with `tools/alamos/ui-check-mac.sh`.

## Empty chat

- The greeting follows the local hour: morning from 5, afternoon from 12, evening from 18.
  `dayPartOf` in `Greeting.kt` holds this rule, and its tests check it.
- With `userName`, the greeting ends with the name; with no name, it is the greeting only.
- The question is on the next line in the secondary colour.
- The suggestion stack shows one `Suggestion`: an icon, a title and one line of text.
  The edge of a second card shows below it when there are two or more.
  A tap calls `onSend` with the `prompt` of the suggestion; a horizontal fling shows the next suggestion.
- `suggestions` holds the list; the default is `defaultSuggestions`.
- The empty chat goes when a request is sent, when a `TaskState` shows and while the voice is `THINKING`.

## Voice

While the Alamos screen is in front, the voice of the user shows in the screen, and the host of the [system bar](../systembar/README.md) hides the bar.

| `AlamosVoice` | Text input |
| --- | --- |
| `NONE` | The text field and its button. |
| `HEARING` | The hearing row: cancel, the level trail, stop and send. The text field and its button are not there. The thread stays in view. |
| `THINKING` | The text field and its button. The turn row of the last turn shows the thinking label. When that turn has no row or its reply has started, the thread ends with the thinking row. |

- When the voice session opens, its screen comes up from `Motion.SESSION_RISE` and from `Motion.SESSION_START_ALPHA` as one motion with `Motion.fade`.
  When it closes, it goes down by `Motion.SESSION_LEAVE` and fades out with `Motion.medium`.
- When the voice changes to `HEARING`, the recorder replaces the text field in the same slot above the tabs.
  From 140 ms the parts of the hearing row fade in and move 8dp from the end with `Motion.fade`, one after the other, 40 ms apart.
  The row looks in place within 500 ms.
  `HearRowMotion.kt` holds these cues, and its tests check them.
- When recording ends, the text field returns to the same slot.
- Cancel calls `onDiscard`, stop calls `onReview` and send calls `onSendVoice`.
  After one tap the three buttons are off until the next recording, so one recording gives one call.
  The screen does not change the voice by itself: the owner of the turn calls `showVoice`.
- The level trail shows the loudness of the last seconds: one mark each 60 ms, the newest at the end, a dot for silence.
  `LevelTrail.kt` holds the samples, and its tests check them.
- Stop is not there when the shown task takes no text, because a draft could not be sent.
- `draft` puts the text of a reviewed recording in the text field and opens the keyboard.
- `notice` replaces the hint of the text field with one sentence: nothing was heard, or the microphone is not available.
- While the voice is `HEARING`, the recorder stays available even if typing is disabled. The keyboard closes.
- The hearing row draws on each frame only while it records, is attached and shows.
- The thinking row is one [`ShineLabel`](../ui/README.md#components) with the brain icon, in line with the text of a message of Alamos, with no card behind it.
  It shows after the last message, and the step row stays below it.
- When a new `TaskState` brings a thread that ends with a message of Alamos, the thinking row goes, the voice becomes `NONE`, and the message comes in with its movement.
  `answers` in `AlamosVoice.kt` holds this rule, and its tests check it.

## Catalog

`AlamosUiCatalog` is a developer app that shows the [system bar](../systembar/README.md) and this screen with scripted scenes.
No product installs it.

```sh
KOTLIN_HOME=<kotlin compiler directory> tools/alamos/ui-catalog-mac.sh
adb install -r .build/alamos-mac/catalog/AlamosUiCatalog.apk
adb shell am start -n app.alamos.catalog/.CatalogActivity                    # starts at the first scene
adb shell am start -n app.alamos.catalog/.CatalogActivity --es state done    # starts at one scene
```

Volume down shows the next scene, and volume up shows the scene before.
The controls of the bar and of the screen change the scene too.
The scenes of the screen are `running`, `done`, `summary`, `incomplete`, `proposed`, `sign-in`, `declined`, `stopped`, `interrupted`, `typing`, `empty-hearing`, `hearing` and `thinking`.
`typing` shows the empty chat.
While the Alamos screen is open, a tap on the voice pill shows the hearing row, and send shows the thinking row.
While the thinking row shows, the intent with `--es state running` stands in for the answer: a message of Alamos comes into the thread.
A close while the screen records discards the recording; a close while Alamos thinks gives the thinking to the bar.
The scenes of the bar have names that start with `bar-`; `Scenes.kt` has the full list.
The catalog has one window, so the bar blurs the catalog itself and the keyboard covers the bar.
