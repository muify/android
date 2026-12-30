# Privacy

Muify is local-first: your music library, playlists, listening history, settings and downloads
live only in the app's private storage on your device.

## What Muify does not do

- No account, sign-in, ads, analytics, telemetry, crash reporting, or usage tracking.
- No developer-operated server. Muify does not upload your library or listening history anywhere.
- No automatic cloud backup: Android cloud backup and device-transfer rules exclude all app data.
- Debug logging is off by default. If you enable **Settings → Diagnostics → Debug logging**, crash
  stacks and playback/cloud-sync events are saved locally under
  `Android/data/com.muify.app/files/debug-logs/`; they are never uploaded automatically and are
  only shared when you tap **Share debug log**.

## When Muify uses the network

Only when you use a feature that needs it:

| Feature | Destinations |
| --- | --- |
| Internet Archive search / download | `archive.org` |
| Metadata, catalog search and artwork | MusicBrainz, Wikipedia/Wikidata, Deezer, iTunes Search, Cover Art Archive, LRCLIB |
| Lyrics | `lrclib.net` |
| Direct link downloads | The HTTPS URL you enter |
| Cloud archive sync (optional) | The built-in Muify Cloud service (`muify.45-135-242-168.nip.io`) |
| Telegram bot inbox (optional) | `api.telegram.org` or the local Bot API server URL you configure |
| Torrents (off by default) | Public torrent indexes you search, plus BitTorrent peers/trackers for torrents you add |
| App updates | `api.github.com` and GitHub release download URLs |

## Tokens and sensitive data

- A Telegram bot token, if you add one, is stored in app-private storage and sent only to Telegram
  (or your configured local Bot API server).
- A cloud account session token, if you sign in, is stored in Android Keystore-backed private
  storage and sent only to the built-in Muify Cloud service as a Bearer token. The server address
  is fixed in the app; no manual API key is accepted.
- Torrent search/download state is stored locally under `files/torrents/`.
- Spotify exports are processed locally. The app never accesses a Spotify account and never
  includes Spotify credentials. Generated Spotify import files are excluded from git.
- Update downloads are stored in app-private storage and shared read-only with Android's package
  installer through a `FileProvider`.

## Permissions

- `INTERNET`, `ACCESS_NETWORK_STATE` — network features above.
- `FOREGROUND_SERVICE*`, `WAKE_LOCK`, `POST_NOTIFICATIONS` — playback and download notifications.
- `REQUEST_INSTALL_PACKAGES` — only used when you tap **Install update** in Settings.

## Third-party services

Each provider has its own terms and privacy policy; requests to those services are subject to
their policies. Downloaded audio keeps its licence and attribution metadata. Muify is not
affiliated with Spotify or any streaming service.
