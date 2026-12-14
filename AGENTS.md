## Writing

Always use Simplified Technical English (ASD-STE100 style) in user-facing text.
Use short sentences, active verbs, and one technical term per concept.

## Pull requests that change a flow

In every PR that changes a user, data, or service flow, include a Mermaid diagram in the PR description. Label the two paths **Before** and **After**. Start both at the same trigger and show who does each step, what passes between components, and where the flow ends. Show a failure or parallel path when the change affects it.

Write for a reviewer who has never seen the feature. Before the diagram, explain who starts the flow, what they want to achieve, and why the change matters. Define unfamiliar component names on first use.

## Agent skills

### Learning and explanations

When the user wants to learn a topic, or a handoff needs to teach how a system works,
use [explain-a-topic](.agents/skills/explain-a-topic/SKILL.md).

### Issue tracker

Issues live in local Markdown under `.scratch/<feature>/`.
Read `docs/agents/issue-tracker.md` before creating or updating tickets.
Start planning/execution from `BOARD.md`. At task, blocker, scope, review, PR,
completion or cancellation handoffs, update the ticket and board; run
`python3 tools/board.py check` before handing back.
Use `ROADMAP.md` for milestones, the effort spec for requirements, and its
`plan.md` for immediate steps. Keep future work in the backlog until ready.

### Docs, tasks and epics

Read `docs/agents/work-standard.md` before creating a doc, a plan or a design.
Docs describe the system and are pushed; tasks (`.scratch/`, `BOARD.md`,
`ROADMAP.md`) describe the work and stay local. An epic gets a code, an
impact grade and a `human-readable-explanation.md`; ticket numbers follow
the implementation order.

### Triage labels

Use the five default triage roles.
Read `docs/agents/triage-labels.md` before triaging issues.

### Domain docs

Single-context layout: root `GLOSSARY.md`.
Read the ADRs in `docs/adr/` that touch the area of the change.
Read `docs/agents/domain.md` before exploring the codebase.

## Build infrastructure

Read `docs/environment/build-infrastructure.md` before builder access, builds,
emulator setup or storage/network diagnosis.
Read `~/.config/alamos/builder.md` too when it exists: it names the confirmed
builder, its protected disks and its access. Treat that identity as established;
when access fails, investigate reachability and service state.

- AlamOS builds on LineageOS only; the Mi 9 build in `tools/alamos/builder/mi9/`
  is the only platform build. Keep its output, source view and `TMPDIR` on `/build`.
- Keep every partition, partition table, boot entry and boot file on the builder
  as it is; only the `/build` partition may change.
- Run one build at a time.
- Before any AOSP build, verify every flag the change depends on by the four steps
  in that document's "Before any AOSP build" section; a flag value file is not evidence.
- Before a sync, port the script changes in `/data/blue-build/CAMBIOS-UBUNTU-*.md`
  into `tools/alamos/builder/`.
- Leave adb connections on the builder alone; never run `adb reconnect` there.
- Get passwords and tokens through the secure secret tool; pass sudo passwords on stdin.

The Mac runs the ARM64 emulator. Use the current board for implementation priority.

## Performance engineering

Performance is a core product requirement: fast local actions and inference,
smooth UI, bounded memory, and minimal idle work. Define measurable budgets for
each working slice and retain baseline and final evidence.

- Use local provider mocks and recorded plans for routine tests and benchmarks. Use a live provider only to test behavior that the mock cannot measure. Label live and mock timings separately.
- For each agent step, use the OS readiness signal for the target display, window or frame when available. Correlate the signal, capture, model decision, action and observed effect. Keep a deadline for missing events. Compare correctness, latency and failure counts under the same workload.
- Profile the complete user journey before choosing optimizations. Attribute
  latency to capture, endpointing, inference, native calls, action execution,
  rendering and model loading. Include cold, warm and sustained conditions.
- Choose tools from measured results. Changes to Compose/Kotlin rendering,
  Android framework/native interactions, JNI boundaries, C/C++, Rust, compiler
  options and model/runtime internals are in scope when they improve the target
  workload. Fork or rewrite sherpa-onnx components if evidence warrants it;
  existing abstractions and language choices are not fixed constraints.
- Evaluate changes end to end, including boundary/copy overhead, memory, model
  accuracy, task correctness and maintenance cost. Preserve reproducible traces
  and matched comparisons; do not equate lower-level code with faster code.
- Use small specialist models and demand-driven larger models. Measure model
  load time, residency, quantization/backend tradeoffs and idle activity. Keep
  continuous full ASR/LLM work out of the idle wake-word path.
- Use debug/root-capable emulator builds and narrowly scoped system integration
  when a demonstration requires privileged capabilities. Record exact grants,
  image changes and privilege dependencies; privilege alone does not establish
  performance or production security.
- Keep a broader OS/kernel fork separately scoped. The immediate foundation is
  LineageOS on the Mi 9; later assistant/UI/native runtime optimization does not
  automatically require rewriting the Android platform.
- Label emulator measurements as emulator results. Phone battery, thermal,
  DSP and real NPU claims require corresponding hardware evidence.
