# Muify

A local-first, offline music player for Android. Muify keeps your library on your device, plays
audio you own or legally download, and never asks for an account. No ads, no streaming service
integration, no telemetry.

Built with Kotlin, Jetpack Compose, and Media3. Version **1.3.10**.

<p align="center">
  <img src="docs/screenshots/home.png" width="200" alt="Home" />
  <img src="docs/screenshots/search.png" width="200" alt="Search" />
  <img src="docs/screenshots/library.png" width="200" alt="Your Library" />
</p>
<p align="center">
  <img src="docs/screenshots/now-playing.png" width="200" alt="Now Playing" />
  <img src="docs/screenshots/settings.png" width="200" alt="Settings" />
  <img src="docs/screenshots/sources.png" width="200" alt="Music sources" />
</p>

## Highlights

- **Local-first library** — tracks, playlists, play history and settings live in app-private
  storage and are excluded from Android cloud backup. The bundled CC starter library works
  offline on first launch.
- **Seamless playback** — Media3 playback service with gapless transitions, native-rate lossless
  playback for same-format queues by default (24/32-bit FLAC float output on Android 10+, no
  app-level resampling), automatic 48 kHz/16-bit normalized seamless medley mode for mixed-format
  queues (or when lossless is turned off), a persistent queue across track changes,
  shuffle/repeat, crossfaded Now Playing, synced/plain lyrics from LRCLIB, and a bottom mini
  player.
- **Organize your way** — Liked Songs, editable playlists, pin favourites, search across songs,
  albums, artists and playlists, and complete album/artist pages built from keyless open catalogs.
- **Bring your own music** — import audio files, mirror phone folders automatically with SAF
  folder sync (including manual SHA-256 verification), attach direct HTTPS links, or connect your
  own Telegram bot as a private file inbox.
- **Legal sources** — search and download Creative Commons / public-domain audio from the
  Internet Archive, with licence and attribution kept on each track.
- **Cloud archive and account (optional)** — the app connects to the built-in Muify Cloud
  service. In **Settings → Account** you can sign in or create an account with a username and
  password (with confirmation) entirely in the app; Google is shown but disabled until the
  server enables it. Signing in merges the archive's artists, albums and tracks into this phone,
  streams cloud audio and downloads it before falling back to other sources. Session tokens are
  stored in Android Keystore-backed private storage; the server address is built in and no
  server-URL or API-key box is shown. Local playback never requires an account.
- **Spotify export import (metadata only)** — convert your own Spotify export locally; no Spotify
  account, credentials or audio are involved.
- **One-tap smart download** — for a missing track, Muify resolves the best direct, Internet
  Archive or (if enabled) torrent match and imports the audio automatically.
- **Torrents are off by default** — BitTorrent support and public-index search stay disabled until
  you explicitly enable them in **Settings → Music sources**, with a confirmation explaining the
  legal responsibility. Entry points are hidden while off.
- **In-app updates** — Muify checks this repository's GitHub Releases while in the foreground
  (at most once an hour) and shows a small bottom prompt when a new version is available; swipe it
  away to dismiss it for that version (remembered after restarts) or tap **Update** to jump to **Settings → Software updates**, where you can
  download and install the APK. See [docs/UPDATES.md](docs/UPDATES.md).
- **Languages** — Persian (فارسی) is the default interface with a full RTL layout and the bundled
  Vazirmatn typeface; switch between فارسی and English in **Settings → Language**. The choice is
  saved with your other settings and survives updates.
- **Polished settings** — grouped, clear sections for library, playback/downloads, enrichment,
  updates and about, with a functional update panel and no dead toggles.

## Install

### Android

