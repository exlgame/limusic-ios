---
description: Triage iOS app/boot/error logs and fix only actionable errors
---

Triage the log file(s) given in $ARGUMENTS. If no path is given, ask the user for the log paths
(iOS logs are `app.log`, `boot.log`, `error.log` under the app's `Documents/Limusic/logs/`).
Logs may contain cookies and signed URLs: never copy secrets or full raw logs into commits,
issues, public messages or the final answer.

1. Check `boot.log` reaches `startup done`; identify the last checkpoint if it does not.
2. Scan `error.log` and `app.log` for fatal exceptions/crashes, stack traces, `JobCancellationException`
   logged as errors, stalled playback, or missing stream fallbacks.
3. Treat these as expected noise unless behaviour actually regressed:
   - `NSURLErrorDomain` offline/`-1009` and transient network failures;
   - YouTube `WEB_REMIX` `403` / `VISIONOS` `400` when a later client succeeds and playback works;
   - `AvPlayer: item says X but the catalog says X/2` duration warnings (catalog value is used);
   - Listen Together / Discord reconnect-abort errors.
4. For each actionable error, find the root cause in code, make a small guarded fix consistent
   with `AGENTS.md`, and add a regression note/test if practical. Do not patch expected network
   noise or retry logs.
5. Run `python3 scripts/ios_preflight.py`, commit the fix if the user asked to apply it, and
   report in the user's language: root cause, fix, expected noise left untouched, and what still
   needs device/CI verification.
