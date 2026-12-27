#!/usr/bin/env python3
"""Build a private, local-only Muify demo fixture from a Spotify account export.

Inputs (read-only):
  * Playlist1.json and YourLibrary.json from Spotify's "Download your data" export.
  * Optional Spotify Web API playlists.json (a list, or {"playlists": [...]}) for
    richer track metadata (covers, durations, album ids, ISRCs, ...).

By default only the playlists in Playlist1.json are emitted. With
--include-rich-extras, every remaining rich-backup playlist (except the special
"Liked Songs" entry) is appended after the account playlists, including
Spotify-owned editorial playlists and other playlists not present in the
account export. Owner labels are normalised to "You" or "Spotify"; personal
owner names/ids are never written.

Output: a compact "muify-import-v1" JSON bundle understood by ImportParser.

Privacy: standard library only, no network access, and no raw Spotify files are
copied. The output keeps playlist/track metadata but never owner names, emails,
user ids, follower counts, snapshot ids, markets, hrefs, preview URLs, or links
in descriptions (cover art URLs are the only external URLs emitted).
"""

from __future__ import annotations

import argparse
import hashlib
import html
import json
import math
import os
import re
import sys
import unicodedata
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Dict, Iterable, List, Optional, Sequence, Set, Tuple
from urllib.parse import urlsplit

FORMAT = "muify-import-v1"
LIBRARY_NAME = "Spotify Library"
SOURCE_SPOTIFY = "spotify"
OWNER = "You"
SPOTIFY_OWNER = "Spotify"
ALLOWED_OWNERS = frozenset({OWNER, SPOTIFY_OWNER})
LIKED_SONGS_KEY = "likedsongs"

DESCRIPTION_LIMIT = 240
ID_HASH_HEX = 16
SOFT_TRACK_LIMIT = 3500
SOFT_BYTE_LIMIT = 4 * 1024 * 1024
MAX_IMPORT_BYTES = 12 * 1024 * 1024

# When --include-rich-extras pushes the bundle past SOFT_BYTE_LIMIT, optional
# fields are removed from extra-only tracks (never account/liked tracks,
# playlists, or tracks) in this fixed least-harmful-first order until it fits.
# Required track keys are never in this list.
EXTRA_METADATA_TRIM_ORDER = (
    "spotifyUri",
    "spotifyId",
    "coverUrl",
    "trackNumber",
    "discNumber",
    "year",
    "isrc",
    "album",
    "artists",
)

SPOTIFY_ID_RE = re.compile(r"[A-Za-z0-9]+")
SPOTIFY_TRACK_URI_RE = re.compile(r"spotify:track:([A-Za-z0-9]+)")
TRACK_ID_RE = re.compile(r"sp-[A-Za-z0-9]+")
ALBUM_ID_RE = re.compile(r"al-[A-Za-z0-9]+")
PLAYLIST_ID_RE = re.compile(r"sp-pl-[A-Za-z0-9]+(?:-[0-9]+)?")

SCRIPT_STYLE_RE = re.compile(r"(?is)<(script|style)\b[^>]*>.*?</\1\s*>")
COMMENT_RE = re.compile(r"(?s)<!--.*?-->")
HTML_TAG_RE = re.compile(r"</?[A-Za-z][^>]*>")
TRAILING_TAG_RE = re.compile(r"</?[A-Za-z][^>]*$")
DESCRIPTION_URL_RE = re.compile(r"(?i)\b(?:[a-z][a-z0-9+.-]*://|www\.)\S+")
EMAIL_RE = re.compile(r"(?i)\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}\b")
HTML_ENTITY_RE = re.compile(r"&[A-Za-z][A-Za-z0-9]+;")
WHITESPACE_RE = re.compile(r"\s+")
INVISIBLE_CHARS_RE = re.compile("[\u200b\u200c\u200d\ufeff]")
CONTROL_RE = re.compile(r"[\x00-\x08\x0b\x0c\x0e-\x1f\x7f]")

TRACK_ALLOWED_KEYS = frozenset(
    {
        "id",
        "title",
        "artists",
        "album",
        "albumId",
        "durationMs",
        "trackNumber",
        "discNumber",
        "explicit",
        "coverUrl",
        "year",
        "isrc",
        "spotifyUri",
        "spotifyId",
        "source",
    }
)
TRACK_REQUIRED_KEYS = ("id", "title", "albumId", "durationMs", "explicit", "source")

PLAYLIST_ALLOWED_KEYS = frozenset(
    {"id", "name", "description", "coverUrl", "trackIds", "pinned", "owner"}
)
PLAYLIST_REQUIRED_KEYS = ("id", "name", "description", "trackIds", "pinned", "owner")

FORBIDDEN_KEYS = frozenset(
    {
        "previewUrl",
        "preview_url",
        "available_markets",
        "markets",
        "market",
        "href",
        "external_urls",
        "external_url",
        "uri",
        "snapshot_id",
        "snapshotId",
        "added_by",
        "added_at",
        "addedAt",
        "followers",
        "owner_id",
        "ownerId",
        "display_name",
        "displayName",
        "email",
        "images",
        "popularity",
        "is_local",
        "isLocal",
        "is_playable",
        "album_type",
        "release_date_precision",
        "total_tracks",
        "collaborative",
        "public",
        "primary_color",
        "secondary_color",
        "video_thumbnail",
        "track",
        "type",
        "audioAsset",
        "coverAsset",
        "sourceUrl",
        "downloadUrl",
        "license",
        "attribution",
        "genre",
    }
)


class ToolError(Exception):
    """Expected user-facing failure (bad input, invalid output, I/O problem)."""


# ---------------------------------------------------------------------------
# Small text / id helpers
# ---------------------------------------------------------------------------


def sha1_16(payload: str) -> str:
    return hashlib.sha1(payload.encode("utf-8")).hexdigest()[:ID_HASH_HEX]


def normalize_key_text(value: Any) -> str:
    """Normalization used only for matching/fallback ids, never for display."""
    if not isinstance(value, str):
        return ""
    text = unicodedata.normalize("NFKC", value).casefold()
    text = INVISIBLE_CHARS_RE.sub("", text)
    text = WHITESPACE_RE.sub(" ", text).strip()
    return text


def normalize_playlist_name(value: Any) -> str:
    """Casefold and drop spaces/punctuation while keeping letters, digits and marks."""
    if not isinstance(value, str):
        return ""
    text = unicodedata.normalize("NFKC", value).casefold()
    return "".join(
        ch
        for ch in text
        if ch.isalnum() or unicodedata.category(ch).startswith("M")
    )


