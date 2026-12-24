# AGENTS.md — Limusic for iOS

This repository is the iOS port of [Limusic for Android](https://github.com/SimoHypers/limusic-android):
shared Kotlin/Compose Multiplatform code in `commonMain`, platform code behind `expect`/`actual`,
an Xcode shell in `iosApp/`, and unsigned IPA builds on GitHub Actions.

Read `CONTRIBUTING.md`, `README.md` and `docs/ARCHITECTURE.md` when you need details; `IOS-PORT.md`
records porting decisions and phase checklists.

## Guardrails

- **Text comes from resources.** User-facing strings belong in
  `composeApp/src/commonMain/composeResources/values/strings.xml` and are read with
  `stringResource`. Never add user-facing literals in Kotlin.
- **Gate Android-only features.** Hide settings rows, buttons and section summaries on iOS with
  `PlatformCapabilities` when the feature is not implemented; never let a missing binding crash.
- **No JVM/Android APIs in `commonMain`.** Use `expect`/`actual` or a Ktor engine. The
  `ios-foundation` workflow is the compile gate for Apple targets.
- **Playback stays behind the shared contract.** The UI talks to `MediaServiceHandler` /
  `MediaPlayer`; `AvPlayerMediaPlayer` is the only place touching `AVPlayer`. Keep the queue
  platform-neutral.
- **Streams always have a fallback.** Keep the `WEB_REMIX` → `VISIONOS 1.02` fallback and the
  bounded range loader for long mixes. Extraction failures must return recoverable errors, not
  crashes.
- **Preserve iOS fixes.** Keep the unbounded-constraint guard in `LowResBlur`/`PreBlurredCover`,
  proper cancellation handling in repositories, the locale/language startup, blocked-artist
  playlist filtering, and frame-clock lyrics cues unless the change explicitly replaces them.
- **Never commit secrets or generated artifacts.** `local.properties` and `dist/` are ignored and
  must stay out of commits. Last.fm stays hidden when `LASTFM_API_KEY`/`LASTFM_SECRET` are absent.
- **Kotlin/Native pitfalls:** no `String.format`; `NS_ENUM` constants via `Enum.Entry`; shared
  mutable state needs `kotlin.concurrent.Volatile`; `Flow.lastOrNull(predicate)` is absent; use
  `${this.hashCode()}` instead of `$hashCode` in strings; import Foundation extension properties
  explicitly.

## Environment and validation

- This Linux workspace has **no local Xcode toolchain or JVM build path**; do not claim an iOS
  app was compiled locally. Validate Kotlin/Native and IPA builds through GitHub Actions with `gh`:
  - `ios-foundation.yml` — Apple klib compilation gate.
  - `ios-smoke.yml` — Simulator launch/log gate (dispatched or `ci:smoke` label).
  - `ios-ipa.yml` — Debug or Release unsigned IPA (Release link takes ~35–80 minutes).
- Use `python3 scripts/ios_preflight.py` before dispatching CI. It checks XML/translation
  placeholders, JVM imports in changed `commonMain` files, staged forbidden files and version/docs
  consistency. `--require-complete fr,de` fails on missing keys for the listed locales.
- Use `gh run watch <id>` in the background instead of polling. Do not dispatch a new build for a
  docs-only commit, and remember `ios-ipa` cancels an in-progress run on the same ref.
- Run relevant Gradle tests when a host exists (`./gradlew :composeApp:iosSimulatorArm64Test`,
  `./gradlew :common:testAndroidHostTest`); otherwise say what was verified in CI/Simulator.

## Release workflow

- Bump both `MARKETING_VERSION` and `CURRENT_PROJECT_VERSION` in `iosApp/project.yml`, and update
  the version references in `README.md` and `IOS-PORT.md` so they match.
- The tag and app version must match; releases are built from `main` with `configuration=Release`,
  uploading `Limusic-unsigned.ipa` plus its `.sha256`.
- Keep `dist/` untracked and update `dist/Limusic-unsigned.ipa` and
  `dist/Limusic-unsigned.ipa.sha256` after downloading the artifact.

## Log triage

Logs live on-device in `Documents/Limusic/logs/` (`app.log`, `boot.log`, `error.log`). They may
contain cookies and signed URLs: never paste raw logs into commits, issues or public reports.

Expected noise — do not patch unless behaviour regresses:
- `NSURLErrorDomain -1009` / offline errors.
- YouTube `WEB_REMIX` `403` and `VISIONOS` `400` when the next client succeeds and playback works.
- `AvPlayer: item says X but the catalog says X/2` duration warning (the catalog value is used).
- Listen Together / Discord reconnect-abort errors.

Actionable — investigate and fix: fatal exceptions/crashes (for example layout crashes such as
`LowResBlur needs a bounded size`), unhandled `JobCancellationException` logged as errors, stuck
playback without a working fallback, and regressions in boot checkpoints (`boot.log` must reach
`startup done`).

## Working style

- Use one topic per branch/commit; do not mix unrelated changes or touch the user's uncommitted
  work. Prefer prefixes such as `fix(ios):`, `feat(ios):`, `ci:`, `docs:`.
- Keep the roadmap in `README.md` and phase notes in `IOS-PORT.md` updated when a feature ships.
- Answer in French when the user writes in French. Before pushing, tagging or publishing a
  release, make sure that is what the user asked for.
- Prefer `/preflight`, `/triage-logs`, `/review`, `/translate`, `/next` and `/release-ios`
  commands; use the read-only `reviewer` subagent before expensive CI runs.
