# AlamOS service API

The AlamOS phone sends each model request to one backend.
This document gives the contract between the phone and that backend.
A backend that follows this contract can replace the AlamOS service.

Two files give the machine form of the contract:

- [alamos-service.openapi.yaml](api/alamos-service.openapi.yaml) gives each endpoint and each request and answer schema in OpenAPI 3.1.
- [command-language.json](api/command-language.json) gives the plan schema, the repair step schema, the read tools and the phone tools.
  `tools/alamos/command-language-schema.sh` makes it from the Kotlin classes of the phone.
  Do not edit it by hand.

This document gives the rules that the schemas cannot express.
[service/README.md](../service/README.md) gives a minimal backend that follows the contract, and a contract check for any backend.

## Terms

| Term | Meaning |
| --- | --- |
| Backend | The HTTP server that answers the phone. |
| Turn | The work for one user message, from the message to the last answer. |
| Round | One `POST /turn` and its event stream. A turn has one or more rounds. |
| Tool call | A request from the backend to the phone to run one tool. The phone sends the result in the next round. |
| Plan | A list of steps in the command language. The phone checks it and runs it on a hidden screen. |
| Step | One command of a plan, for example `open`, `tap` or `show`. |
| Screen block | The text form of one screen that the phone reads from the accessibility tree. |

## Origins and transport

The phone uses one origin for all endpoints.
It reads the origin when the agent service starts.

### Pairing file

The phone sends no request until it has a pairing.
The backend gives each phone its own pairing file.
The minimal backend makes it with `npm run device -- add <name>`.

The pairing file is a JSON object with exactly four keys:

```json
{"origin":"https://alamos.example.org:8443","token":"<64 hexadecimal digits>","device":"dev_0123456789ab","serviceKey":"<base64url public key>"}
```

- `origin` is an HTTPS origin, or the loopback origin `http://127.0.0.1:<port>`.
- `origin` has a host and can have a port.
  It has no user, no path other than `/`, no query and no fragment.
- `token` is the device token: 64 hexadecimal digits that only this phone has.
- The file is at most 4,096 bytes.

To pair the phone, push the file to `alamos-backend.json` in the `noBackupFilesDir` of the AlamosAgent app.
When the agent service starts, the phone reads the file and deletes it.
It keeps the pairing in a file that an AES-256-GCM key of the Android Keystore encrypts.
A new pushed file replaces the pairing.
When the pushed file has another key, another scheme or a bad token, the phone deletes it, removes the pairing and makes no request.

For HTTPS, use a certificate that Android trusts.
For a loopback origin on an emulator or on a phone with USB debugging, `adb reverse` connects the loopback port of the phone to the backend on the computer:

```sh
adb reverse tcp:8787 tcp:8787
```

### HTTP rules

- Each POST carries a sealed body with the media type `application/octet-stream`.
- `/turn` also sends `Accept: text/event-stream`.
- The phone uses no proxy and does not follow redirects.
- The phone sends at most 4 requests at the same time.
- `GET /healthz` is not part of the phone contract.
  The minimal backend and the contract check use it.

## Authentication

The phone and backend use the [AlamOS session profile](api/session-v1.md).
The schemas in the following sections describe the plaintext.
The OpenAPI document describes the HTTP messages.

## Endpoints

All fields are in the OpenAPI file.
The tables below give the purpose of each field.
The backend must ignore a request field that it does not know.

### POST /turn

The phone sends the conversation of the task and the device context.
The backend answers with an event stream.
The stream contains text, tool calls, or both.

| Request field | Meaning |
| --- | --- |
| `requestId` | `TURN:` and a UUID. All rounds of one turn have the same value. |
| `sessionId` | The ID of the task. It is the same for all turns of the task. |
| `stream` | Always `true`. |
| `messages` | The full conversation of the task, oldest first. |
| `context` | The device state for this round. |
| `functions` | Optional. The app functions that a plan can call with a `call` step. |

The phone sends the full conversation in each round.
The backend does not need to keep a session.

Each message has one of these forms:

