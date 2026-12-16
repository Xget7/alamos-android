# Alamos service workflow

[Rendered architecture diagrams](orchestrator-architecture.html)

## From a request to a verified action

```mermaid
flowchart TD
  Request["Voice, chat, or approved external request"] -->|Message| Run["RunService"]
  Run -->|POST /turn with the session and the device context| Claude["Claude answers or calls a tool"]
  Claude -->|Text stream| Chat["Chat thread on the Alamos screen"]
  Claude <-->|Read tools and resolve_apps| Lookup["Android reads and launcher inventory"]
  Claude <-->|Hosted web search| Search["Web search of the provider"]
  Claude <-->|browser_open and browser_follow| Browser["Hidden browser of the phone"]
  Lookup -.->|Round after a tool call| Jev["Jev chooses Sonnet or Opus"]
  Jev -.-> Claude
  Claude -->|start_task with a versioned plan| Check["Android validates the plan"]
  Check -->|Checked plan and session| Exec["PlanRunner runs and verifies each step"]
  Exec -->|Input and evidence| Screen["Hidden screen"]
  Exec -.->|Optional image check| Verify["OCR or cloud vision"]
  Exec -->|Step records| Journal["Journal"]
  Exec -->|Final screen and outcome| Result["Claude checks the result"]
```

The turn request contains no app catalog.
Claude calls `resolve_apps` to find an app.
Android returns exact matches and lists known ride alternatives separately.
If Uber is missing, Alamos can offer DiDi, and the user answers in the chat.
Android accepts a plan only when each app that it opens is an exact match of a `resolve_apps` call in the same session and is still launchable.

For current information, Claude uses the web search of the provider; the service reports each search to the phone, and the chat shows it as an activity row.
For a page that the user names, Claude calls `browser_open` and `browser_follow`; the phone loads the page in a hidden WebView and returns its text and links.

For a scroll, the goal is a named row. The executor uses the accessibility tree and skips the scroll if the row is already visible. A successful dispatch starts the goal check.

Android 17 disables window and activity transition animations when it creates each ComputerControl display. The `ComputerControlSessionImpl` constructor calls `setAnimationsDisabledForDisplay(displayId, true)` with the new display ID. WindowManager returns zero for both animation scales on that display. The default Shell transition handler also skips a transition if any of its roots has animations disabled. A transition that spans two displays can therefore skip animation on both. Apps still control their own animations and scrolling.

Android sends `allowCloudVision: true` in the context of `/turn` when the device owner selects cloud vision (`alamos_fast_inference=cloud`).
The backend can return `execution.visual` with the `start_task` call.
A value of `device` keeps visual checks on the device.
A value of `qwen` allows Qwen to check a shown label on the visible app crop while the setting is enabled.
A response that omits this field uses the existing device setting.
Android keeps receipt text recognition and receipt matching evidence on the device in all modes.
The executor still checks the target app, window coverage, sensitive fields and lock state before it sends a frame.

### When a read step cannot proceed

Claude assigns a purpose to each screen in the plan. Android uses its accessibility tree to try the planned action first. If a read needs navigation, Android offers the screen executor actions that apply to the current screen. A missing navigation tap can also be skipped when the next read already has a visible target. This applies to transaction rows, receipt images and named values.

With cloud vision enabled for the run, Android sends `POST /execute-step` with the user goal, the screen purpose, the current observation, the app capture and the offered actions. The backend asks Qwen for one choice. A configured GPT OSS executor uses the text observation. With supervision enabled, an explicit request for guidance gives Claude Sonnet one chance to select an offered action or stop. The user goal holds the first request of the task and the latest request, so a task with many corrections stays in the 16,001-character limit.
Android does not shorten a longer goal; it refuses the recovery.
When the step ends or the run stops, Android cancels the decision request.
A request that waits for the worker is not sent, and an active request is disconnected.
Android checks the screen again before it acts. Each screen has its own observations and decision IDs. The Android trace and backend trace share the decision ID.

### When a planned step fails

A step that fails with `not_found`, `several_found`, `action_failed` or `timeout` gets a step repair before the run fails.
[ADR 0005](adr/0005-qwen-repairs-a-failed-step-and-escalates-to-claude.md) records the design.
A `reach` step whose goal does not show sends the same request at once with the cause `delegated`, and runs no planned action ([ADR 0007](adr/0007-the-planner-names-results-and-qwen-finds-the-controls.md)).

1. `PlanRunner` reads the screen of the lane again.
   It asks no repair while a password field is on the screen.
2. `ServiceStepRepair` sends `POST /repair-step` with the user goal, the task, the failed step, its purpose, the cause, the screen block and the tried repairs.
3. The backend asks Qwen for one repair answer of the newest command language version, with an 8-second deadline.
4. `PlanCheck.repair` checks the answer on the screen block that Qwen got, with the class ceiling of the repair.
5. A valid step runs on the hidden screen, and the chat shows a Qwen row for it.
   A rejected answer goes back with the errors of the check.
