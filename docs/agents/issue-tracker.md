# Issue tracker: Local Markdown

The local tracker is authoritative and replaces Linear or Jira.
GitHub hosts code, docs and PRs; task files are ignored by git and never pushed.
The [work standard](work-standard.md) defines what counts as a doc or a task, and what an epic carries.
No Git hooks or hosted automation are claimed.

## Entry points and sources of truth

- Root `BOARD.md`: generated view of the open tickets. It has one table per epic, in number order, and a `Now` table with the first open ticket of each epic.
- Root `ROADMAP.md`: overall objective and milestone outcomes.
- `.scratch/<feature>/plan.md`: short-range execution sequence.
- `.scratch/<feature>/spec.md`: requirements and acceptance boundaries.
- `.scratch/<feature>/issues/<NN>-<slug>.md`: open tickets; `.scratch/<feature>/issues/<CODE>-<IMPACT>-<slug>.md`: epic tickets.
- `.scratch/<feature>/history.md`: one line per closed ticket: ID, final state, date and title. When a ticket becomes done or cancelled, the tool deletes its file and writes that line. Nothing else of a closed ticket stays.
- `.scratch/<feature>/map.md`: decisions and unresolved questions, not a duplicate status list.
- `.scratch/<feature>/tasks/<CODE>-<IMPACT>-<slug>/`: an epic's `human-readable-explanation.md` and `full-design.md`; its epic ticket has the same name under `issues/`.

The tool reads and writes the tracker of the main checkout, also when it runs from a worktree.
Current effort: `alamos`. `tools/board.py` currently manages this effort only. Extend it explicitly before adding another project's board.

## Ticket metadata

A ticket of an epic records `Task: <CODE>`; filter with `python3 tools/board.py list --task ORCH`.
An epic ticket has `Type: epic`, its code as its title prefix (`# ORCH: Agent orchestrator`), no number and no blockers.
It may be in progress beside its tickets.

Ticket numbers follow the implementation order across all epics: 01 is built first.
A ticket can be blocked only by a lower number; the tool refuses a higher one.
When the order changes, renumber the open tickets and every reference to them in the tracker, so the numbers stay in order.
A new ticket takes a number above the highest number in use, open or in `history.md`. Parallel tracks close tickets out of order, so an open ticket may have a lower number than a closed one; the tool refuses only an open ticket whose number is in `history.md`.

Each issue records `Status` (triage role from triage-labels.md), `State` (execution lifecycle), `Queue` (scheduling), `Milestone`, `Blocked by` (stable IDs), `Owner`, `Updated`, `Branch`, `PR`, `Evidence`, `Resolution` and `Next action`.

`Tags` contains comma-separated, unique lowercase slugs for filtering, independently of triage `Status`. Tags describe areas such as `activation`, `performance`, `ui`, `commands`, `messaging`, `whatsapp`, and `experimental`. Combine tags with state, queue, milestone or type filters. `Queue: later` is the future-work filter.

A closed ticket's number stays in `history.md`, so a new ticket never takes it.

`State`: backlog → ready → in-progress → review → done. A ticket may enter blocked or cancelled. Backlog items can have unresolved blockers; ready/in-progress/review/done require all dependency tickets done. Cancelled dependencies are not satisfied automatically. Use a reviewed scope/dependency change if an alternative replaces them.

`Queue`: current, next, later. Current is the agreed focus, not necessarily running work; next is a forecast, not readiness. The board does not show `Queue`; the ticket number sets the sequence there. There is no automatic date rollover: revise current/next when priorities change.

Only sufficiently specified, approved work becomes ready. Pending future scopes remain backlog/needs-triage. Several tickets may be in progress at once, each with an assigned owner. Research runs asynchronously when authorized, with a recorded result link; its completion is reconciled by the responsible parent before promoting dependencies. Dependency and completion checks apply to every ticket.

## Commands

Run from the repository root:

- Inspect open tickets: `python3 tools/board.py list`. For closed tickets, specify `--state done` or `--state cancelled`; the tool reads them from `history.md`. A closed ticket cannot be reopened; open a new ticket. After a manual state edit to done or cancelled, render to move the ticket into `history.md`.
- Filter activation: `python3 tools/board.py list --tag activation`.
- Filter future performance work: `python3 tools/board.py list --tag performance --queue later`.
- Combine tags (all must match): `python3 tools/board.py list --tag activation --tag ui`.
- Filter lifecycle/type/milestone: `python3 tools/board.py list --state in-progress --type research --milestone M2`.
- Set tags: `python3 tools/board.py update 03 --tags "activation, audio, models"`.
- Refresh after ticket edits: `python3 tools/board.py render`.
- Verify before handoff: `python3 tools/board.py check`.
- Start: `python3 tools/board.py update 01 --state in-progress --owner claude --queue current --next-action "Run the next scoped experiment"`.
- Block: `python3 tools/board.py update 01 --state blocked --owner claude --next-action "Resolve the documented blocker"`.
- Record a branch/PR: use `update NN --branch <name> --pr <url>`; this records local metadata only and does not create or publish anything.
- Finish: check acceptance boxes and write actual results first, then `update NN --state done --evidence <reference> --resolution <outcome> --next-action "None; complete"`.

The update command validates before writing and regenerates the board. Cooperating commands use a file lock to serialize updates; writes replace files atomically. Manual edits also need render/check. This is an explicit maintenance workflow, not a daemon watching the filesystem.

## Transition and completion rules

At task start, blocker discovery, scope change, review/PR creation, completion, cancellation and every handoff: update the ticket, render the board and run check. Update roadmap/spec/plan only when their respective content changed.

Done requires checked acceptance criteria, observed evidence and a resolution. Opening a PR means review, not done; when a PR is used, completion also records its actual merged/closed outcome and checks. If the user explicitly ends incomplete work, record cancellation and the reason rather than fabricated success. If a closed prerequisite proves wrong, open a new ticket for the fix and block the dependent tickets on it; validation must pass for the whole graph.

After completing current work, identify eligible next work and promote it only when its scope/authorization is ready. Do not automatically begin the entire backlog. No automatic hooks run yet; include this maintenance in each agent handoff. Future Git/CI integration can call `check` once the repository is configured.

## Tracker operations and wayfinding

When a skill says publish/fetch, create/read a canonical issue file above. Newly proposed work enters backlog/needs-triage unless readiness is already established. Append discussion under Comments and results under Outcome or Answer.

For wayfinder, keep Notes, Decisions-so-far and Fog in the effort map. Ticket Type is research/prototype/grilling/task; claim with State in-progress and an owner, resolve with State done plus an Answer and evidence. Use these shared lifecycle fields instead of introducing a conflicting claimed/resolved Status vocabulary. The frontier contains approved ready tickets with completed blockers.