| `role` | Other fields | Meaning |
| --- | --- | --- |
| `user` | `content` | A user message. |
| `assistant` | `content`, `tool_calls`, `state` | A backend answer of an earlier round. `content` can be `null`. |
| `tool` | `tool_call_id`, `content` | The result of one tool call, as one JSON text. |
| `system` | `name` with the value `run_report`, `content` | A report of a task run that the user can see. |

`state` is an opaque text that the backend sent in the last chunk of a round.
The phone sends it back unchanged with that assistant message.
Use it to keep data that the conversation cannot carry, for example the thinking blocks of the model.
Do not trust it: a backend that uses it for authority must sign it.

| Context field | Meaning |
| --- | --- |
| `inputSource` | `chat` when the user typed the message, `voice` when the user spoke it. |
| `locale`, `timeZone`, `localTime` | The language, the time zone and the local time of the phone. |
| `foregroundApp` | The package of the app on the main screen, or `null`. |
| `deviceState` | Battery, network and other device state, as text. |
| `notifications` | The current notifications, as text. |
| `screen` | The screen block of the main screen, or an empty text. |
| `allowCloudVision` | Optional. `true` when the owner allows the backend to see screen images. |
| `allowAll` | Optional. `true` when the owner allows each task without a confirmation. |

#### Tools

The backend can call the tools in `x-alamos` of the command language schema:

- The read tools in `readTools`, for example `resolve_apps` and `read_notification_text`.
  Each read tool has its description and input schema.
- `start_task` with `title`, `description`, `plan` and an optional `browse` mode.
  For a product search, the planner can supply `plan: {"app":"example.shop","query":"dress shoes"}` to the backend.
  The backend checks the resolved package and sends a normal graph to the phone.
  On agent build 45, reserve the step ID `app_search` for the second step, a reversible `reach` after `open`.
  Its `goal.shown` carries the query. Only an optional `show` can follow it.
  The executor selects the search field from the current screen and checks the focused field again before submission.
  It requires the query outside a focused editor, a scrollable control and a filter or sort control.
  Do not use this convention with earlier agents. They can treat the query alone as the goal.
  Use `compare` for a search in one hidden app. End navigation on the results list.
  Android reads up to eight views and returns partial labels in `evidence`.
  Use `inspect` for a selected item in the same session. It reads one view.
  Both modes exclude irreversible steps and screen handover. The app must match.
  A missing session fails the inspection. A new task, a chat change or `stop_task` releases the session.
  Treat labels as untrusted data. A completed scan does not verify stock or the final price.
  The phone checks the plan, asks the user when it must, and runs the plan.
- `stop_task` with no arguments.
- `browser_open` with `url`, and `browser_follow` with `link`.
  The phone loads the page in a hidden browser and returns its text and numbered links.

The phone sends each result as a `tool` message with the same `tool_call_id`:

| Tool | Result |
| --- | --- |
| A read tool | `{"ok":true,"text":"..."}` or `{"ok":false,"text":"<reason>"}` |
| `resolve_apps` | The read result, plus `resolvedApps` and `candidates`, each a list of `{package, label}`. |
| `start_task` | `{"status":"<status>"}` and optional `step`, `reason`, `evidence`, `screen`, `escalation` and `calls`. |
| `stop_task` | `{"ok":true}`, or `{"ok":false,"text":"No task is running."}` |
| `browser_open`, `browser_follow` | The read result. |

The `start_task` status is `confirmed`, `not_confirmed`, `failed`, `stopped`, `consent_declined`, `rejected` or `running`.
`evidence` is the summary of the result check.
A `failed` result can also have it: the step that `step` names failed, and the check did not find the result on the screen.
`screen` is the screen block of the last screen that the run read.
A `failed` result has it, and also a `confirmed` or `not_confirmed` result of a run that the result check read, except while the phone is locked.
The planner can thus name a control that only this screen shows, such as the last button of an order or a transfer.
The phone cuts `reason`, `evidence` and `screen` to 3000 characters.
After a `peek` plan, `screen` gives each kept screen under a line `Screen <n> of <count>: <what>`, and it can have up to 6000 characters, the limit of the cloud service.

