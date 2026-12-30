# Muify architecture

Muify is a local-first Android music player built with Kotlin, Jetpack Compose, and Media3.
It stores metadata in app-private JSON and plays audio that lives on the device. There is no
account system, no backend required, no analytics, and no streaming service integration.

## Stack

- **Language / UI**: Kotlin 2.4, Jetpack Compose (BOM 2024.09), Material 3, Figtree (English) and Vazirmatn (Persian) fonts.
- **Playback**: Media3 ExoPlayer + `MediaSessionService` (Media3 1.5.1).
- **Networking**: OkHttp + kotlinx.serialization; keyless public APIs for catalogs, metadata,
  lyrics, Internet Archive, (opt-in) torrent indexes, and an optional user-configured self-hosted
  cloud archive.
- **BitTorrent**: libtorrent4j 2.1.0-35, packaged but **disabled by default** behind an explicit
  opt-in in Settings → Music sources.
- **Persistence**: `filesDir/library/library.json` plus small sidecar files for recent plays,
  playback queue, Telegram sync state, and cloud-archive sync state. No database and no cloud
  backup.
- **Build**: Gradle 9.3.1, AGP 9.1.1, compile/target SDK 36, min SDK 26, JDK 17 bytecode.

## Source layout

```text
app/src/main/kotlin/com/muify/app/
  MainActivity.kt, MuifyApplication.kt
  model/          Track, Playlist, AppData, Settings, enrichment profiles
  data/           LibraryRepository, ImportParser, LocalFileImporter, LocalTrackMatcher,
                  LyricsRepository, AlbumTracklistMaterializer
  source/         InternetArchiveSource (search, metadata, MP3 download resolution)
  provider/       MuProvider SPI, registry, keyless metadata/catalog adapters
  catalog/        CatalogService/CatalogMerge (remote search, album tracklists, artist profiles)
  cloud/          CloudArchiveClient, CloudArchiveManager, CloudMerge (self-hosted archive sync)
  enrich/         MuEnricher and cached artwork pipeline
  search/         MuSearch (exact + typo-tolerant search) and SmartTrackMatcher
  sync/           FolderSyncManager/Planner (SAF folder mirroring, fingerprints, deep verify)
  telegram/       TelegramBotClient + sync manager (official Bot API, user-owned bot)
  download/       DownloadEngine/Service, LegalSourceResolver, SmartDownloadManager
  torrent/        TorrentEngine/Service, search aggregators, bencode, matcher (opt-in)
  playback/       QueueModel, PlaybackEngine/Service, SeamlessAudio, EdgeSilenceTrimmer
  update/         GitHub Releases update checker, downloader, installer and prompt policy
  di/             AppContainer (manual dependency graph)
  ui/             App shell, ViewModel, routes, overlays, theme, components, screens, sheets
app/src/main/assets/      Starter library JSON, 7 CC-licensed sample tracks, licences
app/src/main/res/         Fonts, launcher icon, strings, backup rules, FileProvider paths
app/src/test/             JVM unit tests (queue, import, search, sync, torrent, update, …)
tools/                    spotify_to_muify.py (stdlib-only, local metadata converter)
docs/                     This file, sources, Spotify import, updates, privacy, screenshots
```

## Domain model

- `Track` — local or metadata-only song. `audioPath` null means metadata-only (downloadable or
  attachable later); `source` records where it came from (`sample`, `archive`, `import`, `direct`,
  `torrent`, `folder`, `spotify`, `telegram`, `preview`, `catalog`, `cloud`).
- `Playlist` — system playlists (`liked-songs`, `local-files`, `telegram-files`,
  `recently-downloaded`, `recent-plays`, `cloud-archive`) and user playlists. Track order is
  `trackIds`.
- `AppData` — immutable snapshot of tracks, playlists, settings, enrichment profiles, synced
  folders, Telegram state, and cloud-archive state. `AppDataDerivedCache` reuses derived
  album/artist/track indexes across copies that do not change those collections.