def is_liked_songs_name(value: Any) -> bool:
    """True for the special "Liked Songs" backup entry (skipped as a playlist)."""
    return normalize_playlist_name(value) == LIKED_SONGS_KEY


def sanitize_spotify_id(value: Any) -> Optional[str]:
    if not isinstance(value, str):
        return None
    text = value.strip()
    if text and SPOTIFY_ID_RE.fullmatch(text):
        return text
    return None


def track_id_from_uri(value: Any) -> Optional[str]:
    if not isinstance(value, str):
        return None
    match = SPOTIFY_TRACK_URI_RE.fullmatch(value.strip())
    return match.group(1) if match else None


def fallback_track_id(title: str, artist: str, album: str) -> str:
    payload = (
        f"{normalize_key_text(title)}|{normalize_key_text(artist)}|"
        f"{normalize_key_text(album)}"
    )
    return "sp-" + sha1_16(payload)


def fallback_album_id(artist: str, album: str) -> str:
    payload = f"{normalize_key_text(artist)}|{normalize_key_text(album)}"
    return "al-" + sha1_16(payload)


def playlist_hash_id(name: str) -> str:
    payload = normalize_playlist_name(name) or normalize_key_text(name) or "untitled playlist"
    return "sp-pl-" + sha1_16(payload)


def str_or_empty(value: Any) -> str:
    return value if isinstance(value, str) else ""


def to_int(value: Any) -> Optional[int]:
    if isinstance(value, bool):
        return None
    if isinstance(value, int):
        return value
    if isinstance(value, float):
        return int(value) if math.isfinite(value) else None
    if isinstance(value, str):
        text = value.strip()
        if re.fullmatch(r"-?[0-9]+", text):
            try:
                return int(text)
            except ValueError:
                return None
    return None


def sanitize_description(value: Any) -> str:
    """HTML tags -> spaces, unescape entities, strip links/emails, collapse, truncate."""
    if not isinstance(value, str) or not value:
        return ""
    text = SCRIPT_STYLE_RE.sub(" ", value)
    text = COMMENT_RE.sub(" ", text)
    text = HTML_TAG_RE.sub(" ", text)
    text = html.unescape(html.unescape(text))
    text = HTML_TAG_RE.sub(" ", text)
    text = TRAILING_TAG_RE.sub(" ", text)
    text = DESCRIPTION_URL_RE.sub(" ", text)
    text = EMAIL_RE.sub(" ", text)
    text = INVISIBLE_CHARS_RE.sub("", text)
    text = CONTROL_RE.sub(" ", text)
    text = WHITESPACE_RE.sub(" ", text).strip()
    if len(text) > DESCRIPTION_LIMIT:
        text = text[:DESCRIPTION_LIMIT].rstrip()
    return text


def redact_owner_terms(text: str, terms: Sequence[str]) -> str:
    """Replace owner display names/emails that appear in public description text.

    Applied after sanitize_description so links/HTML/emails are already gone.
    Owner display names and emails are never copied as metadata; this also keeps
    collaborators/curators named inside rich-backup descriptions out of the
    generated fixture. Short/common platform names are filtered by the caller.
    """
    if not text or not terms:
        return text
    for term in terms:
        pattern = re.compile(
            r"(?<!\w)" + re.escape(term) + r"(?!\w)", re.IGNORECASE
        )
        text = pattern.sub("[redacted]", text)
    return text[:DESCRIPTION_LIMIT].rstrip()


def normalize_cover_url(value: Any) -> Optional[str]:
    if not isinstance(value, str):
        return None
    text = value.strip()
    if not text or any(ch.isspace() or ord(ch) < 32 for ch in text):
        return None
    if "://" not in text:
        return None
    try:
        parts = urlsplit(text)
    except ValueError:
        return None
    if parts.scheme.lower() not in ("http", "https"):
        return None
    if not parts.netloc:
        return None
    try:
        hostname = parts.hostname
    except ValueError:
        return None
    if not hostname or parts.username is not None or parts.password is not None:
        return None
    rest = text.split("://", 1)[1]
    return "https://" + rest


def _is_valid_https_url(value: Any) -> bool:
    if not isinstance(value, str) or not value.startswith("https://"):
        return False
    if any(ch.isspace() or ord(ch) < 32 for ch in value):
        return False
    try:
        parts = urlsplit(value)
        hostname = parts.hostname
    except ValueError:
        return False
    return (
        parts.scheme == "https"
        and bool(parts.netloc)
        and bool(hostname)
        and parts.username is None
        and parts.password is None
    )


def best_image_url(images: Any) -> Optional[str]:
    if not isinstance(images, list):
        return None
    best_url: Optional[str] = None
    best_score: Tuple[int, int] = (-1, -1)
    for image in images:
        if not isinstance(image, dict):
            continue
        url = normalize_cover_url(image.get("url"))
        if url is None:
            continue
        width = to_int(image.get("width")) or 0
        height = to_int(image.get("height")) or 0
        if width < 0:
            width = 0
        if height < 0:
            height = 0
        score = (width, height)
        if score > best_score:
            best_score = score
            best_url = url
    return best_url


# ---------------------------------------------------------------------------
# Rich Spotify Web API backup
# ---------------------------------------------------------------------------


@dataclass(frozen=True)
class RichTrack:
    spotify_id: Optional[str]
    title: str
    artists: Tuple[str, ...]
    album: str
    album_id: Optional[str]
    duration_ms: int
    track_number: Optional[int]
    disc_number: Optional[int]
    explicit: bool
    cover_url: Optional[str]
    year: Optional[int]
    isrc: Optional[str]


@dataclass
class RichPlaylist:
    index: int
    name: str
    spotify_id: Optional[str]
    description: str
    cover_url: Optional[str]
    track_ids: Set[str]
    owner_is_spotify: bool = False
    ordered_tracks: Tuple[RichTrack, ...] = ()


def _extract_artist_names(value: Any) -> Tuple[str, ...]:
    names: List[str] = []
    if isinstance(value, list):
        for item in value:
            raw_name: Any = None
            if isinstance(item, dict):
                raw_name = item.get("name")
            elif isinstance(item, str):
                raw_name = item
            if isinstance(raw_name, str) and raw_name.strip():
                names.append(raw_name)
    return tuple(names)