6. `done` ends the failed step, and the plan continues.
   `done` does not end a `reach` step: that step ends only when its goal shows.
   `escalate`, no answer, or the end of the budget ends the run.
   The task result then carries `escalation` with `kind` (`escalated`, `failed`, `no_budget` or `unavailable`), `cause` and `tried`, and Claude plans again from it.
   The journal writes an `escalated` row with the kind, the cause and the count of tried repairs.
   The task line names the failure, the count of repair steps and why Qwen stopped, also for a plan run from `LaneProbe`.
   The backend log of `step_repair` writes `why`, `reason` (the meaning of the cause), `failure` and `tried`.

The repair needs a screen that the phone can show: no private content and no lock screen.
It does not depend on the cloud vision setting.
A step gets at most five repair requests, a `reach` step at most ten, and a run at most twenty.

## Screen ownership and parallel plans

The sequential executor gives each running plan one `HiddenScreen`. Opening another app moves that app to the front of the same session display. A screenshot in the step history shows what that session could capture for the selected step.

A plan with a step graph gives each screen name its own ComputerControl session, and each session has its own virtual display.
The planner identifies a step, its screen and the typed results that it needs.
Android validates these dependencies, runs steps on different screens at the same time, and runs the steps of one screen in plan order.
An older saved device plan (formats 1 to 4) has one screen and keeps its order. Cloud plans use the current graph with wire field `v: 1`.

`SessionOpener` opens the sessions one after the other before the first step.
The name of a session is `Alamos ` and the screen name, because the system refuses two open sessions with one name from one app.
The plan contract has no screen count limit.
The platform limit is two open sessions for each device (`MAXIMUM_CONCURRENT_SESSIONS`); the system refuses the third request with `ERROR_SESSION_LIMIT_REACHED`.
The run then closes the sessions that it opened, runs no step and fails with the cause `SCREEN_LIMIT`.
A plan with more than two screens needs a platform patch that raises this limit.

For example, one step reads transactions in Mercury on the screen `bank` and another reads receipts in Photos on the screen `gallery`.
A third step, `match`, has no screen.
It starts only after both reads succeed, and it pairs a row with a picture only when the date and the total agree and no other row or picture fits.
A row or a picture with no reliable pair stays pending.

Two platform faults are open on this image:

- The session permits a screenshot only after it sees a top-activity change with a visible task.
  When the first change arrives before the task is visible, the session refuses each screenshot until it closes, and a `read_images` step fails at its 20 s deadline.
- The emulator host does not release graphics memory after a session closes.
  Each run adds about 250 MiB (one session) to 280 MiB (two sessions) on the host GPU, and the emulator process stops when the GPU memory is full.
  Restart the guest to release the memory; the user data stays.

## How the executor checks one step

```mermaid
flowchart TD
  Start["PlanState starts an ActiveStep"] --> Read["Read the accessibility tree"]
  Read -->|Goal already holds| Skip["Record skip"]
  Read -->|Shown label needs image evidence| Image["Check image for this step and screen state"]
  Image -->|Match before input| Skip
  Image -->|Mismatch before input| Fresh["Read a fresh tree"]
  Fresh -->|Goal holds| Skip
  Read -->|Action needed| Send["Record before row and dispatch once"]
  Fresh -->|Action still needed| Send
  Send -->|Dispatch completes| Wait["Wait for goal evidence"]
  Wait -->|Fresh tree or image confirms goal| Done["Record result"]
  Image -.->|Uncertain before input| Pending["Wait for a screen event"]
  Pending -->|New screen state| Read
  Platform["Platform deadline"] -.->|Active step expires| Fail["Record failure and end run"]
```

For a shown-label goal in a screen with an image, a current image match can skip input. A mismatch requests a fresh accessibility tree. The executor checks the goal again and uses that tree to resolve the action. An uncertain result waits for new evidence until the deadline. Scroll uses accessibility evidence.

PlanState serializes screen events and asynchronous results. One ActiveStep owns each step. It checks the step identity and deadline before accepting evidence. An image verdict applies to its screen state. A screen change makes an outstanding verdict stale. Screen events drive reads. The platform also schedules bounded recovery reads. HandlerDeadlines uses Android uptime. The limits are 10 s for open and call, 5 s for tap, scroll, the gesture steps and key, and 3 s for type and set.

## How RunService connects the executor

```mermaid
flowchart TD
  Service["RunService builds and connects dependencies"] -->|Constructor arguments| Runner["PlanRunner"]
  Runner --> State["PlanState<br/>One per run"]
  State --> Step["ActiveStep<br/>One at a time"]
  Step <-->|Screen reads, actions, and events| Screen["Screen adapter"]
  Step <-->|Schedule, cancel, and expire| Timer["Deadlines<br/>Android timer"]
  Step -->|Step records| Journal["Journal"]
  Journal -->|Android implementation| Sqlite["SQLite journal"]
```