Download the latest APK from [GitHub Releases](https://github.com/muify/android/releases).

- Android 8.0 (API 26) or newer.
- The first install asks you to allow installs from your browser or file manager. In-app updates
  ask you to allow "Install unknown apps" for Muify once.
- Releases are signed; keep updating from the same source so Android accepts newer versions.

### Linux desktop client

One command installs the latest Linux release into `~/.local/bin/muify` (with desktop entry and icon):

```bash
curl -fsSL https://raw.githubusercontent.com/muify/linux/main/install.sh | bash
```

See [muify/linux](https://github.com/muify/linux) for AppImage/.deb details, source builds and the Linux client's in-app updates.

## Build from source

Requirements: JDK 21, Android SDK platform 36 and build-tools 36.0.0, and network access for the
first Gradle dependency fetch.

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

For a signed release build, provide the signing variables described in
[docs/UPDATES.md](docs/UPDATES.md), then run `./gradlew :app:assembleRelease`.

Gradle 9.3.1, AGP 9.1.1 (built-in Kotlin), Kotlin 2.4.21, Compose BOM 2024.09.00, Media3 1.5.1,
Coil 2.7.0, OkHttp 4.12.0. `settings.gradle.kts` lists Aliyun mirrors first for networks where
Google Maven is slow; standard Google/Maven Central repositories follow.

### Private local fixtures

Debug builds can import a gitignored `app/src/debug/assets/spotify_local.json` on first launch.
Generate one locally from your own Spotify export with `tools/spotify_to_muify.py`; see
[docs/SPOTIFY_IMPORT.md](docs/SPOTIFY_IMPORT.md). Release builds never include it, and no personal
data is committed to this repository.

## Privacy

Muify needs no account for local playback and has no analytics, ads, telemetry or
developer-operated server. Network access is used only for features you invoke (Internet Archive,
metadata/catalog providers, lyrics, artwork, torrents when enabled, your own Telegram bot, the
cloud archive you configure and sign in to, and GitHub Releases for updates). Read the full [docs/PRIVACY.md](docs/PRIVACY.md).

## Project layout

```text
app/src/main/kotlin/com/muify/app/
  model/       Track, Playlist, AppData, Settings, enrichment profiles
  data/        LibraryRepository, ImportParser, LocalFileImporter, LyricsRepository
  source/      InternetArchiveSource
  provider/    Provider SPI, registry, keyless metadata/catalog adapters
  catalog/     remote search, album tracklists, artist profiles
  cloud/       self-hosted Muify Cloud archive client, sync and merge
  enrich/      metadata + artwork enrichment pipeline
  search/      MuSearch (exact + typo-tolerant) and SmartTrackMatcher
  sync/        SAF folder mirroring (observers, fingerprints, deep verify)
  telegram/    official Bot API client and sync manager
  download/    resumable downloads and smart download manager
  torrent/     opt-in BitTorrent engine, index search, matching
  playback/    queue model, Media3 engine/service, seamless audio chain
  update/      GitHub Releases checker, downloader, installer
  di/          AppContainer
  ui/          Compose shell, ViewModel, navigation, theme, screens, sheets
app/src/main/assets/      starter library JSON, CC sample audio/covers, licences
app/src/test/             JVM unit tests
tools/                    spotify_to_muify.py
docs/                     architecture, sources, updates, privacy, Spotify import, screenshots
```

## Documentation

| Document | What it covers |
| --- | --- |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Modules, data model, playback, sync, downloads, updates, privacy |
| [docs/MUSIC_SOURCES.md](docs/MUSIC_SOURCES.md) | Imports, Internet Archive, Telegram inbox, opt-in torrents, metadata providers |
| [docs/SPOTIFY_IMPORT.md](docs/SPOTIFY_IMPORT.md) | Converting and importing a Spotify export locally |
| [docs/UPDATES.md](docs/UPDATES.md) | In-app updater, release checklist, signing |
| [docs/PRIVACY.md](docs/PRIVACY.md) | Network requests, permissions and data handling |
| [SECURITY.md](SECURITY.md) | Reporting security issues |
| [LICENSE](LICENSE) | MIT License |

## Platforms

- **Android** — this repository.
- **Linux** — desktop client at [muify/linux](https://github.com/muify/linux) (Electron, AppImage/.deb, in-app GitHub Releases updates).

## Credits & licences

- **Sample music** — Kai Engel, *The Run* (CC BY 3.0); Jason Shaw / Audionautix,
  *Audionautix: Acoustic* (CC BY 3.0 US). Re-encoded to 128 kbps MP3 for the offline starter
  library. Full attribution is in
  [app/src/main/assets/licenses/SAMPLE_MUSIC_LICENSES.md](app/src/main/assets/licenses/SAMPLE_MUSIC_LICENSES.md)
  and in the app under track info.
- **Fonts** — Figtree by Erik Kennedy for English and Vazirmatn by Saber Rastikerdar for Persian, both SIL Open Font License 1.1 (see [docs/Vazirmatn-OFL.txt](docs/Vazirmatn-OFL.txt)).
- **Libraries** — AndroidX/Jetpack Compose, Media3, OkHttp, Coil, kotlinx.coroutines,
  kotlinx.serialization (Apache 2.0); libtorrent4j 2.1.0-35 (MIT); lyrics via lrclib.net.
- **License** — MIT (see [LICENSE](LICENSE)).

Muify is not affiliated with Spotify. It uses its own name, icons, font and assets.

## Known limitations

- Android-only in this repository.
- Internet Archive is not a mainstream catalog; licences are uploader-supplied and should be
  verified on the source page.
- Complete album tracklists, artist discographies and remote search need network access to the
  keyless providers.
- Torrent archives inside RAR/7z are not extracted; only loose audio files are imported.
- HTTP download queue state is in memory; partial `.part` files are reused when re-enqueued.
- Lyrics require network access on first view; offline LRC sidecars are not supported yet.
- Normalize-volume is not implemented as an audio processor.