- `Settings` — Wi-Fi-only downloads, download quality, gapless flag, lossless audio quality
  (default `true`), license filter, auto-enrich, `torrentsEnabled` (default `false`), and
  `lastOpenedAt`.
- `AlbumIdentity` — canonical album id from normalized album title + primary artist, shared by
  Spotify imports, local imports, catalog materialization and folder sync. A one-time migration
  collapses legacy ids.

`LibraryRepository` is the single writer. Mutations go through `Mutate` helpers that update the
`StateFlow`, debounce persistence, and keep the recent-plays / Telegram / cloud-archive sync
sidecars in lockstep. The starter library is seeded from `assets/sample_library.json` on first
launch.

## Playback

- `PlaybackEngine` binds a `MediaController` to `PlaybackService`; `QueueModel` is pure Kotlin and
  owns queue order, manual queue block, shuffle history, and repeat modes.
- `PlaybackAudioMode` / `PlaybackQueuePolicy` select the output pipeline from Settings →
  "Lossless audio quality" (default on). Uniform queues use lossless mode: native sample rate and
  channel layout, Media3's float output path for 24/32-bit FLAC on Android 10+, 16-bit FLAC and
  lossy codecs on the 16-bit path, and no resampling, stereo fold-down or edge trimming; same-format
  consecutive tracks reuse the `AudioTrack` and stay gapless. Mixed-format queues automatically use
  the normalized seamless medley chain so edge trimming and sample-continuous transitions remain
  intact. Turning the setting off forces the normalized chain for every queue.
- `SeamlessAudio` / `SeamlessAudioProcessorChain` normalize every track to 48 kHz stereo 16-bit PCM
  and keep one `AudioTrack` alive across track changes. `EdgeSilenceTrimmer` removes near-silent
  leading edges and trims the tail in playback only (files are never edited).
- Changing the mode rebuilds the `ExoPlayer` with the matching renderers factory and swaps it
  into the live `MediaSession` via `setPlayer`, preserving queue, index, position, shuffle/repeat
  and play state without restarting the service. Cloud stream sources are preserved in both modes.
- `PlaybackPosition` is a separate flow updated only while playing/buffering; paused and
  background sessions wake no ticker. Position checkpoints every 30 s and on pause, seek, track
  change and background.
- Notification / lock-screen controls come from the Media3 session; artwork prefers local covers.

## Library, imports and sync

- **Local files**: SAF picker → tag/duration/embedded-art read → copied into app storage.
- **Phone folders**: `FolderSyncManager` mirrors chosen SAF trees. It uses ContentObservers, a
  sparse foreground poll, a metadata fingerprint fast-path and a manual SHA-256 deep verify.
- **Spotify export**: metadata only (playlists, liked songs, tracks, albums). No audio and no
  network requests. `tools/spotify_to_muify.py` converts exports locally into a
  `muify-import-v1` bundle.
- **Internet Archive**: keyless search over netlabels/CC audio; downloads full-length MP3s with
  provenance and licence/attribution metadata.
- **Direct HTTPS links**: user-attested rights, public-host validation (private/loopback/link-local
  addresses rejected), resumable download, foreground notification.
- **Telegram bot inbox**: user's own `@BotFather` bot token (app-private storage). Polls official
  Bot API for audio posted after the bot joined; optional self-hosted Bot API URL for files >20 MB.
- **Cloud archive (built-in service, optional)**: users sign in or create an account with a
  username/password on the built-in Muify Cloud endpoint (session token in app-private storage).
  Incrementally merges the archive's artists, albums and tracks into the library (cloud wins on
  conflicts; local files/playlists preserved) and downloads requested cloud audio.
- **Catalog search & enrichment**: keyless MusicBrainz, Wikipedia, Deezer and iTunes metadata,
  LRCLIB lyrics, Cover Art Archive artwork. Missing album tracks become metadata-only rows.

## Downloads and smart matching

