---
description: Run fast local checks before expensive iOS CI
---

Run the local preflight for the current working tree and review $ARGUMENTS if given.

1. Execute `python3 scripts/ios_preflight.py` (add `--require-complete <locales>` if you just
   completed one or more locales).
2. Inspect the diff (`git diff HEAD --stat` and relevant files) for issues the script cannot see:
   hard-coded user-facing strings, missing `PlatformCapabilities` gates, missing stream/network
   fallbacks, broken cancellation handling, or stale version/docs/roadmap entries.
3. Fix real errors in the working tree. Do not launch an IPA build just to satisfy preflight.
4. Re-run the script and report pass/fail concisely, including anything still unchecked.