RunService passes SessionScreen, HandlerDeadlines, SqliteJournal and SqliteTaskLedger to the run. PlanRunner writes through Journal. SqliteJournal uses JournalDatabase and its SQLiteOpenHelper for database creation and upgrades. The journal records a before row and a result row for dispatched steps. A skipped step has one no-action row. A step that ends in an escalation gets one more `escalated` row with the kind, the cause and the count of tried repairs. Typed text stays out of the journal. SqliteTaskLedger keeps one session ID for the profile, the selected task and its turns. A turn holds the request ID, the text, the run link, the plan, the state and the check result. The request writes its ID before dispatch, and a repeated ID is not planned or run again. If the ledger cannot write the turn or the session, the request ends before dispatch: a request with no durable turn has no duplicate guard. A wake continues the conversation on the screen and starts a task when no task is selected. A typed reply names the task that the screen shows, and a reply that names another task is refused. A resumed run names the task of its interrupted run.

## Runtime calls and process boundaries

```mermaid
sequenceDiagram
  actor Entry as Voice, chat or external agent
  participant Run as RunService / RunFeed
  participant Loop as AgentTurnLoop
  participant API as Alamos service
  participant Exec as PlanRunner / ActiveStep
  participant OS as SessionScreen / ComputerControl
  participant Timer as HandlerDeadlines
  participant Image as Image verifier
  participant DB as Task ledger, session and journal
  Entry->>Run: Submit UserRequest with task intent
  Note over Entry,Run: A wake continues the conversation on the screen. A reply that names another task is refused.
  Run->>DB: Write request ID and text before dispatch
  Note over Run,DB: If the ledger cannot write, no request is sent.
  Run->>Loop: send(request)
  Loop->>DB: Add the user message to the session
  Loop->>API: POST /turn with requestId, sessionId, messages and context
  Note over API: The service keeps no conversation. Claude answers first.
  API-->>Loop: Text and tool calls as a server-sent event stream
  Loop-->>Run: Text deltas for the chat thread
  loop Each tool round, at most 16 rounds
    Loop->>Loop: Run read tools and resolve_apps on the phone
    Loop->>API: POST /turn with the tool results
    Note over API: Jev chooses Sonnet or Opus for the round.
    API-->>Loop: Text and tool calls
  end
  Loop->>Run: start_task with title, description and plan
  Run-->>Loop: PlanCheck accepts the plan, or the call is rejected
  opt Step that cannot be undone while Allow All is off
    Run->>Entry: Task card asks for Accept or Decline
    Entry-->>Run: Accept gives the task consent, or Decline ends the task with consent_declined
  end
  Run->>DB: Write the plan and its run link
  Run->>OS: SessionOpener requests a session for target apps
  OS-->>Exec: Authorized session
  loop Each step
    Exec->>Timer: Arm deadline for verb
    Exec->>OS: Read accessibility tree and check goal
    opt Shown label needs pre-action image evidence
      Exec->>Image: Verify label for current screen state
      Image-->>Exec: Match, mismatch or uncertain
      opt Mismatch for current screen state
        Exec->>OS: Read a fresh tree before resolving action
      end
    end
    alt Goal already holds
      Exec->>DB: Write skip row
    else Evidence still uncertain
      Note over Exec,OS: Wait for a screen event or expiry.
    else Action needed
      Exec->>DB: Write before row
      Exec->>OS: Open, tap, type or scroll once
      OS-->>Exec: Dispatch result
      loop Until goal holds or step ends
        OS-->>Exec: Screen event
        Exec->>OS: Read fresh tree and check goal
        opt Shown label needs image evidence
          Exec->>Image: Verify label
          Image-->>Exec: Match, mismatch or uncertain
        end
      end
      Exec->>DB: Write result row
    end
    opt Deadline reached while step is active
      Timer-->>Exec: Expired
      Exec->>DB: Record failure
    end
    Exec->>Timer: Cancel deadline on step exit
  end
  opt Run done, or failed at its last work
    Exec->>OS: Read final screen
    Run->>API: POST /check
    API-->>Run: Claude returns the task result
  end
  Run-->>Loop: start_task result with the run end and the check result
  Loop->>API: POST /turn with the result
  API-->>Loop: Closing line of Alamos
  Loop-->>Run: Text for the chat thread
```

When a frame needs a crop, Android reads RGBA rows into a bounded bitmap with a maximum edge of 1,280 px. Cloud vision encodes JPEG into an 80 KiB buffer. Device OCR uses a HardwareBuffer handle across the process boundary.

