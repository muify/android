# In-app updates

Muify updates itself from public GitHub Releases in this repository (`muify/android`). No
credentials, API keys, or third-party update SDK are used.

## How the app checks

1. `UpdateManager` requests
   `https://api.github.com/repos/muify/android/releases/latest` with a `Muify/<version>` user agent.
2. It ignores drafts and pre-releases, parses `tag_name` as a semantic version, and compares it to
   `BuildConfig.VERSION_NAME`. A release is offered only when the tag is strictly newer and carries
   an `.apk` asset over HTTPS.
3. Asset selection prefers `*universal*.apk`, then `*muify*.apk`, then the first `.apk`.
4. The app checks when it enters the foreground and every 6 hours while it stays in the
   foreground, throttled to at most one successful network request per 24 hours (failed
   automatic checks retry after 30 minutes), and on demand from
   **Settings → Software updates → Check for updates**. The last discovered update and the
   dismissed prompt version are stored in app-private preferences so they survive restarts.
5. When a newer release is available, a compact prompt slides up gently from the bottom of the
   app, above the bottom bar, mini player and snackbars (unless the full-screen player, queue or
   lyrics are open, or the keyboard is visible). Swipe the prompt down or sideways to dismiss it
   for that version; a newer release prompts again. Tapping **Update** dismisses the prompt and
   opens **Settings → Software updates** directly.
6. **Download update** streams the APK to `filesDir/updates/` with progress, checks the byte count,
   and keeps it for installation. **Install update** opens Android's package installer through a
   `FileProvider`. On Android 8+ the first install asks the user to allow "Install unknown apps"
   for Muify; the app opens that system screen and the user taps Install again.

The release notes, update status and a link to the GitHub release page are shown inline in
Settings, alongside the download and install actions.

## Publishing a release

Requirements:

- `versionName` in `app/build.gradle.kts` matches the release tag without the `v`
  (for example `versionName = "1.1.0"` and tag `v1.1.0`).
- `versionCode` is increased for every release.
- The APK is signed with the same release keystore as previous releases, otherwise Android will
  refuse to install it over an existing copy.
- The release is published (not draft, not pre-release) with an APK asset attached.

Checklist:

```bash
# 1. bump versionName + versionCode, run tests, commit
./gradlew :app:testDebugUnitTest

# 2. tag and push
git tag v1.1.0
git push origin v1.1.0

# 3. GitHub Actions builds, tests and publishes the release APK/checksum
#    (workflow: .github/workflows/release.yml)
```

Manual fallback (if Actions is unavailable):

```bash
export MUIFY_KEYSTORE_PATH=/path/to/muify-release.jks
export MUIFY_KEYSTORE_PASSWORD=...
export MUIFY_KEY_ALIAS=muify
export MUIFY_KEY_PASSWORD=...
./gradlew :app:assembleRelease
gh release create v1.1.0 \
  app/build/outputs/apk/release/app-release.apk#muify-universal-v1.1.0.apk \
  --title "Muify 1.1.0" --notes-file RELEASE_NOTES.md
```

## Release signing

Release builds read the keystore from environment variables:

- `MUIFY_KEYSTORE_PATH` — path to the `.jks` file
- `MUIFY_KEYSTORE_PASSWORD`
- `MUIFY_KEY_ALIAS`
- `MUIFY_KEY_PASSWORD`

The keystore is never committed. In CI it is provided as repository secrets
(`MUIFY_KEYSTORE_BASE64`, `MUIFY_KEYSTORE_PASSWORD`, `MUIFY_KEY_ALIAS`, `MUIFY_KEY_PASSWORD`).
Keep a secure offline backup of the keystore: losing it means future updates cannot be installed
over existing releases.

If no keystore is configured, `assembleRelease` produces an unsigned APK. Debug builds are signed
with the Android debug key and cannot be updated by a release-signed APK (and vice versa).

## Notes for forks

The update source is fixed to `muify/android` via `BuildConfig.UPDATE_REPO`. If you fork the app
and publish your own releases, change `UPDATE_REPO`, `SOURCE_URL`, and `RELEASES_URL` in
`app/build.gradle.kts` and use your own signing key and application id.

## Data and sync progress across updates

Installing an update never clears or resets app data. The updater hands the APK to Android's
normal package installer as an **in-place update**:

- same `applicationId` (`com.muify.app`), same release signing key, and a higher `versionCode`
  (`UpdateManager` validates both the package name and that the APK's versionCode is newer than
  the running app before opening the installer);
- Android keeps `/data/user/0/com.muify.app/` untouched: `library/library.json`, playlists,
  likes, listening history, downloaded audio/covers, `sync_state.json`, folder-sync manifests,
  Telegram sync state, playback queue, and update preferences all survive;
- sync watermarks, cursors, folder fingerprints, pending requests and Telegram update offsets
  are loaded from disk on launch, so the next sync continues incrementally instead of starting
  from scratch;
- version migrations in the app must be additive and idempotent; never change the applicationId
  or signing key, and never ask users to uninstall before updating.

Do not run `adb install --uninstall`/`pm clear` in release instructions — those remove data.
Any feature that syncs with a remote service must persist its cursor and queue state in
app-private storage and resume from them after an update, never resetting on version changes.
