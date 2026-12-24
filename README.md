<div align="center">

<img src="./assets/banner.webp" alt="Limusic Banner" width="100%">

# Limusic for iOS

**A native iOS YouTube Music client. Kotlin Multiplatform + Compose Multiplatform, ad-free.**

<p align="center">
  <a href="https://github.com/exlgame/limusic-ios/releases/latest"><img alt="GitHub Release" src="https://img.shields.io/github/v/release/exlgame/limusic-ios?display_name=release&style=for-the-badge&color=a10935"></a>
  <img alt="License" src="https://img.shields.io/github/license/exlgame/limusic-ios?style=for-the-badge&color=1881cc">
  <img alt="iOS 16.0+" src="https://img.shields.io/badge/iOS_16.0+-000000?style=for-the-badge&logo=apple&logoColor=white">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white">
  <img alt="Compose Multiplatform" src="https://img.shields.io/badge/Compose_Multiplatform-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white">
</p>

**Limusic for iOS** is the iPhone and iPad side of [Limusic](https://github.com/SimoHypers/limusic),
built from the code of [Limusic for Android](https://github.com/SimoHypers/limusic-android).
It talks directly to YouTube's internal API — no backend server, no ads in the audio — and plays
through AVPlayer. It is an **unofficial, experimental port**: the shared Kotlin code is the
Android app's, the Android-only layers were replaced with iOS equivalents.

</div>

---

> **Status: v0.3.1, early preview.** The app runs, signs in to YouTube Music, browses, searches,
> plays audio in the background and drives the lock screen, Control Center and headset buttons.
> Several Android features are stubbed out on purpose (see the table below); this is a real port,
> not a mock-up, but treat it as a daily driver you can lose on a bad day.

---

## Features

**What works today**

- **Ad-free playback** from YouTube's own streams, with the app open, in the background, or with
  the screen locked
- **Long DJ sets and mixes** start almost immediately: a byte-range HLS playlist built from the
  fMP4 header lets AVPlayer fetch just the init segment and the fragments around the playhead,
  with a bounded 4 MiB range loader as fallback
- **Lock screen, Control Center, AirPods and headset controls**: title, artist, album, artwork,
  queue position, play/pause, next/previous, 15-second skips, scrubbing, and correct behaviour on
  calls and Siri interruptions or when headphones are unplugged
- **Search & browse**: songs, albums, artists, playlists and the YouTube Music home feed
- **Sign in** with your YouTube Music account, several accounts at once with switching between them
- **Your library**: likes, follows and saved playlists on your account; playlists, albums, artists
  and songs in the usual tabs; unsigned, everything stays on the phone
- **Queue** with radio and autoplay, shuffle that sticks, repeat
- **Synced lyrics** with the provider picker and timing nudge; word-by-word sources where available,
  and romanization of twelve languages, Japanese included
- **Three player styles** (Classic, Material 3 Expressive, Immersive) with animated covers
- **Themes and colour**: cover-tinted colours, Catppuccin, AMOLED, Neon, custom accent, fonts,
  corner roundness, light and dark
- **Last.fm scrobbling** with live preview and title-cleaning rules
- **Ten-band equalizer** with the stored AutoEq presets, preamp and a curve that follows the slider
  while the track plays
- **Crossfade and volume normalization**: linear 1–10 s crossfades on two `AVPlayer` decks (with
  optional skipping inside albums) and per-track loudness normalization to −14 LUFS in the native
  audio DSP, turning loud tracks down and never boosting quiet ones
- **AirPlay, Bluetooth and speaker routing** from the player's output sheet, through Apple's route picker
- **Playback speed**, sleep timer with fade-out, seek and volume from the system UI
- **Offline downloads**: songs, albums, playlists and the liked-songs library saved as AAC files
  in the app's own folder and played from disk with no network
- **Listen Together** rooms and **Play Anywhere** device linking, shared with the desktop app

**Shipped but iOS-limited**

| Area | What to expect on iOS |
|---|---|
| **Downloads** | Audio-only, in AAC inside the app's Documents folder (no folder picker). Downloads run while the app is open: iOS suspends them in the background, and an interrupted one starts over. Each file carries a `<bytes>\|<sha256>` receipt, checked at launch, so a truncated or replaced file is dropped instead of played. The library stops at 4 GB and always leaves 512 MB free. The Wi-Fi-only switch is hidden |
| **Chromecast** | Google Cast is not implemented. The player's output sheet shows Apple's own route picker instead, which hands the existing session to AirPlay, Bluetooth or the speaker |
| **QR scanning** (joining a Listen Together room) | The camera sheet says the scanner is not available; type the room code instead |
| **Backup / restore, storage stats** | The archive and the storage numbers are Android file formats; the settings are hidden rather than writing a broken backup |
| **Discord Rich Presence** | The OAuth redirect now returns to the app through its `limusic://` handler; the presence gateway itself is untested on iOS |
| **Music videos, picture in picture** | Video renders in the player, but there is no PiP or background video yet |
| **Widget, CarPlay, Siri shortcuts** | Not yet |
| **In-app updates** | Impossible on iOS by design: a new build means a new IPA |

The interface, the translations, the themes and the icons come from the Android app and are shared
verbatim. A capability set in `PlatformCapabilities` now decides what is offered, so the iPhone UI
no longer shows Android-only entries that would refuse every tap.

---

## Install

There is no App Store build. Every release is an **unsigned IPA**, ready to sideload.

1. Download `Limusic-unsigned.ipa` from the [latest release](https://github.com/exlgame/limusic-ios/releases/latest).
2. On a Windows or Mac computer, use [Sideloadly](https://sideloadly.io) (or
   [AltStore](https://altstore.io)): plug the iPhone in, drop the IPA, sign in with your Apple ID.
3. Open the app on the phone. The first launch asks iOS to trust the developer: approve it in
   **Settings → General → VPN & Device Management**.

With a free Apple ID the app is valid for **7 days** and you can keep **3 apps** signed at once;
re-sideload to renew. A paid Apple Developer account ($99/year) gives a year and TestFlight.

Requires **iOS 16.0 or newer**, arm64. The app keeps its database and logs in its own Documents
folder, which is visible in the Files app (`Limusic/logs` holds the app log and the boot trace).

Since **v0.1.1** the IPA is a **Release** build (~30 MB IPA, ~113 MB installed), linked on CI with
the lean whole-program options (devirtualization and static-initializer phases disabled, see
`IOS-PORT.md` for the details). v0.1.0 was a Debug build (~44 MB IPA) while the Release link was
still being solved; the app code is the same.
---

## Roadmap

Shipped through **v0.3.0** (v0.3.1 is in CI): playback, background audio, lock screen and remote
controls, crossfade, loudness normalization, equalizer, AirPlay/Bluetooth routing, offline
downloads, long DJ mixes, synced lyrics, Listen Together and deep links. The plan below is ordered
by priority; each item links to its tracking issue or pull request where one exists.

### P0 — Finish the current release
- [ ] **Publish v0.3.1 (build 12)** when the Release `ios-ipa` run is green: download the IPA,
      verify its size and SHA-256, update `dist/Limusic-unsigned.ipa` and `.sha256`, tag `v0.3.1`,
      and create the GitHub Release with the IPA, checksum and release notes (lot 1 plus the
      language, playlist, crash and cancellation fixes).
- [ ] **Validate v0.3.1 on an iPhone**: startup, playback, background/resume, playlists with
      blocked artists, and no new crash in `app.log`/`error.log`.

### P1 — Playback stability and resilience
- [ ] **BotGuard PO tokens via `WKWebView`**: restore the `WEB_REMIX` stream path that currently
      falls back to `VISIONOS 1.02` after `403`/`400` refusals.
- [ ] **HLS live streams**: implement the radio/live path currently stubbed to `null`, with a
      clean fallback.
- [ ] **Reduce remaining log noise**: check the doubled `AvPlayer` duration warning and expected
      network errors; keep `E/` for real anomalies only.
- [ ] **Playback regression coverage**: network drops, audio-route changes, background/foreground,
      long tracks and recovery after a crash.

### P2 — Most requested features
- [ ] **Now Playing Widget — PR [#25](https://github.com/exlgame/limusic-ios/pull/25)
      (Partvision)**: rebase on `main` and resolve conflicts; port the safeguards from
      `fork/feature/ios-widgets` (bounded artwork encoding, coalesced WidgetKit reloads, snapshot
      expiry, snapshot tests); move hard-coded widget strings to resources; compile the extension
      in CI; validate the unsigned IPA → Sideloadly/AltStore App Group path on device, including
      the fallback when the App Group is unavailable.
- [ ] **Picture in Picture and background video — [#6](https://github.com/exlgame/limusic-ios/issues/6)**:
      `AVPictureInPictureController` with `AVPlayerLayer`, manual PiP button and automatic entry
      when backgrounding video only, PiP controls driving the same player, plus Simulator/device
      validation.
- [ ] **Translations — [#9](https://github.com/exlgame/limusic-ios/issues/9)**: complete the 19
      missing French keys, add complete German, then fill Spanish/Italian/Portuguese/Vietnamese;
      document the translation workflow in `CONTRIBUTING.md`.

### P3 — iOS polish and platform readiness
- [ ] **Keychain** for cookies, tokens and secrets instead of the current storage.
- [ ] **Privacy manifest** and permission-usage review.
- [ ] **iPad layout pass — [#8](https://github.com/exlgame/limusic-ios/issues/8)**: navigation
      rail and mini-player, artwork pager, queue sheets, Settings, rotation and Slide Over.
- [ ] **Siri / Shortcuts and CarPlay**.
- [ ] **Validate Discord Rich Presence on iOS** (OAuth redirect works; gateway untested).

### P4 — Long term / optional
- [ ] **App Store / TestFlight**: Apple Developer account, signing, compliance and
      content/trademark review for an unofficial YouTube client.
- [ ] **Background downloads and `.part` resume**, subject to iOS background-transfer limits.
- [ ] **Listen Together QR scanner**, iOS-format **backup/restore** and **storage statistics**.
- [ ] **Real Last.fm integration** only if API credentials are provided; keep it hidden
      otherwise.

---

## Community

Limusic for iOS is meant to grow with the people using it, not stay a one-person project.

- [CONTRIBUTING.md](CONTRIBUTING.md) — how to build, test, and open a pull request; the house rules
  for this port.
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — the module map and one song's trip from the queue
  to the lock screen.
- [Good first issues](https://github.com/exlgame/limusic-ios/issues?q=is%3Aissue+is%3Aopen+label%3A%22good+first+issue%22)
  and [help wanted](https://github.com/exlgame/limusic-ios/issues?q=is%3Aissue+is%3Aopen+label%3A%22help+wanted%22)
  are the easiest ways in.
- [Code of Conduct](CODE_OF_CONDUCT.md) and the [security policy](SECURITY.md).
- Bug reports and ideas go through the issue forms; [Discord](https://discord.gg/jWWydPV3FF) is
  for questions and music talk.
- No Mac? Open a PR and ask for the `ci:smoke` label: the Simulator build and the startup logs run
  on GitHub Actions, so you can contribute from Linux or Windows.

---

## How it works

- **One codebase, two platforms.** The UI, the YouTube client, the library, lyrics, Last.fm,
  Listen Together and the playback state machine live in `commonMain`. Android binds them to
  Media3; iOS binds them to AVPlayer.
- **YouTube on the phone.** Streams are resolved the way the Android app does it: InnerTube
  identities, a signature/`n` solver running in QuickJS, and BotGuard PO tokens where the web
  client needs them. Nothing goes through a third-party server.
- **iOS substitutes**, in `*iosMain` source sets: `AVPlayer` + `AVAudioSession` for playback,
  `MPNowPlayingInfoCenter`/`MPRemoteCommandCenter` for the lock screen, NSURLSession/Ktor Darwin
  for networking, `IosDownloadHandler` + `URLSession`-backed Ktor for offline files, Room's KMP
  driver for storage, Coil with the Ktor fetcher for artwork.
- **The queue stays platform-neutral.** Items carry a `videoId`; the iOS player resolves it to a
  signed URL just before loading, prefers AAC in MP4 (AVPlayer has no WebM demuxer) and reuses a
  cached format row until it expires. A downloaded track short-circuits that lookup: the file on
  disk always wins, even when its format row has expired.

Repository layout for the iOS side:

```
composeApp/            Compose Multiplatform app (commonMain + iosMain actuals)
core/data/             KMP data layer, AvPlayerMediaPlayer, Room, downloads
core/domain/           models, repositories, the playback handler contract
core/common/           shared utilities (config, logging, i18n helpers)
iosApp/                XcodeGen shell: SwiftUI host + ComposeUIViewController
.github/workflows/     ios-foundation (compile gate), ios-ipa (unsigned IPA)
dist/                  last locally kept IPA
```

---

## Build from source

Requirements: **macOS with Xcode 16 or newer**, JDK 21, the Android SDK (Gradle configures the
Android modules even for an iOS build), and [XcodeGen](https://github.com/yonaskolb/XcodeGen).

```bash
# 1. Compile check for both Apple targets (no Xcode needed beyond the SDK)
./gradlew :composeApp:compileKotlinIosArm64

# 2. Generate the Xcode project and build an unsigned app
(cd iosApp && xcodegen generate)
xcodebuild -project iosApp/Limusic.xcodeproj -scheme Limusic \
  -configuration Debug -sdk iphoneos -destination 'generic/platform=iOS' \
  -derivedDataPath build CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO build

# 3. Package it as an IPA
mkdir -p Payload && cp -R build/Build/Products/Debug-iphoneos/Limusic.app Payload/
zip -qry Limusic-unsigned.ipa Payload
```

`ios-foundation` and `ios-ipa` run on a macOS GitHub runner and can be triggered by hand from the
Actions tab. `ios-ipa` accepts `Debug` (default, fast) or `Release` (the published build: lean
whole-program link, ~80 minutes, job timeout 150 minutes). The `Debug` commands above are the
quick local loop; the Release build is best left to CI.

Last.fm needs your own API credentials and they are not in the repo. Add them to
`local.properties` — everything else builds and runs without them:

```
LASTFM_API_KEY=your_key
LASTFM_SECRET=your_secret
```

---

## Diagnostics

If the app fails to launch, open **Files → On My iPhone → Limusic → logs**:

- `boot.log` — one line per startup step, written synchronously, so a crash still names the last
  step it reached
- `app.log` — the normal log (player errors, stream resolution, network failures)
- `crash.log` — the last uncaught Kotlin or Objective-C exception; it is folded into `app.log` at
  the next launch, then removed

Attach them to a bug report. The app also copies a ready-made report to the clipboard from
**Settings → About → Report a bug**.

The same lines also go to Apple's unified log, under the `com.simohypers.limusic` subsystem and
one category per area (`boot`, `player`, `network`, `ui`). On a Mac, connect the iPhone and run:

```bash
log stream --predicate 'subsystem == "com.simohypers.limusic"' --level debug
```

Or open **Console.app**, select the phone, and filter on that subsystem. Signed URLs, cookies and
tokens are stripped from these public entries as well as from `app.log`/`error.log`, so the log
files are safe to attach. On Windows or Linux, `idevicesyslog` from libimobiledevice reads the same
stream. Signal-level crashes
(segfault, watchdog kill, out of memory) do not run the exception hooks: `boot.log` is the trail
there.

---

## Credits

- [Limusic for Android](https://github.com/SimoHypers/limusic-android) and
  [Limusic](https://github.com/SimoHypers/limusic) by SimoHypers — the app this is a port of, and
  the source of nearly all of its code
- [SimpMusic](https://github.com/maxrave-dev/SimpMusic) by maxrave-dev and its contributors — the
  project Limusic for Android grew from
- [NewPipe](https://github.com/TeamNewPipe/NewPipe) — the PoToken minter, ported into the app

Limusic for iOS is distributed under the **GPL-3.0**, like its upstream. If you fork it or ship a
modified build, keep the source available and keep this attribution.

---

## Disclaimer

This project is not affiliated with, funded, authorized, endorsed by, or in any way associated with
YouTube, Google LLC, or any of their affiliates and subsidiaries. All trademarks and intellectual
property referenced here belong to their respective owners. Sideloading voids nothing you own, but
follow the laws and terms that apply to you.

[GPL-3.0](LICENSE)