def parse_rich_track(obj: Any) -> Optional[RichTrack]:
    if not isinstance(obj, dict):
        return None

    title = str_or_empty(obj.get("name"))
    artists = _extract_artist_names(obj.get("artists"))
    album_obj = obj.get("album") if isinstance(obj.get("album"), dict) else {}
    album = str_or_empty(album_obj.get("name"))
    album_id = sanitize_spotify_id(album_obj.get("id"))

    uri_track_id = track_id_from_uri(obj.get("uri"))
    spotify_id = sanitize_spotify_id(obj.get("id")) or uri_track_id
    if not spotify_id and not title.strip() and not artists and not album.strip():
        return None

    duration = to_int(obj.get("duration_ms"))
    duration_ms = duration if duration is not None and duration >= 0 else 0
    track_number = to_int(obj.get("track_number"))
    if track_number is not None and track_number <= 0:
        track_number = None
    disc_number = to_int(obj.get("disc_number"))
    if disc_number is not None and disc_number <= 0:
        disc_number = None

    year: Optional[int] = None
    release_date = album_obj.get("release_date")
    if isinstance(release_date, int) and not isinstance(release_date, bool):
        release_date = str(release_date)
    if isinstance(release_date, str):
        match = re.match(r"([0-9]{4})", release_date.strip())
        if match:
            parsed_year = int(match.group(1))
            if 0 < parsed_year <= 9999:
                year = parsed_year

    isrc: Optional[str] = None
    external_ids = obj.get("external_ids")
    if isinstance(external_ids, dict):
        raw_isrc = external_ids.get("isrc")
        if isinstance(raw_isrc, str):
            candidate = raw_isrc.strip()
            if (
                candidate
                and len(candidate) <= 64
                and all(not ch.isspace() and ord(ch) >= 32 for ch in candidate)
            ):
                isrc = candidate

    return RichTrack(
        spotify_id=spotify_id,
        title=title,
        artists=artists,
        album=album,
        album_id=album_id,
        duration_ms=duration_ms,
        track_number=track_number,
        disc_number=disc_number,
        explicit=obj.get("explicit") is True,
        cover_url=best_image_url(album_obj.get("images")),
        year=year,
        isrc=isrc,
    )


def parse_rich_entry(entry: Any) -> Optional[RichTrack]:
    if not isinstance(entry, dict):
        return None
    track = entry.get("track")
    if isinstance(track, dict):
        return parse_rich_track(track)
    # Defensive: tolerate a backup that stores bare track objects instead of
    # {added_at, track} wrappers.
    if track is None and any(k in entry for k in ("name", "album", "artists", "uri", "id")):
        if "added_at" not in entry:
            return parse_rich_track(entry)
    return None


def rich_lookup_keys(title: str, artists: Sequence[str], album: str) -> List[Tuple[str, str, str]]:
    title_key = normalize_key_text(title)
    if not title_key:
        return []
    album_key = normalize_key_text(album)
    names: List[str] = []
    for artist in artists:
        name_key = normalize_key_text(artist)
        if name_key and name_key not in names:
            names.append(name_key)

    variants: List[str] = []

    def add(value: str) -> None:
        if value and value not in variants:
            variants.append(value)

    for name_key in names:
        add(name_key)
    if names:
        for sep in (", ", " & ", " / ", "; ", " feat. ", " ft. "):
            add(sep.join(names))
        add("".join(names))
    if not variants:
        add("")

    keys: List[Tuple[str, str, str]] = []
    seen: Set[Tuple[str, str, str]] = set()
    for variant in variants:
        key = (title_key, variant, album_key)
        if key not in seen:
            seen.add(key)
            keys.append(key)
    return keys


def export_lookup_keys(title: str, artist: str, album: str) -> List[Tuple[str, str, str]]:
    title_key = normalize_key_text(title)
    if not title_key:
        return []
    album_key = normalize_key_text(album)
    raw_artist = normalize_key_text(artist)

    variants: List[str] = []

    def add(value: str) -> None:
        value = value.strip()
        if value and value not in variants:
            variants.append(value)

    add(raw_artist)
    if raw_artist:
        for part in re.split(
            r"\s*(?:,|;|/|&|\+|\bfeat\.?\b|\bft\.?\b)\s*", raw_artist
        ):
            add(part)
    if not variants:
        add("")

    keys: List[Tuple[str, str, str]] = []
    seen: Set[Tuple[str, str, str]] = set()
    for variant in variants:
        key = (title_key, variant, album_key)
        if key not in seen:
            seen.add(key)
            keys.append(key)
    return keys


def _same_rich_track(left: RichTrack, right: RichTrack) -> bool:
    if left.spotify_id is not None and right.spotify_id is not None:
        return left.spotify_id == right.spotify_id
    return left == right


def _register_rich_track(
    track: RichTrack,
    rich_by_id: Dict[str, RichTrack],
    rich_by_key: Dict[Tuple[str, str, str], RichTrack],
    ambiguous_keys: Set[Tuple[str, str, str]],
) -> None:
    if track.spotify_id is not None:
        rich_by_id.setdefault(track.spotify_id, track)
    for key in rich_lookup_keys(track.title, track.artists, track.album):
        if key in ambiguous_keys:
            continue
        existing = rich_by_key.get(key)
        if existing is None:
            rich_by_key[key] = track
        elif not _same_rich_track(existing, track):
            ambiguous_keys.add(key)
            rich_by_key.pop(key, None)