`SmartDownloadManager` resolves one-tap downloads. It tries audio from the user's connected cloud
archive first, then checks a known direct URL, explicitly licensed Internet Archive matches, and —
**only when the user enabled torrents** — public torrent indexes, ranks candidates with
`SmartCandidateRanker`/`SmartTorrentMatcher` and falls through on failure. Torrent search
aggregates Torrents-CSV, BT4G, Knaben and The Pirate Bay; only audio files are selected and
imported. Manual tools (licensed-source finder, Internet Archive search, direct link, file
import, torrent sheet) live in the track's ⋮ menu.

HTTP downloads are resumable with Range and live in an in-process queue. Torrent tasks persist
across restarts and restore paused. Bulk pause/resume/stop coordinate both engines.

## Music sources and legal policy

- Audio comes from the user's own files, Internet Archive items with CC/PD licences, direct links
  the user has rights to, an optional user-owned Telegram bot inbox, an optional self-hosted cloud
  archive server, or opt-in torrents.
- No unlicensed downloader-bot automation, no DRM circumvention, no streaming-service rippers.
- Torrents and their public indexes are off by default. Enabling requires an explicit confirmation
  in Settings → Music sources and can be turned off at any time.

## Updates

`UpdateManager` checks the public GitHub Releases API for `muify/android`, compares the release
tag with `BuildConfig.VERSION_NAME` using semantic-version rules, selects the APK asset, downloads
it to `filesDir/updates/`, and hands it to Android's package installer through a `FileProvider`.
Automatic checks run when the app enters the foreground and every 6 hours while it stays in the
foreground, throttled to at most one network request per 24 hours; Settings → Software updates
also has a manual check, release notes, download progress and an Install button.

When a newer release is detected, the app shell shows a compact bottom prompt
(`ui/components/UpdatePrompt.kt`) above the mini player/bottom bar and stacks it above snackbars.
The prompt fades/slides in from the bottom and can be swiped down or sideways to dismiss it for
that version; a newer version prompts again. Tapping **Update** opens Settings → Software updates
directly, and the prompt is hidden while the full-screen player, queue, lyrics or keyboard are
open. No GitHub credentials are used. See [UPDATES.md](UPDATES.md).

## UI architecture

- `MuifyApp` hosts the Compose `NavHost`, bottom bar, mini player, sheets and dialogs.
- `MuifyViewModel` exposes repository/engine state and user actions; screens collect state with
  `collectAsStateWithLifecycle`.
- `OverlayController` holds app-wide modal state (menus, sheets, confirmation dialogs).
- Design tokens live in `ui/theme/Theme.kt` (`MuifyColors`, `MuifyType`, spacing, radii) and are
  shared by every screen. All touch targets are at least 48 dp.

## Privacy and storage

- No accounts, ads, analytics, telemetry, crash reporting or developer-operated servers.
- Library, tokens and downloads live in app-private storage and are excluded from Android cloud
  backup (`backup_rules.xml`, `data_extraction_rules.xml`).
- Network requests occur only for the features the user invokes: Internet Archive, metadata and
  catalog providers, lyrics, artwork, torrent indexes/peers (opt-in), Telegram Bot API (when
  configured), the self-hosted cloud archive (when configured), and GitHub Releases (update
  check).

## Known limitations

- Android only in this repository; the Linux desktop client lives at [muify/linux](https://github.com/muify/linux).
- Internet Archive is not a mainstream catalog; licences are uploader-supplied.
- HTTP download queue state is in memory; partial `.part` files are reused on re-enqueue.
- Torrent archives inside RAR/7z are not extracted; audio files only.
- Lyrics require network on first view; offline LRC sidecars are not supported yet.
- Complete tracklists and remote search need network access to the keyless providers.
- Normalize-volume is not implemented as an audio processor.
- The offline build uses the platform FLAC decoder (`media3-decoder-flac` is not cached);
  Android 8/9 platform FLAC decoders are 16-bit only, so 24-bit FLAC float output requires
  Android 10+ (or bundling the libFLAC extension online). AudioFlinger/HAL may still resample
  to the system mix rate even when the app passes the native sample rate.