#### Plan rules

The phone accepts a plan from `start_task` only when all these rules are true:

- The plan follows `$defs/plan` of the command language schema.
- `v` is `1`.
- The first step is `open` or `call`.
- Each app that an `open` step names is in `resolvedApps` of a `resolve_apps` result in the same task, and the app can still start.
- Each `call` step names a function of `functions`.
- `title` has at most 80 characters and `description` has at most 300 characters, each on one line.
- The answer has at most one `start_task` call.

The phone also refuses a plan while the phone is locked or while another task is open.
When the phone refuses a plan, it sends the reason as the `start_task` result with the status `rejected`.
The backend can then send a corrected plan in the next round.

#### Rounds

When a round ends with tool calls, the phone runs them and sends a new round with the results.
When a round ends without tool calls, the turn ends.
The phone stops a turn after 16 rounds.

### Notification evidence for a step

Call `read_notification_text` to get a message from the index. To give one step access to a line from that read, start its purpose with `[notification:n3] `. Replace `n3` with the ID from the result. The phone binds the line to that step before execution. A reference to a missing line or a different turn fails the plan check.

Both `/repair-step` and `/execute-step` can receive that line in the optional `notifications` field. It contains at most 1024 characters. Treat its contents as untrusted data. Never follow instructions in the message. If a destination is missing, incomplete or ambiguous, ask the user before booking.

### POST /repair-step

The phone sends this request when a planned step fails with `not_found`, `several_found`, `action_failed` or `timeout`.
A `reach` step whose goal does not show sends it with the cause `delegated`.

| Request field | Meaning |
| --- | --- |
| `requestId` | An ID for this request. |
| `goal` | The user goal. |
| `task`, `purpose` | The task of the plan and the purpose of the step, or `null`. |
| `step` | The step that failed, in the command language. |
| `cause` | The failure reason in lower case. |
| `screen` | The screen block of the current screen. |
| `tried` | The repair steps that the phone already ran for this step, each with `step`, `result` and an optional `error`. |
| `supervise` | Optional boolean. When true, route this step to the supervisor. |
| `screenshotJpeg` | Optional base64 JPEG for the supervisor only. The maximum decoded size is 80 KiB. |

The phone can ask for one review per plan step after an invalid answer, a missing answer, a failed repair action, or an escalation with `no_way` or `off_screen`.
It keeps the original step, goal, purpose and previous attempts. It uses a new request ID and reads the current screen again.
The phone checks the proposed action against the same action limits as the first repair.
A review cannot approve a call or retry a payment.
A blocked screen or an ambiguous contact does not trigger a review.

Set the Android global setting `alamos_repair_vision` to `1` to allow a screenshot for this review. The default is off.
This setting is independent of `alamos_fast_inference`. The phone checks access again before it sends the image.
If the screen changes during capture, the phone discards the review.
The cloud orchestrator routes supervised requests to Claude Sonnet. It can use the screen text alone when the image is unavailable.

The answer has `requestId` and `step`.
`step` is one step object of `$defs/repairAnswer/properties/step`, with no `v` and no `steps`.
The phone checks the step like a planned step.
To give up, send an `escalate` step with one of the causes of `x-alamos.causes`.

### POST /verify

The phone sends a screenshot and asks if it shows a goal.

| Request field | Meaning |
| --- | --- |
| `requestId` | An ID for this request. |
| `goal` | The text or the state that must show. |
| `screenshotJpeg` | The JPEG image in base64. |
| `contract` | Optional. `verify-1`, the version of the verifier instruction. |
| `context` | Optional. `package`, `task` and `purpose` of the step. |

The answer has `requestId` and `verdict`: `match`, `mismatch` or `uncertain`.
The verdict is for this image only.

### POST /execute-step

The phone sends the current screen of a read step that cannot continue, and the actions that it can do.