def load_rich_backup(
    path: Path,
) -> Tuple[List[RichPlaylist], Dict[str, RichTrack], Dict[Tuple[str, str, str], RichTrack]]:
    root = load_json_file(path, "Rich backup")
    if isinstance(root, dict):
        raw_playlists = root.get("playlists")
    elif isinstance(root, list):
        raw_playlists = root
    else:
        raw_playlists = None
    if not isinstance(raw_playlists, list):
        raise ToolError(
            "Rich backup does not look like playlists.json: expected a list or an "
            "object with a 'playlists' list."
        )

    rich_playlists: List[RichPlaylist] = []
    rich_by_id: Dict[str, RichTrack] = {}
    rich_by_key: Dict[Tuple[str, str, str], RichTrack] = {}
    ambiguous_keys: Set[Tuple[str, str, str]] = set()
    owner_terms: List[str] = []
    owner_terms_seen: Set[str] = set()

    def add_owner_term(value: Any) -> None:
        if not isinstance(value, str):
            return
        term = value.strip()
        key = term.casefold()
        if (
            len(term) < 3
            or key == "spotify"
            or key in owner_terms_seen
        ):
            return
        owner_terms_seen.add(key)
        owner_terms.append(term)

    for index, raw in enumerate(raw_playlists):
        if not isinstance(raw, dict):
            continue
        name = str_or_empty(raw.get("name"))
        spotify_id = sanitize_spotify_id(raw.get("id"))
        description = sanitize_description(raw.get("description"))
        cover_url = best_image_url(raw.get("images"))
        raw_owner = raw.get("owner")
        raw_owner_id = raw_owner.get("id") if isinstance(raw_owner, dict) else None
        owner_is_spotify = (
            isinstance(raw_owner_id, str)
            and raw_owner_id.strip().lower() == "spotify"
        )
        if isinstance(raw_owner, dict):
            add_owner_term(raw_owner.get("display_name"))
            add_owner_term(raw_owner.get("displayName"))
            add_owner_term(raw_owner.get("email"))
        track_ids: Set[str] = set()
        ordered_tracks: List[RichTrack] = []
        raw_tracks = raw.get("tracks")
        if isinstance(raw_tracks, list):
            for entry in raw_tracks:
                rich_track = parse_rich_entry(entry)
                if rich_track is None:
                    continue
                ordered_tracks.append(rich_track)
                if rich_track.spotify_id is not None:
                    track_ids.add(rich_track.spotify_id)
                _register_rich_track(rich_track, rich_by_id, rich_by_key, ambiguous_keys)
        rich_playlists.append(
            RichPlaylist(
                index=index,
                name=name,
                spotify_id=spotify_id,
                description=description,
                cover_url=cover_url,
                track_ids=track_ids,
                owner_is_spotify=owner_is_spotify,
                ordered_tracks=tuple(ordered_tracks),
            )
        )

    if owner_terms:
        ordered_terms = sorted(owner_terms, key=len, reverse=True)
        for rich_playlist in rich_playlists:
            if rich_playlist.description:
                rich_playlist.description = redact_owner_terms(
                    rich_playlist.description, ordered_terms
                )

    return rich_playlists, rich_by_id, rich_by_key


def lookup_rich_fallback(
    title: str,
    artist: str,
    album: str,
    rich_by_key: Dict[Tuple[str, str, str], RichTrack],
) -> Optional[RichTrack]:
    for key in export_lookup_keys(title, artist, album):
        track = rich_by_key.get(key)
        if track is not None:
            return track
    return None


# ---------------------------------------------------------------------------
# Account export
# ---------------------------------------------------------------------------


@dataclass(frozen=True)
class SourceTrack:
    id: str
    title: str
    artist: str
    album: str
    spotify_id: Optional[str]


def _make_source_track(title: Any, artist: Any, album: Any, uri: Any) -> Optional[SourceTrack]:
    clean_title = str_or_empty(title)
    clean_artist = str_or_empty(artist)
    clean_album = str_or_empty(album)
    parsed_id = track_id_from_uri(uri)
    if (
        parsed_id is None
        and not clean_title.strip()
        and not clean_artist.strip()
        and not clean_album.strip()
    ):
        return None
    if parsed_id is not None:
        return SourceTrack(
            id="sp-" + parsed_id,
            title=clean_title,
            artist=clean_artist,
            album=clean_album,
            spotify_id=parsed_id,
        )
    return SourceTrack(
        id=fallback_track_id(clean_title, clean_artist, clean_album),
        title=clean_title,
        artist=clean_artist,
        album=clean_album,
        spotify_id=None,
    )


def rich_to_source_track(rich: RichTrack) -> SourceTrack:
    """Convert a parsed rich-backup track into the account-export track shape.

    A valid Spotify track id always yields ``sp-<id>`` so it dedupes with the
    same track coming from Playlist1.json / YourLibrary.json; otherwise the
    same stable title|artist|album fallback hash is used.
    """
    artist = ", ".join(rich.artists)
    if rich.spotify_id is not None:
        return SourceTrack(
            id="sp-" + rich.spotify_id,
            title=rich.title,
            artist=artist,
            album=rich.album,
            spotify_id=rich.spotify_id,
        )
    return SourceTrack(
        id=fallback_track_id(rich.title, artist, rich.album),
        title=rich.title,
        artist=artist,
        album=rich.album,
        spotify_id=None,
    )


def parse_account_item(item: Any) -> Optional[SourceTrack]:
    if not isinstance(item, dict):
        return None
    track = item.get("track")
    if not isinstance(track, dict):
        return None
    return _make_source_track(
        track.get("trackName"),
        track.get("artistName"),
        track.get("albumName"),
        track.get("trackUri"),
    )


def parse_library_track(entry: Any) -> Optional[SourceTrack]:
    if not isinstance(entry, dict):
        return None
    return _make_source_track(
        entry.get("track"),
        entry.get("artist"),
        entry.get("album"),
        entry.get("uri"),
    )


def _resolve_export_file(export_dir: Path, filename: str) -> Path:
    candidates = [export_dir / filename, export_dir / "Spotify Account Data" / filename]
    for candidate in candidates:
        if candidate.is_file():
            return candidate
    raise ToolError(
        f"Could not find {filename} in --export-dir or its 'Spotify Account Data' subfolder."
    )


def load_account_export(export_dir: Path) -> Tuple[List[Any], List[Any]]:
    if not export_dir.exists() or not export_dir.is_dir():
        raise ToolError(
            "--export-dir must point to the folder with Playlist1.json and YourLibrary.json."
        )
    playlist_path = _resolve_export_file(export_dir, "Playlist1.json")
    library_path = _resolve_export_file(export_dir, "YourLibrary.json")

    playlists_root = load_json_file(playlist_path, "Playlist1.json")
    if isinstance(playlists_root, dict):
        raw_playlists = playlists_root.get("playlists")
    elif isinstance(playlists_root, list):
        raw_playlists = playlists_root
    else:
        raw_playlists = None
    if not isinstance(raw_playlists, list):
        raise ToolError("Playlist1.json does not contain a 'playlists' list.")

    library_root = load_json_file(library_path, "YourLibrary.json")
    if not isinstance(library_root, dict):
        raise ToolError("YourLibrary.json does not look like a Spotify library export.")
    raw_tracks = library_root.get("tracks")
    if not isinstance(raw_tracks, list):
        raise ToolError("YourLibrary.json does not contain a 'tracks' list.")
    return raw_playlists, raw_tracks


# ---------------------------------------------------------------------------
# Building the library
# ---------------------------------------------------------------------------


