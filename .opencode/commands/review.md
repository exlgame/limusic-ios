---
description: Review current changes with the read-only iOS port reviewer
agent: reviewer
---

Review the current changes ($ARGUMENTS if given; otherwise the working diff against `HEAD` and
untracked files). Run `git diff`, `git diff --cached`, `git status` and read the affected files as
needed. Report findings in severity order with file and line references, focusing on correctness,
crashes, cancellation/fallback handling, iOS-only gating, resource strings, Kotlin/Native
pitfalls, and version/docs consistency from `AGENTS.md`. Do not edit files. If there are no
issues, say so explicitly and list what you checked.