| Component | Where it runs | Responsibility |
| --- | --- | --- |
| AlamosVoiceInteractionService and AlamosSessionService | Android assistant | Accept voice and chat input. |
| ExternalRequestActivity | Android debug build | Shows an external MCP request for approval. A toast reports a busy service. |
| RunService | Android service | Owns the task binder and creates the executor dependencies. Android can stop it when idle. |
| SessionOpener, PlanRunner and SessionScreen | Classes inside the assistant | Open a ComputerControl session, dispatch input and verify the result on its display. |
| HandlerDeadlines and SqliteJournal | Android platform adapters | Schedule deadlines. Store step records in SQLite. |
| OcrBridge and OcrService | OCR app processes `:bridge` and `:recognition` | A signature-protected content provider receives a HardwareBuffer. It calls `alamos.ReceiptOcr/Read` over gRPC Binder. ML Kit returns text lines. |
| Cloud orchestrator and MCP adapter | External backend host | The adapter accepts MCP over stdio. The backend calls Jev, Claude and Cerebras. A paired handset uses HTTPS. |

## Factory scroll test

Run the [factory scroll test](../tools/alamos/tests/factory-scroll/test.py) on a fresh ARM64 userdebug emulator. Use the fingerprint from the exported image inventory or its verified build properties. The test builds and installs the receipt-list fixture. It uses debug root to read the journal. It checks the initial AppOp before the first request. The journal must show one scroll dispatch and zero dispatches for the second request for the same row.

```sh
python3 tools/alamos/tests/factory-scroll/test.py EMULATOR_SERIAL EXPECTED_BUILD_FINGERPRINT
```

[Android service wiring](../os/vendor/alamos/apps/AlamosAgent/src/app/alamos/agent/RunService.kt) · [Step executor](../os/vendor/alamos/apps/AlamosAgent/src/app/alamos/agent/domain/executor/PlanRunner.kt) · [OCR bridge](../os/vendor/alamos/apps/ReceiptOcr/src/main/java/app/alamos/ocr/OcrBridge.java) · [Android cloud client](../os/vendor/alamos/apps/AlamosAgent/README.md#alamos-turn)

## Android execution timings

Enable detailed logcat events before starting the run service on the test device. The setting takes effect when the service is created.

```sh
adb shell setprop log.tag.AlamosPerf DEBUG
adb logcat -v threadtime -s AlamosPerf:D
```

Each start and finish identifies the run, step, app, verb, operation and attempt. The monotonic timestamp is in nanoseconds. The elapsed time is in microseconds. After the elapsed time, each event has the screen and the step ID of the plan. The executor measures tree reads, image reads, image verification, visible-label verification, input dispatch, postcondition waits, read retry waits, journal writes and preview captures.

For a plan with a step graph, the executor also measures these operations:

| Operation | Span |
| --- | --- |
| `dependency_wait` | From the time the step can first run to its start. `released_by` is the number of the step that ended last before it. |
| `lane` | The time one screen of the plan is in use. The step number is 0. |
| `image_wait` | The wait for one of the two image slots. The image operation that follows measures the work. |
| `join` | The local match of rows and pictures. It has the counts `rows`, `images` and `pairs`. |
| `session_open` | From the session request to the answer of the system. The outcome is `opened`, `failed_` and the platform error code, or `cancelled`. The step number is 0. |
| `session` | The time one session is open. The step number is 0. |

An image operation has `provider=local` for the recognizer on the device and `provider=remote` for the service. A step, a lane and a closed session have `display=` and the ID of the display that the screen showed. A step spans these operations. A postcondition may include several reads. Use the step span for elapsed time and the nested spans to locate work. Callback timings include the wait to resume on the serial executor. An interrupted span ends when the executor stops tracking it.

The normal journal retains its step totals with detailed logging disabled. Set the tag to INFO before the next service creation to disable detailed events. Use the backend request ID to correlate cloud stage timings. Device monotonic timestamps have a different origin from server timestamps.

### Report the timings of one run

Save the Android log and the backend JSONL log. Pass the Android run ID from the `AlamosPerf` trace.

```sh
python3 tools/alamos/run_performance.py --android android.log --backend backend.jsonl --run "$RUN_ID"
```

The JSON report lists each observed step, its screen, its outcome and its operations. Android timings use the device monotonic clock. The session window spans the first session request to the last session close. The active step time counts overlapping steps once. Operation times can overlap within a step. Each decision has a separate ID that links its capture, round trip and screen check to the backend model call.

Backend request and model durations include time spent in nested stages. The report gives the server window from the first planning request to the last planning response. It also gives the window to the last check response when present. It uses the server clock for this window. Missing stages and incomplete Android spans appear separately. Neither clock measures when the user saw the final result.

## Connect another backend

[service-api.md](service-api.md) gives the contract between the phone and a backend.
[service/README.md](../service/README.md) gives a minimal backend that follows it, and a contract check for any backend.