def build_library(
    raw_playlists: Sequence[Any],
    raw_liked_tracks: Sequence[Any],
    rich_playlists: Sequence[RichPlaylist],
    rich_by_id: Dict[str, RichTrack],
    rich_by_key: Dict[Tuple[str, str, str], RichTrack],
    max_liked: int,
    include_rich_extras: bool = False,
    stats: Optional[Dict[str, Any]] = None,
) -> Dict[str, Any]:
    built_tracks: Dict[str, Dict[str, Any]] = {}

    def resolve(track: SourceTrack) -> Dict[str, Any]:
        existing = built_tracks.get(track.id)
        if existing is not None:
            return existing

        rich: Optional[RichTrack] = None
        if track.spotify_id is not None:
            rich = rich_by_id.get(track.spotify_id)
        if rich is None:
            rich = lookup_rich_fallback(track.title, track.artist, track.album, rich_by_key)

        source_title = track.title if track.title.strip() else ""
        rich_title = rich.title if rich is not None and rich.title.strip() else ""
        title = source_title or rich_title or "Unknown Track"

        if rich is not None and rich.artists:
            artists = list(rich.artists)
        elif track.artist.strip():
            artists = [track.artist]
        else:
            artists = []

        rich_album = rich.album if rich is not None and rich.album.strip() else ""
        album = rich_album or (track.album if track.album.strip() else "")

        if rich is not None and rich.album_id is not None:
            album_id = "al-" + rich.album_id
        else:
            primary_artist = artists[0] if artists else track.artist
            album_id = fallback_album_id(primary_artist, album)

        duration_ms = rich.duration_ms if rich is not None else 0
        explicit = bool(rich.explicit) if rich is not None else False
        cover_url = rich.cover_url if rich is not None else None
        year = rich.year if rich is not None else None
        isrc = rich.isrc if rich is not None else None

        output: Dict[str, Any] = {"id": track.id, "title": title}
        if artists:
            output["artists"] = artists
        if album:
            output["album"] = album
        output["albumId"] = album_id
        output["durationMs"] = duration_ms
        if rich is not None and rich.track_number is not None:
            output["trackNumber"] = rich.track_number
        if rich is not None and rich.disc_number is not None:
            output["discNumber"] = rich.disc_number
        output["explicit"] = explicit
        if cover_url:
            output["coverUrl"] = cover_url
        if year is not None:
            output["year"] = year
        if isrc:
            output["isrc"] = isrc
        if track.spotify_id is not None:
            output["spotifyUri"] = "spotify:track:" + track.spotify_id
            output["spotifyId"] = track.spotify_id
        output["source"] = SOURCE_SPOTIFY

        built_tracks[track.id] = output
        return output

    # Liked Songs come from YourLibrary.json in export order; dedupe and cap
    # before resolving so capped-out liked tracks are not added needlessly.
    liked_source: List[SourceTrack] = []
    seen_liked_ids: Set[str] = set()
    for entry in raw_liked_tracks:
        parsed = parse_library_track(entry)
        if parsed is None or parsed.id in seen_liked_ids:
            continue
        seen_liked_ids.add(parsed.id)
        liked_source.append(parsed)
    if max_liked > 0:
        liked_source = liked_source[:max_liked]

    rich_by_name: Dict[str, List[RichPlaylist]] = {}
    for rich_playlist in rich_playlists:
        name_key = normalize_playlist_name(rich_playlist.name)
        if name_key:
            rich_by_name.setdefault(name_key, []).append(rich_playlist)

    used_rich_indices: Set[int] = set()
    used_playlist_ids: Set[str] = set()
    output_playlists: List[Dict[str, Any]] = []

    def allocate_playlist_id(base_playlist_id: str) -> str:
        playlist_id = base_playlist_id
        suffix = 2
        while playlist_id in used_playlist_ids:
            playlist_id = f"{base_playlist_id}-{suffix}"
            suffix += 1
        used_playlist_ids.add(playlist_id)
        return playlist_id

    for raw_playlist in raw_playlists:
        if not isinstance(raw_playlist, dict):
            continue
        raw_name = raw_playlist.get("name")
        display_name = (
            raw_name.strip()
            if isinstance(raw_name, str) and raw_name.strip()
            else "Untitled Playlist"
        )
        account_description = sanitize_description(raw_playlist.get("description"))

        source_tracks: List[SourceTrack] = []
        raw_items = raw_playlist.get("items")
        if isinstance(raw_items, list):
            for item in raw_items:
                parsed = parse_account_item(item)
                if parsed is not None:
                    source_tracks.append(parsed)

        track_ids: List[str] = []
        for source_track in source_tracks:
            resolve(source_track)
            track_ids.append(source_track.id)

        name_key = normalize_playlist_name(display_name)
        candidates: List[RichPlaylist] = []
        if name_key:
            candidates = [
                rp for rp in rich_by_name.get(name_key, []) if rp.index not in used_rich_indices
            ]

        matched: Optional[RichPlaylist] = None
        if candidates:
            account_spotify_ids = {
                st.spotify_id for st in source_tracks if st.spotify_id is not None
            }
            matched = max(
                candidates,
                key=lambda rp: (len(account_spotify_ids & rp.track_ids), -rp.index),
            )
            used_rich_indices.add(matched.index)

        if matched is not None and matched.description:
            description = matched.description
        elif account_description:
            description = account_description
        else:
            description = ""

        cover_url: Optional[str] = None
        if matched is not None and matched.cover_url:
            cover_url = matched.cover_url
        if cover_url is None:
            for track_id in track_ids:
                candidate_cover = built_tracks.get(track_id, {}).get("coverUrl")
                if candidate_cover:
                    cover_url = candidate_cover
                    break

        if matched is not None and matched.spotify_id is not None:
            base_playlist_id = "sp-pl-" + matched.spotify_id
        else:
            base_playlist_id = playlist_hash_id(display_name)

        playlist_id = allocate_playlist_id(base_playlist_id)

        output_playlist: Dict[str, Any] = {
            "id": playlist_id,
            "name": display_name,
            "description": description,
        }
        if cover_url:
            output_playlist["coverUrl"] = cover_url
        output_playlist["trackIds"] = track_ids
        output_playlist["pinned"] = False
        output_playlist["owner"] = OWNER
        output_playlists.append(output_playlist)

    liked_ids: List[str] = []
    for source_track in liked_source:
        resolve(source_track)
        liked_ids.append(source_track.id)

    base_track_ids = set(built_tracks)
    unused_rich = [
        rp for rp in rich_playlists if rp.index not in used_rich_indices
    ]
    extras_added = 0
    extras_skipped_duplicates = 0
    if include_rich_extras:
        emitted_spotify_ids: Set[str] = {
            rp.spotify_id
            for rp in rich_playlists
            if rp.index in used_rich_indices and rp.spotify_id is not None
        }
        for rp in unused_rich:
            # The special "Liked Songs" backup entry is already represented by
            # the liked list from YourLibrary.json, never as a normal playlist.
            if is_liked_songs_name(rp.name):
                continue
            if rp.spotify_id is not None:
                if rp.spotify_id in emitted_spotify_ids:
                    # Never emit the exact same Spotify playlist id twice (some
                    # backups contain duplicate copies of the same playlist).
                    extras_skipped_duplicates += 1
                    continue
                emitted_spotify_ids.add(rp.spotify_id)

            display_name = rp.name if rp.name.strip() else "Untitled Playlist"
            extra_track_ids: List[str] = []
            for rich_track in rp.ordered_tracks:
                source_track = rich_to_source_track(rich_track)
                resolve(source_track)
                extra_track_ids.append(source_track.id)

            cover_url: Optional[str] = rp.cover_url
            if cover_url is None:
                for track_id in extra_track_ids:
                    candidate_cover = built_tracks.get(track_id, {}).get("coverUrl")
                    if candidate_cover:
                        cover_url = candidate_cover
                        break

            if rp.spotify_id is not None:
                base_playlist_id = "sp-pl-" + rp.spotify_id
            else:
                base_playlist_id = playlist_hash_id(display_name)
            playlist_id = allocate_playlist_id(base_playlist_id)

            output_playlist = {
                "id": playlist_id,
                "name": display_name,
                "description": rp.description,
            }
            if cover_url:
                output_playlist["coverUrl"] = cover_url
            output_playlist["trackIds"] = extra_track_ids
            output_playlist["pinned"] = False
            output_playlist["owner"] = SPOTIFY_OWNER if rp.owner_is_spotify else OWNER
            output_playlists.append(output_playlist)
            extras_added += 1

    if stats is not None:
        stats["rich_unused"] = len(unused_rich)
        stats["rich_liked_songs_excluded"] = sum(
            1 for rp in unused_rich if is_liked_songs_name(rp.name)
        )
        stats["rich_extras"] = extras_added
        stats["rich_duplicate_ids_skipped"] = extras_skipped_duplicates
        stats["extra_only_track_ids"] = set(built_tracks) - base_track_ids

    tracks = [built_tracks[track_id] for track_id in sorted(built_tracks)]

    return {
        "format": FORMAT,
        "name": LIBRARY_NAME,
        "tracks": tracks,
        "playlists": output_playlists,
        "liked": liked_ids,
    }


