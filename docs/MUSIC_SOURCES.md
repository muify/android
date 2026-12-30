# Music sources

Muify plays audio stored on your device. These are the ways to add or download music.

## Local and user-owned

- **Audio files** — MP3, M4A/AAC, FLAC, OGG/Opus, WAV and WebM/M4B via the system file picker.
  Tags, durations and embedded artwork are read locally.
- **Phone folders** — mirror one or more folders through Android's Storage Access Framework.
  Muify tracks ownership in a manifest, imports new/changed files, removes files deleted from
  synced folders, and merges duplicates into existing tracks. Automatic checks use
  ContentObservers, a sparse foreground poll and a metadata fingerprint; **Verify contents** does
  a manual SHA-256 deep check.
- **Direct HTTPS links** — attach a link to an audio file you have the right to use. Private,
  loopback and link-local addresses are rejected and you confirm permission before accepting.
- **Telegram bot inbox (optional)** — create your own bot with `@BotFather`, add it to a channel or
  group, and paste its token in Music sources. Muify downloads audio posted after the bot joined
  into the **Telegram Files** playlist. The official API caps files at 20 MB; a self-hosted local
  Bot API server raises the limit to 2 GB. Third-party downloader bots are not supported.
- **Spotify export (metadata only)** — import playlists, liked songs, albums and artists from your
  own Spotify data export. No audio is included and no Spotify account or credentials are used.
  See [SPOTIFY_IMPORT.md](SPOTIFY_IMPORT.md).

## Internet Archive

Keyless search over the Internet Archive's netlabels / Creative Commons audio. Muify downloads
full-length MP3 tracks with provenance, licence and attribution metadata. By default only
permissive items (CC BY, BY-SA, CC0, public domain) are shown; you can opt in to NC/ND material
for personal use. Licences are uploader-supplied — verify the source page before relying on them.

## Cloud archive (optional)

Muify can connect to the built-in Muify Cloud archive service. Open **Settings → Account** and
sign in or create an account with a username and password (with confirmation) inside the app.
Google is shown but disabled while the server has no Google OAuth credentials.

- The server's artists, albums and tracks are merged into your library; on conflicts the cloud
  metadata wins, while your own files, playlists, likes and history are never removed.
- When enabled, download buttons ask the cloud archive for available audio first, and missing
  tracks try cloud audio before other sources.
- The server address is built in, and only the account session token is stored (in
  Keystore-backed app-private storage) and sent to that server as a Bearer token. There is no
  server-URL or manual API-key box.

## Torrents (off by default, opt-in)

Torrent support is installed but disabled. Enabling it in **Settings → Music sources** asks for
explicit confirmation. When enabled, Muify can:

- search public indexes: Torrents-CSV, BT4G, Knaben and The Pirate Bay (apibay);
- accept a `.torrent` file, a `.torrent` URL or a magnet link;
- select only audio files from a torrent and import them into **Local Files**.

Only use torrents for material you have the right to download. Other torrent-search entry points
are hidden while torrents are off, and smart download only searches torrents after you enable
them. Private trackers requiring accounts/API keys are not scraped or automated.

## Keyless metadata and catalog providers

| Provider | Use |
| --- | --- |
| MusicBrainz | artist/album/track metadata, genres, tags, external ids |
| Wikipedia / Wikidata | artist bios, images, disambiguation |
| Deezer | catalog search, album tracklists, cover art |
| iTunes Search | album tracklists, artwork, release metadata |
| Cover Art Archive | MusicBrainz-linked front covers |
| LRCLIB | synced and plain lyrics |

Requests go directly from your device to these public APIs. No API keys or developer proxy are
used.

## Legal policy

Muify does not integrate or automate unlicensed downloader bots, streaming-service rippers, or
DRM circumvention. Tracks without a legal source stay metadata-only until you supply audio from a
local file, a direct link, a licensed source, an opt-in torrent, or a self-hosted cloud archive
server you operate.
