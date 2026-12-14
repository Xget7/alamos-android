<div align="center">

# AlamOS

**Say what you want. The phone does the task.**

AlamOS is an Android 17 image with an agent inside the operating system.
Say "Hey Alamos" and give a task.
Alamos, the agent, does the task in your apps and checks each step.

[![Licence: Apache 2.0](https://img.shields.io/badge/licence-Apache_2.0-black)](LICENSE)
[![Android 17](https://img.shields.io/badge/Android-17-black)](#devices)
[![Version 0.1](https://img.shields.io/badge/version-0.1-black)](docs/versioning.md)
[![Xiaomi Mi 9: LineageOS 24.0](https://img.shields.io/badge/Xiaomi_Mi_9-LineageOS_24.0-555)](#devices)
[![Wake word: offline](https://img.shields.io/badge/wake_word-offline-555)](docs/wake-word/activation-graph-pipeline.md)
[![Build: userdebug](https://img.shields.io/badge/build-userdebug-lightgrey)](SECURITY.md)

<img src="docs/images/turn-thinking.png" width="30%" alt="Alamos thinks about the request">
&nbsp;
<img src="docs/images/turn-apps.png" width="30%" alt="Alamos looks up the apps for the task">
&nbsp;
<img src="docs/images/turn-steps.png" width="30%" alt="The turn row opens into the steps of the turn and the answer">

</div>

## Why AlamOS

A phone today is a grid of apps.
For one task, you open an app, find the screen, type, tap and check the result.
AlamOS moves this work into the operating system.

- **Speak, and the task is done.** One sentence starts a task. Alamos plans the steps, does them and checks each one.
- **Your screen stays yours.** Alamos works on hidden screens. You can use the phone while Alamos works.
- **Functions first, screens second.** An app can publish functions. Alamos calls a function before it uses a screen.
- **It asks before a step it cannot undo.** A step that orders, pays or cannot be undone waits for your Accept, unless you set Allow All.
- **The wake word stays on the phone.** A small native model listens for "Hey Alamos" offline, and a second model confirms each trigger.

## How a task runs

```mermaid
flowchart LR
    You(["You: Hey Alamos,<br/>get me a ride home"]) --> Wake["Wake word<br/>offline, on the phone"]
    Wake --> Speech["Speech to text<br/>on the phone"]
    Speech --> Claude["Claude answers<br/>and writes a plan"]
    Claude --> Check{"PlanCheck"}
    Check -->|"an app function does the task"| Call["Call the function"]
    Check -->|"no function"| Steps["Steps on a hidden screen"]
    Steps --> Goal{"Goal shows?"}
    Goal -->|"no"| Repair["Qwen writes<br/>one repair step"]
    Repair --> Steps
    Repair -->|"cannot repair"| Escalate["Escalate to Claude<br/>with the cause"]
    Goal -->|"yes"| Done(["Result on the card,<br/>or the app on your screen"])
    Call --> Done
```

1. The wake model hears "Hey Alamos" with no network, and a verifier confirms it.
2. The phone turns the command into text.
3. In the Alamos service, Claude reads every message first.
   For a task on the phone, Claude writes a plan in the [command language](docs/command-language.md).
4. `PlanCheck` rejects a plan that breaks the rules, and marks each step that cannot be undone.
5. The executor runs each step and reads the screen again on each screen event.
   When the goal of a step does not show, Qwen writes one repair step, or escalates to Claude with the cause.
6. The task ends with a result on the task card, or with the app on your screen.

## Advances on Android

AlamOS builds on ComputerControl, the Android 17 framework that lets an agent operate apps on a virtual display.
These changes and decisions make it fast and safe enough for a full assistant.

| Advance | What AlamOS does | Source |
| --- | --- | --- |
| **Two hidden screens at once** | Android 17 gives an agent one ComputerControl session. AlamOS allows two, so steps in two apps run at the same time. | [`computercontrol-two-sessions`](tools/alamos/builder/mi9/patches/frameworks__base/computercontrol-two-sessions.patch) |
| **Screen events, no polling** | A ComputerControl session sends each accessibility event to the agent. The executor reads the screen again on the next event, and it does not poll. | [`computercontrol-screen-events`](tools/alamos/builder/mi9/patches/frameworks__base/computercontrol-screen-events.patch) |
| **Only drawn frames** | A screenshot waits until the app has drawn its frame, so the agent never checks a half-drawn screen. | [`zz-screenshot-draw-readiness`](tools/alamos/builder/mi9/patches/frameworks__base/zz-screenshot-draw-readiness.patch) |
| **Rights by role** | The default assistant gets ComputerControl access, and the assistant role holds the App Functions permissions. The user can revoke the grant in Settings. | [`zz-computercontrol-default-assistant-access`](tools/alamos/builder/mi9/patches/frameworks__base/zz-computercontrol-default-assistant-access.patch), [`assistant-app-functions`](tools/alamos/builder/mi9/patches/packages__modules__Permission/assistant-app-functions.patch) |
| **Functions before screens** | The apps of AlamOS publish Android AppFunctions by the AlamOS function standard. The planner writes a `call` step when a function does the task. | [ADR 0006](docs/adr/0006-native-apps-publish-functions-that-alamos-calls-before-screen-steps.md), [function standard](os/vendor/alamos/libs/appfunctions/README.md) |
| **The app comes to you** | The last step of a plan moves the app from the hidden screen to your screen. | [ADR 0008](docs/adr/0008-a-plan-gives-its-app-to-the-user-with-a-last-show-step.md) |
| **One language for each model** | One Kotlin source makes the Claude schema, the Qwen grammar, the checker and the screen format. | [ADR 0001](docs/adr/0001-one-command-language.md) |
| **Gestures with no model check** | A gesture uses the accessibility action of the element first. The executor checks the result with no model. | [ADR 0004](docs/adr/0004-gestures-act-semantic-first-and-check-without-a-model.md) |
| **Repair, then escalate** | A failed step gets one repair step from Qwen. When Qwen cannot repair it, Qwen escalates to Claude with a cause. | [ADR 0005](docs/adr/0005-qwen-repairs-a-failed-step-and-escalates-to-claude.md) |
| **Safety classes** | The checker raises the class of a step whose label orders or pays. Before it acts, the executor finds the class again from the element that the step hits. | [AlamosAgent](os/vendor/alamos/apps/AlamosAgent/README.md#plan-executor) |

## Where each part runs

```mermaid
flowchart TB
    subgraph Phone["Phone: the AlamOS image"]
        Wake["Wake cascade<br/>wake model and verifier"] --> Agent["AlamosAgent<br/>the privileged app"]
        Agent --> Screen["Alamos screen<br/>and system bar"]
        Agent --> Executor["Plan executor"]
        Executor --> Functions["App functions"]
        Executor --> Hidden["ComputerControl sessions<br/>hidden screens"]
    end
    subgraph Service["Alamos service"]
        Claude["Claude<br/>answers and plans"]
        Jev["Jev<br/>routes device work"]
        Qwen["Qwen<br/>repairs a step"]
    end
    Agent <-->|"paired HTTPS or loopback HTTP"| Claude
    Claude --- Jev
    Executor <-->|"repair request"| Qwen
```

The service holds the provider keys.
A user can change a compatible provider for routing, planning or image analysis and keep the same Android commands.

### Bring your own backend

The phone and the service agree on one HTTP contract.
[The service API](docs/service-api.md) gives each endpoint, its request, its answer, its errors and the pairing token.
The [session profile](docs/api/session-v1.md) defines authenticated key exchange, message encryption, and replay handling for independent backends.
An [OpenAPI 3.1 file](docs/api/alamos-service.openapi.yaml) and the [command language schema](docs/api/command-language.json) describe the same contract for tools.

[`service/`](service/README.md) is a minimal backend that follows the contract.
It uses Claude for each request, or a mock provider for tests.
It has no Jev and no Qwen.
`service/scripts/contract-check.mjs` checks any backend against the contract, so you can test your own before you connect the phone.

## Devices

| Device | Code name | Base | Lunch target | State |
| --- | --- | --- | --- | --- |
| Xiaomi Mi 9 | `cepheus` | LineageOS 24.0 | `lineage_cepheus-cp2a-userdebug` | Runs on the phone |

No build is a production security configuration.
[SECURITY.md](SECURITY.md) gives the reasons.

## Get started

```sh
git clone https://github.com/Xget7/alamos-public.git
cd alamos-public
tools/alamos/setup.sh
```

`setup.sh` checks your host and tells you the next command.
[Install AlamOS](docs/install.md) gives the two paths: the Xiaomi Mi 9, and a build from source.
[The minimal service](service/README.md) gives the steps to run a backend on your computer and pair the phone with it.
No prebuilt image is published at this time.

## What the image contains

- **AlamosAgent**: the privileged app that runs Alamos. It listens for the wake phrase, turns speech into a command, runs the plan and checks each step.
- **Alamos screen and system bar**: the one screen of the agent, and the bar at the bottom of each screen with the last used apps and the two ways to speak to Alamos.
- **AlamOS function standard**: the rule by which an app publishes functions that Alamos calls before it uses the screen.
- **AlamosKeyboard**: the soft keyboard.
- **AlamosDevice**, **AlamosReceiptOcr**, **AlamosMail**, **AlamosCalendar**, **AlamosNotes**: the apps of the image.
- **Platform patches**: the changes to the Android framework, the launcher and the system apps that the agent needs.

## Documents

| To do this | Read this |
| --- | --- |
| Install AlamOS | [Install AlamOS](docs/install.md) |
| Build an image or one module | [Build AlamOS](docs/build.md) |
| Find a file | [Source layout](docs/source-layout.md) |
| Learn the terms | [Glossary](GLOSSARY.md) |
| Read why a decision was made | [Architecture decisions](docs/adr/) |
| Learn the agent | [AlamosAgent](os/vendor/alamos/apps/AlamosAgent/README.md) and the [service workflow](docs/orchestrator-services.md) |
| Connect the phone to your own backend | [Service API](docs/service-api.md) and the [minimal service](service/README.md) |
| Publish a function from an app | [Function standard](os/vendor/alamos/libs/appfunctions/README.md) |
| Design a view | [Design system](os/vendor/alamos/libs/ui/README.md) and [keyboard design](docs/keyboard-design.md) |
| Train the wake word | [Wake word](docs/wake-word/) |
| Update the Mi 9 | [Mi 9 phone](docs/environment/mi9-phone.md) |
| Use a builder or an emulator | [Build and emulator infrastructure](docs/environment/build-infrastructure.md) |
| Make a release | [Versioning and releases](docs/versioning.md) |
| Send a change | [CONTRIBUTING.md](CONTRIBUTING.md) |
| Report a vulnerability | [SECURITY.md](SECURITY.md) |

## Credits

AlamOS stands on the work of three open source projects.

- **[Android Open Source Project](https://source.android.com)**: the Android 17 platform and ComputerControl.
- **[LineageOS](https://lineageos.org)**: LineageOS 24.0 and the Xiaomi sm8150 device trees and kernel for the Mi 9 build.
- **[GrapheneOS](https://grapheneos.org)**: the release `2026110700` for the earlier emulator builds.

AlamOS also uses sherpa-onnx, microWakeWord, ONNX Runtime, TensorFlow Lite for Microcontrollers, FlatBuffers, KISS FFT, the Manrope font, Lucide and Fluent Emoji.
[NOTICE](NOTICE) gives each project and its licence.
AlamOS is not a project of AOSP, LineageOS or GrapheneOS, and these projects do not endorse it.

## For agents

[AGENTS.md](AGENTS.md) holds the instructions for coding agents.
The tasks of the project are local files that git ignores; [docs/agents/work-standard.md](docs/agents/work-standard.md) gives the rule, and `BOARD.md` in a development workspace shows the active work.

## Licence

AlamOS is licensed under the [Apache License, Version 2.0](LICENSE).
Third-party code keeps its own licence, and [NOTICE](NOTICE) lists each one.
A patch keeps the licence of the project that it changes; the Linux kernel patch is licensed under the GNU General Public License, version 2.