# ---------------------------------------------------------------------------
# Validation and serialization
# ---------------------------------------------------------------------------


def _walk_keys(node: Any) -> Iterable[str]:
    if isinstance(node, dict):
        for key, value in node.items():
            yield key
            yield from _walk_keys(value)
    elif isinstance(node, list):
        for item in node:
            yield from _walk_keys(item)


def _description_is_clean(text: str) -> bool:
    if len(text) > DESCRIPTION_LIMIT:
        return False
    if text != WHITESPACE_RE.sub(" ", text).strip():
        return False
    if HTML_TAG_RE.search(text) or TRAILING_TAG_RE.search(text):
        return False
    if DESCRIPTION_URL_RE.search(text) or EMAIL_RE.search(text):
        return False
    if HTML_ENTITY_RE.search(text):
        return False
    if any(ord(ch) < 32 or ord(ch) == 127 for ch in text):
        return False
    return True


def validate_library(library: Dict[str, Any], max_liked: int) -> None:
    def fail(message: str) -> None:
        raise ToolError("Generated library failed validation: " + message)

    if not isinstance(library, dict):
        fail("root is not an object")
    if set(library.keys()) != {"format", "name", "tracks", "playlists", "liked"}:
        fail("root keys do not match muify-import-v1")
    if library.get("format") != FORMAT:
        fail("format string is wrong")
    if not isinstance(library.get("name"), str) or not library["name"].strip():
        fail("library name is missing")
    if not isinstance(library.get("tracks"), list):
        fail("tracks is not a list")
    if not isinstance(library.get("playlists"), list):
        fail("playlists is not a list")
    if not isinstance(library.get("liked"), list):
        fail("liked is not a list")

    track_ids: Set[str] = set()
    previous_track_id: Optional[str] = None
    for index, track in enumerate(library["tracks"]):
        if not isinstance(track, dict):
            fail(f"tracks[{index}] is not an object")
        extra = set(track) - TRACK_ALLOWED_KEYS
        if extra:
            fail(f"tracks[{index}] has unsupported keys: {', '.join(sorted(extra))}")
        for key in TRACK_REQUIRED_KEYS:
            if key not in track:
                fail(f"tracks[{index}] is missing '{key}'")

        track_id = track["id"]
        if not isinstance(track_id, str) or not TRACK_ID_RE.fullmatch(track_id):
            fail(f"tracks[{index}] has an invalid id")
        if track_id in track_ids:
            fail(f"tracks[{index}] duplicates a track id")
        if previous_track_id is not None and track_id < previous_track_id:
            fail("tracks are not sorted by id")
        previous_track_id = track_id
        track_ids.add(track_id)

        title = track["title"]
        if not isinstance(title, str) or not title.strip():
            fail(f"tracks[{index}] has an empty title")

        for key, value in track.items():
            if value is None:
                fail(f"tracks[{index}].{key} must not be null")
            if isinstance(value, str) and not value.strip():
                fail(f"tracks[{index}].{key} must not be an empty string")

        if "artists" in track:
            artists = track["artists"]
            if not isinstance(artists, list) or not artists:
                fail(f"tracks[{index}].artists must be a non-empty list")
            for artist in artists:
                if not isinstance(artist, str) or not artist.strip():
                    fail(f"tracks[{index}].artists contains an empty entry")
        if "album" in track and not isinstance(track["album"], str):
            fail(f"tracks[{index}].album must be a string")

        album_id = track["albumId"]
        if not isinstance(album_id, str) or not ALBUM_ID_RE.fullmatch(album_id):
            fail(f"tracks[{index}].albumId is invalid")

        duration_ms = track["durationMs"]
        if isinstance(duration_ms, bool) or not isinstance(duration_ms, int) or duration_ms < 0:
            fail(f"tracks[{index}].durationMs is invalid")
        for key in ("trackNumber", "discNumber"):
            if key in track:
                value = track[key]
                if isinstance(value, bool) or not isinstance(value, int) or value <= 0:
                    fail(f"tracks[{index}].{key} is invalid")
        if not isinstance(track["explicit"], bool):
            fail(f"tracks[{index}].explicit must be a boolean")
        if "coverUrl" in track and not _is_valid_https_url(track["coverUrl"]):
            fail(f"tracks[{index}].coverUrl is invalid")
        if "year" in track:
            year = track["year"]
            if isinstance(year, bool) or not isinstance(year, int) or not (0 < year <= 9999):
                fail(f"tracks[{index}].year is invalid")
        if "isrc" in track:
            isrc = track["isrc"]
            if not isinstance(isrc, str) or any(ord(ch) < 32 for ch in isrc):
                fail(f"tracks[{index}].isrc is invalid")
        if "spotifyId" in track:
            spotify_id = track["spotifyId"]
            if (
                not isinstance(spotify_id, str)
                or not SPOTIFY_ID_RE.fullmatch(spotify_id)
                or track_id != "sp-" + spotify_id
            ):
                fail(f"tracks[{index}].spotifyId does not match id")
        if "spotifyUri" in track:
            uri = track["spotifyUri"]
            match = (
                SPOTIFY_TRACK_URI_RE.fullmatch(uri) if isinstance(uri, str) else None
            )
            if match is None or track_id != "sp-" + match.group(1):
                fail(f"tracks[{index}].spotifyUri does not match id")
        if track["source"] != SOURCE_SPOTIFY:
            fail(f"tracks[{index}].source must be '{SOURCE_SPOTIFY}'")

    playlist_ids: Set[str] = set()
    referenced_track_ids: Set[str] = set()
    for index, playlist in enumerate(library["playlists"]):
        if not isinstance(playlist, dict):
            fail(f"playlists[{index}] is not an object")
        extra = set(playlist) - PLAYLIST_ALLOWED_KEYS
        if extra:
            fail(f"playlists[{index}] has unsupported keys: {', '.join(sorted(extra))}")
        for key in PLAYLIST_REQUIRED_KEYS:
            if key not in playlist:
                fail(f"playlists[{index}] is missing '{key}'")

        playlist_id = playlist["id"]
        if not isinstance(playlist_id, str) or not PLAYLIST_ID_RE.fullmatch(playlist_id):
            fail(f"playlists[{index}] has an invalid id")
        if playlist_id in playlist_ids:
            fail(f"playlists[{index}] duplicates a playlist id")
        playlist_ids.add(playlist_id)

        name = playlist["name"]
        if not isinstance(name, str) or not name.strip():
            fail(f"playlists[{index}] has an empty name")
        description = playlist["description"]
        if not isinstance(description, str) or not _description_is_clean(description):
            fail(f"playlists[{index}].description is not clean plain text")
        if not isinstance(playlist["trackIds"], list):
            fail(f"playlists[{index}].trackIds must be a list")
        for track_id in playlist["trackIds"]:
            if not isinstance(track_id, str) or track_id not in track_ids:
                fail(f"playlists[{index}].trackIds contains an unknown track id")
            referenced_track_ids.add(track_id)
        if not isinstance(playlist["pinned"], bool):
            fail(f"playlists[{index}].pinned must be a boolean")
        if playlist["owner"] not in ALLOWED_OWNERS:
            fail(f"playlists[{index}].owner must be '{OWNER}' or '{SPOTIFY_OWNER}'")
        if "coverUrl" in playlist and not _is_valid_https_url(playlist["coverUrl"]):
            fail(f"playlists[{index}].coverUrl is invalid")

    liked_seen: Set[str] = set()
    for index, track_id in enumerate(library["liked"]):
        if not isinstance(track_id, str) or track_id not in track_ids:
            fail(f"liked[{index}] is not a known track id")
        if track_id in liked_seen:
            fail(f"liked[{index}] duplicates a track id")
        liked_seen.add(track_id)
        referenced_track_ids.add(track_id)
    if max_liked > 0 and len(library["liked"]) > max_liked:
        fail("liked list exceeds --max-liked")

    orphans = track_ids - referenced_track_ids
    if orphans:
        fail(f"{len(orphans)} track(s) are not referenced by any playlist or liked list")

    for key in _walk_keys(library):
        if key in FORBIDDEN_KEYS:
            fail(f"output contains forbidden key '{key}'")


