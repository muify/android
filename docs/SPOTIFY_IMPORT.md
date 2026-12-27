# Spotify library import

Muify can import **metadata only** from your own Spotify data export: playlists, liked songs,
albums, artists and track information. No audio is included, no Spotify account is accessed, and
no Spotify credentials are ever requested or stored.

## In the app

Open **Add music → Import Spotify library** (or Settings → Add or import music) and select:

- a generated `muify-import-v1` JSON bundle, or
- `Playlist1.json` / `YourLibrary.json` from a Spotify account export.

Imported tracks without audio stay metadata-only and can be completed later with a local file,
direct link, Internet Archive match, or opt-in torrent.

## Optional converter (local only)

`tools/spotify_to_muify.py` converts an account export (and optionally a richer `playlists.json`
you generated yourself) into the compact `muify-import-v1` bundle. It uses only the Python 3
standard library, makes no network requests, and does not copy raw Spotify files.

```bash
python3 -I tools/spotify_to_muify.py -h
```

Typical use:

```bash
python3 -I tools/spotify_to_muify.py \
  --export-dir "spotify_backup/account_data/Spotify Account Data" \
  --out fixtures/local/spotify_demo.json
```

Options:

| Flag | Meaning |
| --- | --- |
| `--export-dir DIR` | Folder containing `Playlist1.json` and `YourLibrary.json` (or their parent). |
| `--rich-backup FILE` | Optional Spotify Web API `playlists.json` backup for covers/durations/album ids. |
| `--include-rich-extras` | Append rich playlists not present in `Playlist1.json`. |
| `--preserve-extra-metadata` | Keep optional metadata on extra-only tracks even above the size target. |
| `--out FILE` | Output bundle path. |
| `--debug-asset FILE` | Optional copy into a gitignored debug asset for local visual testing. |
| `--max-liked N` | Cap Liked Songs (default 500; `0` = unlimited). |

The converter prints aggregate counts only. It normalises playlist owners to `You`/`Spotify`
and removes owner ids, emails, hrefs and preview links. Playlist names and descriptions from your
export are kept as-is, so treat generated bundles as private.

## Keeping exports private

These paths are ignored by git:

```text
spotify_backup/
fixtures/local/
app/src/debug/assets/
```

Never commit raw Spotify exports, generated bundles, API credentials, or screenshots of a
personal library. Delete generated files when you no longer need them, and use Spotify data only
as permitted by Spotify's terms.

## Limits

- Hard import limit: 12 MB per JSON file.
- Metadata only: covers remain remote URLs; missing tracks have no audio until you supply it.
- Large libraries may hit the soft size target; the converter trims optional metadata on
  extra-only tracks first.