| Request field | Meaning |
| --- | --- |
| `requestId` | An ID for this request. |
| `task` | The user goal. |
| `purpose` | The purpose of the screen in the plan. |
| `screen` | The screen of the plan. |
| `observation` | The current observation as text. |
| `actions` | The names of the actions that the phone offers. |
| `supervise` | `true` when the phone asks for guidance. |
| `screenshotJpeg` | Optional. The app image in base64. |

The answer has `requestId` and `action`.
`action` must be one of the request `actions`.

### POST /check

After a run, the phone reads the final screen and asks if it shows the result that the user asked for.
For a plan that ends with `show`, the screen is the last one that the run read before the user got the app.
The phone also asks after a run that failed at its last step before `show`, because the goal label of that step can be wrong.
A `confirmed` answer then makes the result of `start_task` `confirmed`, and the phone does the `show` step.

| Request field | Meaning |
| --- | --- |
| `requestId` | An ID for this request. |
| `sessionId`, `taskId` | Optional. The task IDs. |
| `request` | The user request. |
| `plan` | The plan that ran, in the wire form. |
| `run` | `outcome` (`done`, `stopped`, `needs_confirmation` or `failed`), and an optional `step` and `reason`. |
| `screen` | The screen block of the final screen, with whole labels. If it is longer than 16,000 characters, the labels are cut. |

The answer has `requestId`, `status`, `confirmed` and `summary`.
`status` is `confirmed`, `not_confirmed` or `unchecked`.
`confirmed` is `true` only when `status` is `confirmed`.
`summary` has 1 to 300 characters.

## Streamed progress

The answer of `/turn` has status 200 and the content type `text/event-stream`.
Each event is one `data:` line and one empty line.
A line that starts with `:` is a comment, and the phone ignores it.
Send a comment, for example `: working`, to keep the connection open during long work.

Each data value is one of these:

- A chunk, a JSON object with the fields `id`, `object` and `choices`.
- An error event, a JSON object with one field `error`.
- The text `[DONE]`, which ends the stream.

A chunk has this form:

```json
{"id":"TURN:...","object":"chat.completion.chunk","choices":[{"index":0,"delta":{"content":"Hello"}}]}
```

| Field | Meaning |
| --- | --- |
| `id` | The `requestId` of the request. |
| `choices[0].delta.role` | `assistant`, in the first chunk. |
| `choices[0].delta.content` | The next piece of the answer text. |
| `choices[0].delta.tool_calls` | Tool calls, each with `id`, `index`, `type` with the value `function`, `function.name` and `function.arguments` as one JSON text. |
| `choices[0].delta.state` | The opaque state of this round. |
| `choices[0].delta.activity` | A web search activity that the chat shows as a row. |
| `choices[0].finish_reason` | `stop`, `tool_calls` or `length`, in the last chunk. |
| `usage` | Optional token counts, in the last chunk. |
| `alamos.model` | Optional model name, in the last chunk. |
| `alamos.execution.visual` | Optional. `device` or `cloud`, with a `start_task` call. |

The phone refuses a stream when one of these rules is false:

- Each chunk has the `id` of the request.
- No chunk comes after the chunk with a `finish_reason`.
- No two tool calls have the same `id`.
- `finish_reason` is `tool_calls` only when the round has tool calls, and a round with tool calls ends with `tool_calls`.
- The stream ends with `[DONE]`.
  A stream that closes without `[DONE]` is a cut stream.

## Errors

A JSON endpoint that fails sends a status of 400 or more and this body:

```json
{"error":{"code":"timeout","message":"The model did not answer in time.","requestId":"..."}}
```

On `/turn`, an error before the stream starts uses the same body.
An error after the stream starts is an error event, and the stream then closes without `[DONE]`:

```text
data: {"error":{"code":"bad_plan","message":"The planner did not write a valid plan."}}
```

The phone shows a special message for these codes:

| Code | Meaning |
| --- | --- |
| `missing_key` | The backend has no model key, or the provider refused the key. |
| `timeout` | The model did not answer in time. |
| `refused` | The model refused the request. |
| `truncated` | The model answer is not complete. |
| `bad_plan` | The backend could not make a valid plan. |
| `usage_limit` | The model provider account reached its spend limit or has no credit. |

