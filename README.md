<div align="center">

# AlamOS

**Say what you want.**
**The phone does the task.**

AlamOS is an Android 17 image with an agent inside the operating system.
Say "Hey Alamos" and give a task.
Alamos, the agent, does the task in your apps and checks each step.

Version 0.1 is a research build.
It runs on a Xiaomi Mi 9 as a `userdebug` build, and no prebuilt image is published.
No build is a production security configuration; [SECURITY.md](SECURITY.md) gives the reasons.

[![Licence: Apache 2.0](https://img.shields.io/badge/licence-Apache_2.0-black)](LICENSE)
[![Android 17](https://img.shields.io/badge/Android-17-black)](#device)
[![Version 0.1](https://img.shields.io/badge/version-0.1-black)](docs/versioning.md)
[![Xiaomi Mi 9: LineageOS 24.0](https://img.shields.io/badge/Xiaomi_Mi_9-LineageOS_24.0-555)](#device)
[![Build: userdebug](https://img.shields.io/badge/build-userdebug-lightgrey)](SECURITY.md)

<img src="docs/images/turn-apps.png" width="400" alt="The request 'Find a flight to Lima and open the browser.' with the turn row 'Looking up apps'">
<img src="docs/images/turn-steps.png" width="400" alt="The turn row opened into its steps, with the answer 'The browser is open with three flights to Lima.'">

</div>

## What it does

- **Speak, and the task is done.**
  One sentence starts a task.
  Alamos plans the steps, does them and checks each one.
- **Your screen stays yours.** Alamos works on hidden screens, so you can use the phone while it works.
- **Functions first, screens second.**
  An app can publish functions.
  Alamos calls a function before it uses a screen.
- **It asks before a step it cannot undo.** A step that orders, pays or cannot be undone waits for your Accept, unless you set Allow All.
- **The wake phrase stays on the phone.** A small native model listens for "Hey Alamos" offline, and a second model confirms each trigger.

## How a task runs

```mermaid
flowchart TB
    You(["You: Hey Alamos,<br/>get me a ride home"]) --> Wake["Wake phrase and<br/>speech to text"]
    Wake --> Claude["Claude answers<br/>and writes a plan"]
    Claude --> Check{"PlanCheck"}
    Check -->|"a function does the task"| Call["Call the app function"]
    Check -->|"no function"| Steps["Run steps on<br/>a hidden screen"]
    Steps --> Goal{"Goal shows?"}
    Goal -->|"no"| Repair["Claude Haiku writes<br/>one repair step"]
    Repair -->|"repair step"| Steps
    Repair -->|"cannot repair,<br/>escalate with the cause"| Claude
    Goal -->|"yes"| Done(["Result on the card,<br/>or the app on your screen"])
    Call --> Done
    classDef service fill:#eee,stroke:#666,color:#000
    class Claude,Repair service
```

Grey boxes run in the Alamos service.
The other steps run on the phone.

Claude reads every message first.
For a task on the phone, Claude writes a plan in the [command language](docs/command-language.md).
`PlanCheck` rejects a plan that breaks the rules, and it marks each step that cannot be undone.
The executor reads the screen again on each screen event, and it does not poll.

The full Alamos service also runs Jev, a router that chooses Claude Sonnet or Claude Opus for the rounds after a tool call.
That service is not in this repository.
The [minimal service](service/README.md) here has no Jev and no separate executor model, and Claude writes the repair steps.
[The service workflow](docs/orchestrator-services.md) gives the full path of a turn.

## What AlamOS adds to Android

AlamOS builds on ComputerControl, the Android 17 framework that lets an agent operate apps on a virtual display.
AlamOS changes it in four ways:

- **Two hidden screens at once.** Steps in two apps run at the same time.
- **Screen events, no polling.** The executor reads the screen again on the next accessibility event.
- **Only drawn frames.** A screenshot waits until the app has drawn its frame.
- **Rights by role.** The default assistant gets ComputerControl access, and the user can revoke it in Settings.

Six decisions shape the agent: functions before screens, the last `show` step, one command language, gestures with no model check, repair then escalation, and safety classes.
[Advances](docs/advances.md) gives each change with its patch or its decision record.

## Get started

```sh
git clone https://github.com/Xget7/alamos-android.git
cd alamos-android
```

**Test the backend, with no phone.**
The tests use a mock provider and make no model call.
[The minimal service](service/README.md) gives the steps to run a backend on your computer and pair the phone with it.

```sh
(cd service && npm install && npm test)
```

**Build for the Xiaomi Mi 9.**
A full build needs a Linux builder and a Mi 9 with an unlocked bootloader.
`setup.sh` checks your host and tells you the next command.
[Install AlamOS](docs/install.md) gives the two paths: the Xiaomi Mi 9, and a build from source.

```sh
tools/alamos/setup.sh
```

### Bring your own backend

The phone and the service agree on one HTTP contract.
[The service API](docs/service-api.md) gives each endpoint, its request, its answer, its errors and the pairing token.
The [session profile](docs/api/session-v1.md) defines authenticated key exchange, message encryption and replay handling for independent backends.
An [OpenAPI 3.1 file](docs/api/alamos-service.openapi.yaml) and the [command language schema](docs/api/command-language.json) describe the same contract for tools.
`service/scripts/contract-check.mjs` checks any backend against the contract, so you can test your own before you connect the phone.

## Device

**Xiaomi Mi 9** (`cepheus`) is the tested device.
It runs LineageOS 24.0, and its build target is `lineage_cepheus-cp2a-userdebug`.

## What is in this repository

- [`os/vendor/alamos`](os/vendor/alamos): the product layer, with the apps of the image, the libraries and the native wake library.
- [`tools/alamos/builder/mi9/patches`](tools/alamos/builder/mi9/patches): the patches to Android, LineageOS and the kernel of the Mi 9.
- [`service`](service): the minimal backend.
- [`tools/alamos`](tools/alamos): the scripts that build, test and update the image.
- [`docs`](docs): the guides, the architecture decisions and the service contract.

[Source layout](docs/source-layout.md) names each part.

## Documents

| To do this | Read this |
| --- | --- |
| Install AlamOS | [Install AlamOS](docs/install.md) |
| Build an image or one module | [Build AlamOS](docs/build.md) |
| Find a file | [Source layout](docs/source-layout.md) |
| Learn the terms | [Glossary](GLOSSARY.md) |
| See what AlamOS adds to Android | [Advances](docs/advances.md) |
| Read why a decision was made | [Architecture decisions](docs/adr/) |
| Learn the agent | [AlamosAgent](os/vendor/alamos/apps/AlamosAgent/README.md) and the [service workflow](docs/orchestrator-services.md) |
| Connect the phone to your own backend | [Service API](docs/service-api.md) and the [minimal service](service/README.md) |
| Publish a function from an app | [Function standard](os/vendor/alamos/libs/appfunctions/README.md) |
| Design a view | [Design system](os/vendor/alamos/libs/ui/README.md) and [keyboard design](docs/keyboard-design.md) |
| Train the wake phrase | [Wake phrase](docs/wake-word/) |
| Update the Mi 9 | [Mi 9 phone](docs/environment/mi9-phone.md) |
| Use a builder or an emulator | [Build and emulator infrastructure](docs/environment/build-infrastructure.md) |
| Make a release | [Versioning and releases](docs/versioning.md) |
| Send a change | [CONTRIBUTING.md](CONTRIBUTING.md) |
| Work as a coding agent | [AGENTS.md](AGENTS.md) |
| Report a vulnerability | [SECURITY.md](SECURITY.md) |

## Credits

AlamOS stands on the work of three open source projects.

- **[Android Open Source Project](https://source.android.com)**: the Android 17 platform and ComputerControl.
- **[LineageOS](https://lineageos.org)**: LineageOS 24.0 and the Xiaomi sm8150 device trees and kernel for the Mi 9 build.
- **[GrapheneOS](https://grapheneos.org)**: the release `2026110700` for the earlier emulator builds.

AlamOS also uses sherpa-onnx, microWakeWord, ONNX Runtime, TensorFlow Lite for Microcontrollers, FlatBuffers, KISS FFT, the Manrope font, Lucide and Fluent Emoji.
[NOTICE](NOTICE) gives each project and its licence.
AlamOS is not a project of AOSP, LineageOS or GrapheneOS, and these projects do not endorse it.

## Licence

AlamOS is licensed under the [Apache License, Version 2.0](LICENSE).
Third-party code keeps its own licence, and [NOTICE](NOTICE) lists each one.
A patch keeps the licence of the project that it changes.
The Linux kernel patch is licensed under the GNU General Public License, version 2.
