# Source layout

This repository holds the AlamOS product layer, the patches to the platform and the tools that build and test them.
It does not hold the Android source; [Build AlamOS](build.md) names the two source trees.

```text
.
├── os/
│   ├── manifests/            source manifests of the LineageOS tree: local and pinned
│   └── vendor/alamos/        the product layer; the build sees it as vendor/alamos
│       ├── AndroidProducts.mk   emulator and GSI products that no build job builds
│       ├── products/         alamos.mk and one makefile for each product
│       ├── config/           version.mk
│       ├── apps/             the apps of the image
│       ├── libs/             the Android libraries that the apps and the patches use
│       ├── native/           alamos_wake, the native wake library
│       ├── overlay/          resource overlays on platform packages
│       ├── release/          release configuration and flag values
│       ├── sepolicy/         the SELinux policy of the AlamOS apps
│       ├── tests/            instrumented tests
│       └── third_party/      third-party sources, each with its licence
├── tools/
│   ├── alamos/               build, test and device scripts that run on the Mac
│   │   ├── builder/          scripts and patch series that run on the builder
│   │   │   └── mi9/          the Mi 9 build, its patch series and the update tool
│   │   ├── tests/            tests of the tools
│   │   └── functions/        the tool that checks and generates function definition files
│   ├── graphene/             Mac emulator launcher for the GrapheneOS image sets
│   └── board.py              the local task board tool
├── docs/
│   ├── adr/                  architecture decisions
│   ├── environment/          the builder, the Mac emulator and the Mi 9
│   ├── agents/               rules for coding agents: tracker, work standard, domain docs
│   └── wake-word/            wake model training data and pipeline
├── GLOSSARY.md               the one meaning of each term
├── AGENTS.md                 instructions for coding agents
├── CONTRIBUTING.md           how to send a change
└── SECURITY.md               security state and how to report a vulnerability
```

## Product layer

| Path in `os/vendor/alamos` | Contents |
| --- | --- |
| `apps/AlamosAgent` | The privileged app that runs Alamos: wake path, speech, plan executor, link to the Alamos service. |
| `apps/AlamosDevice` | The app that publishes the device functions. |
| `apps/AlamosKeyboard` | The soft keyboard app. |
| `apps/AlamosPlaceholder` | The source of `AlamosMail`, `AlamosCalendar` and `AlamosNotes`. |
| `apps/ReceiptOcr` | The receipt reader `AlamosReceiptOcr`, built with Gradle and added to the image as a prebuilt. |
| `apps/AlamosUiCatalog` | A catalog of the design system views; it is not in the image. |
| `libs/ui` | The design system: colours, type and views. |
| `libs/alamosscreen` | The Alamos screen. |
| `libs/systembar`, `libs/barhost`, `libs/barlink` | The system bar, its host in the launcher, and the link from AlamosAgent to the bar. |
| `libs/home` | The AlamOS look of the Launcher3 home screen. |
| `libs/keyboard` | The keyboard views and rules. |
| `libs/appfunctions` | The AlamOS function standard and the library that each app uses. |
| `native/alamos_wake` | The wake model and the wake verifier, with the JNI entry points. |
| `sepolicy/private` | The SELinux domain `alamos_agent` of AlamosAgent, as private policy of `system_ext`; see [agent-selinux-domain.md](agent-selinux-domain.md). |

The model files of the wake phrase "Hey Alamos" have its identifier `hey_alamos` as their name.

## Files that git ignores

| Path | Contents |
| --- | --- |
| `.build/` | Local build output, the SSH config of the builder, emulator image sets and keys files. |
| `os/vendor/alamos/apps/AlamosAgent/prebuilts/` | Model and runtime files that the prepare scripts download and check. |
| `os/vendor/alamos/native/alamos_wake/tests/runtime/` | The host runtime library for the native tests. |
| `os/vendor/alamos/native/alamos_wake/tests/data/` | The spoken wake phrase recordings that `tools/alamos/wake-test-audio.sh` makes with macOS voices. |
| `.scratch/`, `BOARD.md`, `ROADMAP.md` | The local tasks; see [work-standard.md](agents/work-standard.md). |