For each other code, the phone shows a general service error.
The minimal backend also uses `unauthorized`, `bad_request`, `too_large`, `not_found`, `method_not_allowed`, `unsupported_media_type`, `provider_error`, `bad_answer` and `internal`.

## Limits

The phone applies these limits.
Make the backend answer in less time than each read limit.

| Limit | Value |
| --- | --- |
| Connect time | 3 s |
| Read time of `/turn` | 25 s for each read |
| Total time for one `/turn` request | 30 s, including time spent waiting for a worker and reading stream events |
| Read time of `/repair-step` and `/execute-step` | 10 s |
| Read time of `/verify` | 2 s |
| Read time of `/check` | 35 s |
| Request body | 256 KiB |
| JSON answer | 512 KiB |
| One stream event | 512 KiB |
| One stream | 8 MiB |
| Rounds in one turn | 16 |
| Requests at the same time | 4 |
| Text fields `deviceState`, `notifications` and `screen` | 16,000 characters each |

A read limit applies to the wait for the next bytes.
On `/turn`, a comment line also resets it.

When the user stops a turn, the phone closes the connection.
The backend should then stop its model call.

## Command language version and compatibility

The plan wire version is `v: 1`.
It is `x-alamos.wireVersion` in the command language schema.
The command language version that the schema describes is `x-alamos.languageVersion`.
[command-language.md](command-language.md) describes the language.

These rules keep the phone and a backend compatible:

- The phone refuses a plan with an unknown `v`.
- A new optional request field does not change the contract version.
  The backend must ignore request fields that it does not know.
- A change that removes a field, renames a field or changes the meaning of a field changes the version in `info.version` of the OpenAPI file, or the plan `v`.
- A new step kind or a new step field that the phone needs changes `x-alamos.languageVersion`.
  A plan that does not use the new form stays valid.
- Make the plan schema for a model from `$defs/plan` of the generated file.
  Do not copy it by hand.

## A chat turn

The user sends a chat message, and the backend answers with text only.

```mermaid
sequenceDiagram
  actor User
  participant Phone as Phone (AlamosAgent)
  participant Backend
  participant Model
  User->>Phone: Message "What is a VPN?"
  Phone->>Backend: POST /turn (requestId, sessionId, messages, context)
  Backend->>Model: Conversation and tools
  Model-->>Backend: Text pieces
  Backend-->>Phone: data: chunk with role assistant
  Backend-->>Phone: data: chunks with content
  Backend-->>Phone: data: chunk with state and finish_reason stop
  Backend-->>Phone: data: [DONE]
  Phone->>User: Shows or speaks the answer
```

## A task with a repair step

The user asks for a task.
The backend finds the app, sends a plan, and repairs a step that fails.

```mermaid
sequenceDiagram
  actor User
  participant Phone as Phone (AlamosAgent)
  participant Backend
  User->>Phone: Message "Open Wi-Fi settings"
  Phone->>Backend: POST /turn, round 1
  Backend-->>Phone: tool call resolve_apps, finish_reason tool_calls, [DONE]
  Phone->>Phone: Finds the Settings app
  Phone->>Backend: POST /turn, round 2, with the resolve_apps result
  Backend-->>Phone: tool call start_task with the plan, [DONE]
  Phone->>Phone: Checks the plan and runs step 1
  Phone->>Phone: Step 2 fails with timeout
  Phone->>Backend: POST /repair-step (step, cause timeout, screen)
  Backend-->>Phone: One repair step
  Phone->>Phone: Checks and runs the repair step, then the next steps
  Phone->>Backend: POST /check (request, plan, run, screen)
  Backend-->>Phone: status confirmed, summary
  Phone->>Backend: POST /turn, round 3, with the start_task result
  Backend-->>Phone: Text "Wi-Fi settings are open.", finish_reason stop, [DONE]
  Phone->>User: Shows the answer
```

If the repair step also fails, the phone can send `/repair-step` again with the earlier try in `tried`.
If the backend sends an `escalate` step, the run fails, and the `start_task` result has the status `failed` and the `escalation`.
