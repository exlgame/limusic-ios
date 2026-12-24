---
description: Pick and implement the next roadmap item by priority
---

Work on $ARGUMENTS if provided; otherwise pick the highest-priority unfinished item from the
priority roadmap in `README.md` (P0 → P4, first unchecked box) that also has an open GitHub issue
or clear acceptance criteria. Prefer an item with an open issue; skip items explicitly blocked by
missing credentials (for example Last.fm keys) or hardware.

Steps:
1. Check `git status` and the last commits; do not overwrite unrelated local changes. Create or
   switch to a focused branch from an up-to-date `main` when appropriate.
2. Read the relevant files and docs first (`README.md`, `IOS-PORT.md`, `docs/ARCHITECTURE.md`,
   `.github/workflows/`), and check the linked issue/PR with `gh` if one exists.
3. Implement the smallest complete change that respects `AGENTS.md` and `CONTRIBUTING.md`. Keep
   existing iOS fallbacks and guards intact; add strings to resources.
4. Run `python3 scripts/ios_preflight.py` and fix all errors. Dispatch the cheapest relevant CI
   gate with `gh` only when local checks are not enough; wait in the background when a build is
   long.
5. Update `README.md` roadmap checkboxes and `IOS-PORT.md` when the item ships or changes status.
6. Commit with an imperative area-prefixed message, then report what changed, what was verified,
   and the CI run/PR link. Do not tag or publish a release unless asked.
