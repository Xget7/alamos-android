# Work standard: docs, tasks and epics

Set by the owner on 2026-11-21.
It decides where a file lives, whether it is pushed, and what an epic must carry.
The [tracker contract](issue-tracker.md) owns ticket fields and board commands.

## 1. Docs and tasks

Ask one question of any file: does it describe the system, or the work?

| | Docs | Tasks |
| --- | --- | --- |
| Describes | How the system is, and why | What we do, in what order, and how far it got |
| Still true after the work ends | Yes | No, it becomes history |
| Examples | Research reports, environment, glossary, ADRs, READMEs, agent instructions | Board, roadmap, tickets, specs, plans, designs awaiting approval, explanations, run evidence |
| Lives in | `docs/`, root `GLOSSARY.md`, `README.md`, `AGENTS.md` | `.scratch/<effort>/`, root `BOARD.md`, root `ROADMAP.md` |
| Git | Committed and pushed | Local only, ignored by git |

Tasks replace Linear or Jira, so they stay off the remote.
The board tool `tools/board.py` is code and is pushed.

Rules that follow:

- A design or plan for work not yet built is a task file.
  When the work is done, what stays true moves into a doc (an ADR, a README, a research report); the task file is not promoted as it is.
- A doc names an epic by its code, such as "epic ORCH", and other work by its subject.
  A doc never cites a ticket number, because ticket numbers change when the implementation order changes.
  A doc never links into `.scratch/`, because that link is dead on the remote.
- A task file may link to any doc.
- Evidence a doc depends on (a measurement, a log excerpt) is quoted in the doc, with its date and the epic code as its source.
- Tasks have no remote copy.
  Back up `.scratch/`, `BOARD.md` and `ROADMAP.md` by other means.

## 2. What a doc keeps

A doc states what is true now and how to use it.
It is rewritten when the system changes, not appended to.

- No run history.
  Attempts, failures, recoveries and "previous run" sections stay in the ticket.
  If the path matters, the doc carries one dated line, such as "first build OOM-killed 2026-11-16, memory-bounded rebuild completed 2026-11-17".
- No future or pending narration beyond a short "not established" list of what is still unproven.
- No values that change on their own: IP addresses, process IDs, unit or session names with timestamps, environment or project IDs, free disk space, current serials of running devices.
  Name where to read the current value instead: an ignored config file, a state file such as `/data/blue-build/mi9-preview/build.unit`, or a command.
- Stable identifiers stay: hostnames, paths, pinned versions, commits, hashes, and configured ports and serials.
- A lesson that still constrains the system is kept as a rule with its reason, not as the story that taught it.

## 3. Epics

An epic is work that needs a design before it can be cut into tickets: several tickets, more than one subsystem, or an outcome the product depends on.
Anything smaller is an ordinary ticket.

An epic has three things.

1. **An epic ticket** of `Type: epic`, so it has a section on the board.
   It has no number; its code is its name.
2. **A code.**
   Two to five capital letters, unique in the effort, such as `ORCH`.
   Its tickets carry `Task: <CODE>` in their header; list them with `python3 tools/board.py list --task ORCH`.
3. **An impact grade**, estimated before work starts.

The name is `<CODE>-<IMPACT>-<slug>`, for example `ORCH-H-agent-orchestrator`.
It names both the epic ticket and the folder:

```
.scratch/<effort>/issues/ORCH-H-agent-orchestrator.md    epic ticket: state, tickets, next action
.scratch/<effort>/tasks/ORCH-H-agent-orchestrator/
    human-readable-explanation.md    for a person: problem, approach, output; read this first (section 5)
    full-design.md    for building: every requirement, edge case and build step
```

The code never changes.
If the impact is re-estimated, rename the ticket and the folder together and record the old grade and the reason in the explanation.

## 4. Impact

Impact is the difference in the product outcome between doing the task and not doing it.
It is not effort and not difficulty.

| Grade | Meaning |
| --- | --- |
| `H` | A headline claim of the product does not exist without it, or a headline budget changes by a multiple. |
| `M` | A headline journey gets measurably better, but works without it. |
| `L` | No change a user can see: internal quality, tooling, cleanup. |

The estimate states four things: the metric, its baseline, its target, and the confidence.
Each number is labelled measured, estimated or target.
It also states what evidence would change the grade.

## 5. The explanation

Every epic has one `human-readable-explanation.md` that a person reads in about three minutes.
It is written like any engineering problem statement, and it is not the design.

````
# <CODE>: <title>

```mermaid
flowchart TD
    ...one diagram of how the solution works, before any text
```

Impact: <grade>. <one sentence saying why>
Detail: [design](full-design.md). Tickets: <numbers>.
State on <date>: <one sentence>

## Problem       What is slow, wrong or impossible today, for whom, with numbers, and what makes it hard.
## Approach      The idea, why the mechanism should work, the main parts and their order.
## Output        What exists when it is done, as things one can observe or measure.
## Impact        Metric, baseline, target, confidence, and what would change the grade.
## Open risks    At most five, most serious first, each with what resolves it.
````

Rules:

- The file opens with one Mermaid diagram, directly under the title and before any text.
  It shows how the solution works from request to result: at most twelve boxes, labels in plain words, solid arrows for the normal path and dotted arrows for failure or side paths.
- 450 to 600 words outside the diagram, one small table at most.
- Written for a reader outside the specialty: a term is explained on first use or left out.
- Every number comes from a source and is labelled measured, estimated or target.
  Nothing reads as achieved unless a ticket records it as observed.
- The explanation does not repeat the design; where they disagree, the design wins and the explanation is fixed.
- Update the state line and the open risks when a ticket of the epic closes.

## 6. Sets of files

When several files serve one task, each one says so in its first lines: what it is, which epic it serves, and which file wins a disagreement.
A research report is evidence from its date: its findings stay, but stale status lines become one dated outcome line under section 2.
The design holds the decisions.
Build from the design only.
