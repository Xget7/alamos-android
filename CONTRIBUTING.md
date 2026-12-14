# Contributing to AlamOS

This document gives the rules for a change to this repository.
[AGENTS.md](AGENTS.md) holds more instructions for coding agents.

## Before a change

- Read the entries of [GLOSSARY.md](GLOSSARY.md) for the area, and use each term with its one meaning.
- Read the decisions in [docs/adr/](docs/adr/) that touch the area.
- Find the files in [docs/source-layout.md](docs/source-layout.md).

## Branches and commits

- `main` is the only long-lived branch.
- Give a branch a prefix for its type and a short subject: `feat/`, `fix/`, `refactor/`, `docs/` or `chore/`.
- A commit message is one sentence that starts with a verb and says what the commit does, such as "Add the show step, so a plan gives its app to the user on the main screen".
  It has no trailer lines.
- Copied third-party code goes in its own commit, before the commit with the changes that are written here.
- Change a generated file only through its generator.

## Source rules

- User-facing text and documents are in Simplified Technical English (ASD-STE100 style): short sentences, active verbs and one term for each concept.
- Markdown has one full sentence on each line.
- The source has no comments.
  Put the reason for a change in the commit message, and a rule that stays true in a document.
- A text with a meaning is a named constant, in one place for each concern.
- The product code has no timed waits and no polling.
  Use the readiness signal of the platform, with a deadline for a signal that does not come.
- Keep the layers of AlamosAgent apart: `domain` imports no Android class and no view.
  The [AlamosAgent README](os/vendor/alamos/apps/AlamosAgent/README.md) gives the rule, and `tools/alamos/kotlin-test-mac.sh` enforces it.
- Change platform code only through a patch file in a series; [docs/build.md](docs/build.md) gives the rule.
- The names of the project are AlamOS for the image and Alamos for the agent.

## Tests

- Start a bug fix with a test that fails for the bug in the way a user triggers it.
- Run the Mac tests of the area before a pull request; [docs/build.md](docs/build.md) lists the commands.
- A change to the platform, a product makefile or a patch needs a build on the builder.
- A change to a view needs a host render that passes `tools/alamos/ui-check-mac.sh` and a photo from a device.
- Give each timing with its conditions, and label an emulator result as an emulator result.

## Pull requests

- Use the pull request template.
- A pull request that changes a user, data or service flow has a Mermaid diagram with the paths **Before** and **After**.
  Start the two paths at the same trigger, and write for a reviewer who has never seen the feature.
- Pull requests that depend on each other are a stack, or their titles have the position, such as `1/3`.
- After a merge, delete the branch.

## Documents

- A document says how the system is now.
  It has no run history and no value that changes on its own.
- The tasks of the project are local files that git ignores.
  [docs/agents/work-standard.md](docs/agents/work-standard.md) gives the rule for documents, tasks and epics.

## Security

Do not put a key, a token, a password or a personal record in a commit, a log or a pull request.
[SECURITY.md](SECURITY.md) says how to report a vulnerability.