def encode_library(library: Dict[str, Any]) -> bytes:
    try:
        text = json.dumps(
            library,
            ensure_ascii=False,
            separators=(",", ":"),
            allow_nan=False,
        )
    except (TypeError, ValueError) as exc:
        raise ToolError(f"Could not serialize the library: {exc}") from exc
    try:
        round_trip = json.loads(text)
    except json.JSONDecodeError as exc:
        raise ToolError("Generated JSON failed round-trip validation.") from exc
    if round_trip != library:
        raise ToolError("Generated JSON failed round-trip validation.")
    return text.encode("utf-8")


def optimize_extra_track_metadata(
    library: Dict[str, Any],
    extra_track_ids: Set[str],
    byte_limit: int,
) -> List[str]:
    """Trim optional metadata on extra-only tracks until the bundle fits.

    Playlists and tracks are never removed and required track keys are never
    touched. Fields are dropped in EXTRA_METADATA_TRIM_ORDER (least essential
    first) and only for tracks introduced by rich extras, so account/liked
    tracks stay byte-compatible with earlier fixtures.
    """
    if not extra_track_ids or len(encode_library(library)) <= byte_limit:
        return []
    trimmed: List[str] = []
    for field in EXTRA_METADATA_TRIM_ORDER:
        if len(encode_library(library)) <= byte_limit:
            break
        removed = False
        for track in library["tracks"]:
            if track["id"] in extra_track_ids and field in track:
                del track[field]
                removed = True
        if removed:
            trimmed.append(field)
    return trimmed


# ---------------------------------------------------------------------------
# File I/O
# ---------------------------------------------------------------------------


def load_json_file(path: Path, label: str) -> Any:
    if not path.exists() or not path.is_file():
        raise ToolError(f"{label} was not found.")
    try:
        with path.open("r", encoding="utf-8-sig") as handle:
            return json.load(handle)
    except json.JSONDecodeError as exc:
        raise ToolError(
            f"{label} is not valid JSON ({exc.msg} at line {exc.lineno}, column {exc.colno})."
        ) from exc
    except UnicodeDecodeError as exc:
        raise ToolError(f"{label} is not valid UTF-8.") from exc
    except OSError as exc:
        raise ToolError(f"Could not read {label}: {exc.strerror or exc}.") from exc


