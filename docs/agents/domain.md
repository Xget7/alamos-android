# Domain docs

## Layout and reading rules

This repo uses a single-context layout:

- `GLOSSARY.md` at the repo root defines domain vocabulary.
- `docs/adr/` holds architecture decision records, numbered `NNNN-slug.md`.

Before exploring the codebase, read the glossary and any
ADRs relevant to the area being explored.

If these documents do not exist, proceed silently.
The domain-modeling skill creates them as terms and
decisions are resolved.

## Vocabulary

Use glossary terms in issue titles, proposals, hypotheses,
and tests. Follow any explicit guidance about synonyms.

If a needed concept is missing, reconsider whether the term
fits the project or note the gap for domain-modeling.

## Decision conflicts

Explicitly flag proposals that contradict an existing ADR,
identify the ADR, and explain why reopening it is warranted.
