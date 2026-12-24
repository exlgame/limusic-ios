---
description: Cut and publish an iOS release from main
---

Prepare and publish the next iOS release. Target version/notes: $ARGUMENTS (if empty, inspect
`iosApp/project.yml`, `README.md`, `IOS-PORT.md` and recent commits to propose the next patch
version and notes, and confirm with the user before touching remote state).

Steps:
1. Verify the working tree is clean and `main` matches `origin/main`; ensure
   `MARKETING_VERSION` and `CURRENT_PROJECT_VERSION` in `iosApp/project.yml`, `README.md` and
   `IOS-PORT.md` agree. Bump them if needed and commit/push on `main`.
2. Check the tag `vX.Y.Z` does not already exist (`git tag`, `gh release view`). Run
   `python3 scripts/ios_preflight.py`.
3. Dispatch `gh workflow run ios-ipa.yml --ref main -f configuration=Release`, then watch the
   run in the background (`gh run watch <id> --exit-status`). If it fails, inspect the failed
   step, fix on `main`, push and dispatch again.
4. On success, download the `Limusic-unsigned-ipa-Release` artifact with `gh run download`,
   verify the app bundle exists (`unzip -l`), copy the IPA to `dist/Limusic-unsigned.ipa`, and
   write `sha256sum` output to `dist/Limusic-unsigned.ipa.sha256`. Confirm `dist/` stays
   untracked/ignored and the built commit matches `HEAD`.
5. Create tag `vX.Y.Z` on the built commit and publish the GitHub Release with the IPA and
   `.sha256` attached and notes summarizing the changes since the previous release. Verify the
   release assets and digests, then report the version, build number, commit, run URL, asset
   size and SHA-256. Never commit `dist/` or secrets.