def write_bytes_atomic(path: Path, data: bytes) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    temp_path = path.with_name(path.name + ".tmp")
    with temp_path.open("wb") as handle:
        handle.write(data)
        handle.flush()
        os.fsync(handle.fileno())
    os.replace(temp_path, path)


# ---------------------------------------------------------------------------
# CLI
# ---------------------------------------------------------------------------


def build_arg_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="spotify_to_muify.py",
        description=(
            "Build a private muify-import-v1 fixture from a Spotify account export "
            "(Playlist1.json + YourLibrary.json), optionally enriched with a Spotify "
            "Web API playlists.json backup. Local only: no network access, no audio."
        ),
        epilog=(
            "Run from the repository root. Treat the generated fixture as private "
            "listening data; it is listed in .gitignore and must not be committed."
        ),
    )
    parser.add_argument(
        "--export-dir",
        required=True,
        type=Path,
        metavar="DIR",
        help=(
            "Folder containing Playlist1.json and YourLibrary.json from Spotify's "
            "account data export (its 'Spotify Account Data' subfolder is also tried)."
        ),
    )
    parser.add_argument(
        "--rich-backup",
        type=Path,
        default=None,
        metavar="FILE",
        help=(
            "Optional Spotify Web API playlists.json backup (a list or "
            "{'playlists': [...]}) used to enrich tracks with covers, durations, "
            "album ids, years and ISRCs."
        ),
    )
    parser.add_argument(
        "--include-rich-extras",
        action="store_true",
        help=(
            "With --rich-backup, also append rich-backup playlists that were not "
            "matched to a Playlist1.json playlist (excluding Liked Songs and "
            "duplicate Spotify playlist ids), preserving their track order. "
            "If the result exceeds 4 MiB, optional metadata on extra-only tracks "
            "is trimmed in a fixed order (never playlists or tracks). "
            "Default: off (account export playlists only)."
        ),
    )
    parser.add_argument(
        "--preserve-extra-metadata",
        action="store_true",
        help=(
            "With --include-rich-extras, keep all optional metadata on extra-only "
            "tracks even when the bundle exceeds the 4 MiB soft target (it can "
            "still be larger while staying under the 12 MiB import limit)."
        ),
    )
    parser.add_argument(
        "--out",
        type=Path,
        default=Path("fixtures/local/spotify_demo.json"),
        metavar="FILE",
        help="Output path (default: fixtures/local/spotify_demo.json).",
    )
    parser.add_argument(
        "--debug-asset",
        type=Path,
        default=None,
        metavar="FILE",
        help=(
            "Optional second path that receives a byte-identical copy, e.g. "
            "app/src/debug/assets/spotify_local.json."
        ),
    )
    parser.add_argument(
        "--max-liked",
        type=int,
        default=500,
        metavar="N",
        help=(
            "Keep at most N Liked Songs, in YourLibrary export order "
            "(default: 500; 0 = unlimited)."
        ),
    )
    return parser


def run(args: argparse.Namespace) -> int:
    include_rich_extras = getattr(args, "include_rich_extras", False)
    preserve_extra_metadata = getattr(args, "preserve_extra_metadata", False)
    raw_playlists, raw_liked_tracks = load_account_export(args.export_dir)

    rich_playlists: List[RichPlaylist] = []
    rich_by_id: Dict[str, RichTrack] = {}
    rich_by_key: Dict[Tuple[str, str, str], RichTrack] = {}
    if args.rich_backup is not None:
        if not args.rich_backup.is_file():
            raise ToolError("--rich-backup file was not found.")
        rich_playlists, rich_by_id, rich_by_key = load_rich_backup(args.rich_backup)

    stats: Dict[str, Any] = {}
    library = build_library(
        raw_playlists,
        raw_liked_tracks,
        rich_playlists,
        rich_by_id,
        rich_by_key,
        args.max_liked,
        include_rich_extras,
        stats,
    )
    validate_library(library, args.max_liked)
    data = encode_library(library)

    trimmed_fields: List[str] = []
    if (
        include_rich_extras
        and not preserve_extra_metadata
        and len(data) > SOFT_BYTE_LIMIT
    ):
        trimmed_fields = optimize_extra_track_metadata(
            library,
            stats.get("extra_only_track_ids") or set(),
            SOFT_BYTE_LIMIT,
        )
        if trimmed_fields:
            validate_library(library, args.max_liked)
            data = encode_library(library)

    if len(data) > MAX_IMPORT_BYTES:
        raise ToolError(
            f"Generated library is {len(data)} bytes, over the app's 12 MB import "
            "limit. Re-run with a smaller --max-liked value or omit "
            "--include-rich-extras."
        )
    size_hint = (
        "lowering --max-liked or omitting --include-rich-extras"
        if include_rich_extras
        else "lowering --max-liked"
    )
    if len(library["tracks"]) > SOFT_TRACK_LIMIT:
        print(
            f"warning: {len(library['tracks'])} unique tracks exceeds the "
            f"{SOFT_TRACK_LIMIT}-track target; consider {size_hint}.",
            file=sys.stderr,
        )
    if len(data) > SOFT_BYTE_LIMIT:
        print(
            f"warning: output is {len(data)} bytes, above the "
            f"{SOFT_BYTE_LIMIT}-byte target; consider {size_hint}.",
            file=sys.stderr,
        )

    write_bytes_atomic(args.out, data)
    if args.debug_asset is not None:
        write_bytes_atomic(args.debug_asset, data)

    covered = sum(1 for playlist in library["playlists"] if "coverUrl" in playlist)
    print(
        f"playlists={len(library['playlists'])} "
        f"unique_tracks={len(library['tracks'])} "
        f"liked={len(library['liked'])} "
        f"bytes={len(data)} "
        f"playlists_with_covers={covered}"
    )
    if include_rich_extras:
        extras_line = (
            f"rich_unused={stats.get('rich_unused', 0)} "
            f"rich_liked_songs_excluded={stats.get('rich_liked_songs_excluded', 0)} "
            f"rich_extras={stats.get('rich_extras', 0)} "
            f"rich_duplicate_ids_skipped={stats.get('rich_duplicate_ids_skipped', 0)}"
        )
        if trimmed_fields:
            extras_line += " extra_fields_trimmed=" + ",".join(trimmed_fields)
        print(extras_line)
    return 0


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = build_arg_parser()
    args = parser.parse_args(argv)
    if args.max_liked < 0:
        parser.error("--max-liked must be 0 or greater")
    try:
        return run(args)
    except ToolError as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 2
    except OSError as exc:
        print(f"error: {exc.strerror or exc}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
