package com.muify.app.provider

import com.muify.app.data.LyricsRepository
import com.muify.app.data.LyricsResult
import com.muify.app.i18n.AppStrings
import com.muify.app.model.AlbumProfile
import com.muify.app.model.ArtistProfile
import com.muify.app.model.Track
import com.muify.app.model.TrackEnrichment
import com.muify.app.source.ArchiveSearchItem
import com.muify.app.source.InternetArchiveSource

enum class ProviderKind { DISCOVERY, METADATA, LYRICS }

/**
 * Whether a provider can be used right now without additional user setup.
 * PLANNED / NEEDS_KEY / REJECTED descriptors are still listed in the Music sources UI so the
 * research decisions stay visible and honest.
 */
enum class ProviderReadiness { READY, NEEDS_KEY, PLANNED, REJECTED, UNAVAILABLE }

enum class ProviderCapability {
    AUDIO_SEARCH,
    FULL_LENGTH_AUDIO,
    TRACK_METADATA,
    ALBUM_PROFILE,
    ARTIST_PROFILE,
    COVER_ART,
    ARTIST_IMAGE,
    DISCOGRAPHY,
    GENRES,
    BIO,
    LYRICS,
    METADATA_ONLY,
    TORRENT_DOWNLOAD,
}

data class ProviderDescriptor(
    val id: String,
    val name: String,
    val kind: ProviderKind,
    val readiness: ProviderReadiness,
    val requiresKey: Boolean,
    val capabilities: Set<ProviderCapability>,
    val description: String,
    val legalNote: String,
    val homepageUrl: String? = null,
    /** Lower numbers are queried first and win field conflicts during enrichment. */
    val priority: Int = 100,
    val experimental: Boolean = false,
)

/**
 * Returns a copy of this descriptor with its user-facing name, description and legal note
 * replaced by localized copy when available, falling back to the original English strings.
 * Descriptor identity and behavior fields are left untouched.
 */
fun ProviderDescriptor.localized(strings: AppStrings): ProviderDescriptor {
    fun pick(suffix: String, original: String): String {
        val key = "provider.$id.$suffix"
        return if (strings.has(key)) strings[key] else original
    }
    return copy(
        name = pick("name", name),
        description = pick("description", description),
        legalNote = pick("legal_note", legalNote),
    )
}

data class ProviderHealth(
    val ok: Boolean,
    val message: String = "",
    val latencyMs: Long = 0L,
)

interface MuProvider {
    val descriptor: ProviderDescriptor
    suspend fun healthCheck(): ProviderHealth = ProviderHealth(ok = true)
}

/** Query passed to metadata providers. All ids are local ids so returned profiles can be applied. */
data class TrackQuery(
    val trackId: String,
    val title: String,
    val artists: List<String>,
    val albumTitle: String,
    val durationMs: Long = 0L,
    val isrc: String? = null,
    val mbid: String? = null,
)

data class AlbumQuery(
    val albumId: String,
    val title: String,
    val artistName: String,
    val year: Int? = null,
    val trackCount: Int? = null,
)

data class ArtistQuery(
    val artistId: String,
    val name: String,
    val knownAlbumTitles: List<String> = emptyList(),
    val mbidHint: String? = null,
)

/** One track in a catalog album tracklist (metadata only, never audio). */
data class CatalogTrack(
    val title: String,
    val artists: List<String> = emptyList(),
    val durationMs: Long = 0L,
    val trackNumber: Int = 0,
    val discNumber: Int = 1,
    val explicit: Boolean = false,
    val isrc: String? = null,
    val mbid: String? = null,
    val providerId: String? = null,
)

/** An album returned by catalog search or fetched with its complete tracklist. */
data class CatalogAlbum(
    val providerId: String = "",
    val providerItemId: String? = null,
    val title: String,
    val artistName: String = "",
    val year: Int? = null,
    val releaseDate: String? = null,
    val albumType: String? = null,
    val coverUrl: String? = null,
    val trackCount: Int? = null,
    val label: String? = null,
    val genres: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val mbid: String? = null,
    val sourceUrl: String? = null,
    val externalIds: Map<String, String> = emptyMap(),
    val tracks: List<CatalogTrack> = emptyList(),
    val sources: List<String> = emptyList(),
)

/** An artist returned by catalog search. */
data class CatalogArtist(
    val providerId: String = "",
    val providerItemId: String? = null,
    val name: String,
    val imageUrl: String? = null,
    val genres: List<String> = emptyList(),
    val sourceUrl: String? = null,
)

/** A track search hit with enough album context to open or materialize it. */
data class CatalogTrackHit(
    val providerId: String = "",
    val track: CatalogTrack,
    val albumTitle: String = "",
    val albumArtist: String = "",
    val albumProviderId: String? = null,
    val albumCoverUrl: String? = null,
    val year: Int? = null,
    val releaseDate: String? = null,
    val albumType: String? = null,
)

data class CatalogSearchResult(
    val tracks: List<CatalogTrackHit> = emptyList(),
    val albums: List<CatalogAlbum> = emptyList(),
    val artists: List<CatalogArtist> = emptyList(),
)

/**
 * A source of structured metadata and artwork. Implementations must be polite to their public
 * APIs (rate limiting, descriptive User-Agent, retry/backoff) and must never fetch audio.
 */
interface MetadataProvider : MuProvider {
    suspend fun enrichTrack(query: TrackQuery): TrackEnrichment? = null
    suspend fun enrichAlbum(query: AlbumQuery): AlbumProfile? = null
    suspend fun enrichArtist(query: ArtistQuery): ArtistProfile? = null

    /** Keyless catalog search for artists, albums and songs. */
    suspend fun searchCatalog(query: String, limit: Int = 8): CatalogSearchResult = CatalogSearchResult()

    /** Fetches an album's complete tracklist (using [CatalogAlbum.providerItemId] when known). */
    suspend fun fetchAlbumTracklist(album: CatalogAlbum): CatalogAlbum? = null

    /** Resolves a catalog artist to its provider identity. */
    suspend fun fetchArtistCatalog(artist: CatalogArtist): CatalogArtist? = null
}

data class DiscoveryHit(
    val providerId: String,
    val id: String,
    val title: String,
    val creator: String,
    val year: Int? = null,
    val licenseLabel: String = "",
    val coverUrl: String? = null,
    val sourceUrl: String = "",
    val extra: Map<String, String> = emptyMap(),
)

/** A provider that can find full-length music or releases available to download. */
interface DiscoveryProvider : MuProvider {
    suspend fun search(query: String, limit: Int = 20): List<DiscoveryHit>
}

interface LyricsProvider : MuProvider {
    suspend fun lyrics(track: Track): LyricsResult?
}

/** Adapter exposing the existing keyless Internet Archive client through the provider SPI. */
class InternetArchiveProvider(
    private val source: InternetArchiveSource,
) : DiscoveryProvider {
    override val descriptor: ProviderDescriptor = ProviderCatalog.INTERNET_ARCHIVE

    override suspend fun search(query: String, limit: Int): List<DiscoveryHit> =
        source.search(query, permissiveOnly = true, rows = limit.coerceIn(1, 50)).map { item ->
            item.toDiscoveryHit()
        }

    private fun ArchiveSearchItem.toDiscoveryHit(): DiscoveryHit = DiscoveryHit(
        providerId = descriptor.id,
        id = identifier,
        title = title,
        creator = creator,
        year = year,
        licenseLabel = licenseLabel,
        coverUrl = coverUrl,
        sourceUrl = pageUrl,
        extra = buildMap {
            put("licenseUrl", licenseUrl.orEmpty())
            put("downloads", downloads.toString())
        },
    )
}

/** Adapter exposing lrclib through the provider SPI. */
class LyricsProviderAdapter(
    private val repository: LyricsRepository,
) : LyricsProvider {
    override val descriptor: ProviderDescriptor = ProviderCatalog.LRCLIB

    override suspend fun lyrics(track: Track): LyricsResult? = repository.fetch(track)
}

/**
 * The catalog of every source investigated for Muify. Active providers may
 * override a descriptor (for example MusicBrainz), while planned/rejected sources stay listed
 * with their honest readiness so the Sources screen reflects the research.
 */
object ProviderCatalog {
    val INTERNET_ARCHIVE = ProviderDescriptor(
        id = "internet_archive",
        name = "Internet Archive",
        kind = ProviderKind.DISCOVERY,
        readiness = ProviderReadiness.READY,
        requiresKey = false,
        capabilities = setOf(ProviderCapability.AUDIO_SEARCH, ProviderCapability.FULL_LENGTH_AUDIO, ProviderCapability.COVER_ART),
        description = "Creative Commons and public-domain netlabel releases. Keyless, full-length MP3 downloads.",
        legalNote = "Licences are supplied by uploaders. Muify requires an explicit CC/PD licence URL, filters NC/ND by default, and stores attribution with every download.",
        homepageUrl = "https://archive.org/details/netlabels",
        priority = 10,
    )

    val TORRENT = ProviderDescriptor(
        id = "torrent",
        name = "BitTorrent search & downloads",
        kind = ProviderKind.DISCOVERY,
        readiness = ProviderReadiness.READY,
        requiresKey = false,
        capabilities = setOf(ProviderCapability.AUDIO_SEARCH, ProviderCapability.FULL_LENGTH_AUDIO, ProviderCapability.TORRENT_DOWNLOAD),
        description = "Search public music torrent indexes (Torrents-CSV, BT4G, Knaben and The Pirate Bay) with Hi-Res and lossless releases ranked first, or add any .torrent file, URL or magnet link. Only audio files are downloaded and imported into Local Files.",
        legalNote = "Muify does not host or index torrents itself; searches go to third-party public indexes when you ask. Results come from DHT/torrent indexes and may include material you cannot lawfully download in your jurisdiction — download and share responsibly.",
        homepageUrl = "https://archive.org",
        priority = 15,
    )

    val TORRENTS_CSV = ProviderDescriptor(
        id = "torrents_csv",
        name = "Torrents-CSV",
        kind = ProviderKind.DISCOVERY,
        readiness = ProviderReadiness.READY,
        requiresKey = false,
        capabilities = setOf(ProviderCapability.AUDIO_SEARCH, ProviderCapability.TORRENT_DOWNLOAD),
        description = "Open torrent search index with JSON results, seeder/leecher counts and release names that make FLAC, 24-bit and hi-res editions easy to spot.",
        legalNote = "Public DHT index queried on demand; Muify sends only your search text and constructs magnet links from returned info hashes.",
        homepageUrl = "https://torrents-csv.com",
        priority = 16,
    )

    val BT4G = ProviderDescriptor(
        id = "bt4g",
        name = "BT4G",
        kind = ProviderKind.DISCOVERY,
        readiness = ProviderReadiness.READY,
        requiresKey = false,
        capabilities = setOf(ProviderCapability.AUDIO_SEARCH, ProviderCapability.TORRENT_DOWNLOAD),
        description = "DHT-based torrent search with RSS results, magnet links and size/category metadata. Merged with Torrents-CSV in the quality-ranked music search.",
        legalNote = "Public DHT index queried on demand; results are third-party listings and Muify doesn't host any files.",
        homepageUrl = "https://bt4gprx.com",
        priority = 17,
    )

    val KNABEN = ProviderDescriptor(
        id = "knaben",
        name = "Knaben",
        kind = ProviderKind.DISCOVERY,
        readiness = ProviderReadiness.READY,
        requiresKey = false,
        capabilities = setOf(ProviderCapability.AUDIO_SEARCH, ProviderCapability.TORRENT_DOWNLOAD),
        description = "Meta-search across several public trackers with magnet links, seeder counts and Audio/Lossless categories. Merged into Muify's quality-ranked music search.",
        legalNote = "Public meta-search queried on demand; results are third-party listings and Muify doesn't host any files.",
        homepageUrl = "https://knaben.org",
        priority = 18,
    )

    val PIRATE_BAY = ProviderDescriptor(
        id = "thepiratebay",
        name = "The Pirate Bay (apibay)",
        kind = ProviderKind.DISCOVERY,
        readiness = ProviderReadiness.READY,
        requiresKey = false,
        capabilities = setOf(ProviderCapability.AUDIO_SEARCH, ProviderCapability.TORRENT_DOWNLOAD),
        description = "Keyless apibay.org JSON API queried in the Audio category, with seeder/leecher counts and info hashes. Merged into the quality-ranked music search.",
        legalNote = "Public tracker API queried on demand; results are third-party listings and Muify doesn't host any files.",
        homepageUrl = "https://thepiratebay.org",
        priority = 19,
    )

    val REDACTED = ProviderDescriptor(
        id = "redacted",
        name = "Redacted (RED)",
        kind = ProviderKind.DISCOVERY,
        readiness = ProviderReadiness.NEEDS_KEY,
        requiresKey = true,
        capabilities = setOf(ProviderCapability.AUDIO_SEARCH, ProviderCapability.FULL_LENGTH_AUDIO, ProviderCapability.TORRENT_DOWNLOAD),
        description = "Invite-only lossless music tracker known for FLAC, 24-bit, vinyl and WEB releases with strict curation. Requires your own account and API access (Gazelle).",
        legalNote = "Private tracker: Muify does not bypass invites, login or ratio rules. Not queried automatically in this build; an optional Gazelle API adapter using your own credentials is planned.",
        homepageUrl = "https://redacted.sh",
        priority = 12,
    )

    val ORPHEUS = ProviderDescriptor(
        id = "orpheus",
        name = "Orpheus (OPS)",
        kind = ProviderKind.DISCOVERY,
        readiness = ProviderReadiness.NEEDS_KEY,
        requiresKey = true,
        capabilities = setOf(ProviderCapability.AUDIO_SEARCH, ProviderCapability.FULL_LENGTH_AUDIO, ProviderCapability.TORRENT_DOWNLOAD),
        description = "Invite-only Gazelle-based music tracker with a large lossless catalogue and strong FLAC/24-bit selection. Requires your own account and API access.",
        legalNote = "Private tracker: Muify does not bypass invites, login or ratio rules. Not queried automatically in this build; an optional Gazelle API adapter using your own credentials is planned.",
        homepageUrl = "https://orpheus.network",
        priority = 13,
    )

    val RUTRACKER = ProviderDescriptor(
        id = "rutracker",
        name = "RuTracker",
        kind = ProviderKind.DISCOVERY,
        readiness = ProviderReadiness.PLANNED,
        requiresKey = true,
        capabilities = setOf(ProviderCapability.AUDIO_SEARCH, ProviderCapability.FULL_LENGTH_AUDIO),
        description = "Very large lossless and MP3 music catalogue with magnet links and forum-style releases. Requires account login and captcha; no public API.",
        legalNote = "Not integrated: automated login/captcha is brittle and against the site's terms. Private account access would need an explicit user-driven flow.",
        homepageUrl = "https://rutracker.org",
        priority = 14,
    )

    val MUSICBRAINZ = ProviderDescriptor(
        id = "musicbrainz",
        name = "MusicBrainz",
        kind = ProviderKind.METADATA,
        readiness = ProviderReadiness.READY,
        requiresKey = false,
        capabilities = setOf(
            ProviderCapability.TRACK_METADATA, ProviderCapability.ALBUM_PROFILE, ProviderCapability.ARTIST_PROFILE,
            ProviderCapability.DISCOGRAPHY, ProviderCapability.GENRES, ProviderCapability.BIO, ProviderCapability.COVER_ART,
        ),
        description = "Open music encyclopedia: canonical recordings, release groups, artists, genres, MBIDs and ISRCs.",
        legalNote = "Core data is CC0; API usage requires a descriptive User-Agent and at most 1 request per second.",
        homepageUrl = "https://musicbrainz.org",
        priority = 10,
    )

    val COVER_ART_ARCHIVE = ProviderDescriptor(
        id = "cover_art_archive",
        name = "Cover Art Archive",
        kind = ProviderKind.METADATA,
        readiness = ProviderReadiness.READY,
        requiresKey = false,
        capabilities = setOf(ProviderCapability.COVER_ART),
        description = "Front covers for MusicBrainz release groups.",
        legalNote = "Artwork remains the property of its owners and is cached locally only to display the user's own library.",
        homepageUrl = "https://coverartarchive.org",
        priority = 12,
    )

    val WIKIPEDIA = ProviderDescriptor(
        id = "wikipedia",
        name = "Wikipedia / Wikimedia",
        kind = ProviderKind.METADATA,
        readiness = ProviderReadiness.READY,
        requiresKey = false,
        capabilities = setOf(ProviderCapability.ARTIST_PROFILE, ProviderCapability.BIO, ProviderCapability.ARTIST_IMAGE),
        description = "Artist biographies and lead images from Wikipedia/Wikimedia Commons.",
        legalNote = "Text is CC BY-SA; images carry their own licences and attribution requirements. Muify stores the source URL on the profile.",
        homepageUrl = "https://www.wikipedia.org",
        priority = 20,
    )

    val DEEZER_METADATA = ProviderDescriptor(
        id = "deezer_metadata",
        name = "Deezer (metadata only)",
        kind = ProviderKind.METADATA,
        readiness = ProviderReadiness.READY,
        requiresKey = false,
        capabilities = setOf(ProviderCapability.TRACK_METADATA, ProviderCapability.ALBUM_PROFILE, ProviderCapability.ARTIST_PROFILE, ProviderCapability.COVER_ART, ProviderCapability.ARTIST_IMAGE, ProviderCapability.GENRES),
        description = "Album, artist and track metadata plus artwork. Used only to fill missing library fields.",
        legalNote = "Metadata/artwork lookups only. Deezer audio previews and full tracks are never downloaded; no separate music database is distributed.",
        homepageUrl = "https://developers.deezer.com/api",
        priority = 30,
    )

    val ITUNES_METADATA = ProviderDescriptor(
        id = "itunes_metadata",
        name = "iTunes Search (metadata only)",
        kind = ProviderKind.METADATA,
        readiness = ProviderReadiness.READY,
        requiresKey = false,
        capabilities = setOf(ProviderCapability.TRACK_METADATA, ProviderCapability.ALBUM_PROFILE, ProviderCapability.ARTIST_PROFILE, ProviderCapability.COVER_ART, ProviderCapability.GENRES),
        description = "Fallback catalogue metadata and high-resolution artwork for missing fields.",
        legalNote = "Metadata/artwork only; previews and audio are never downloaded. Requests are paced conservatively.",
        homepageUrl = "https://performance-partners.apple.com/search-api",
        priority = 40,
    )

    val LRCLIB = ProviderDescriptor(
        id = "lrclib",
        name = "LRCLIB",
        kind = ProviderKind.LYRICS,
        readiness = ProviderReadiness.READY,
        requiresKey = false,
        capabilities = setOf(ProviderCapability.LYRICS),
        description = "Keyless community lyrics database with synced LRC and plain lyrics.",
        legalNote = "Only track title, artist, album and duration are sent. Lyrics are shown to the user for personal playback and not redistributed.",
        homepageUrl = "https://lrclib.net",
        priority = 10,
    )

    val WIKIMEDIA_COMMONS = ProviderDescriptor(
        id = "wikimedia_commons",
        name = "Wikimedia Commons audio",
        kind = ProviderKind.DISCOVERY,
        readiness = ProviderReadiness.PLANNED,
        requiresKey = false,
        capabilities = setOf(ProviderCapability.AUDIO_SEARCH, ProviderCapability.FULL_LENGTH_AUDIO),
        description = "Keyless full-length Ogg/FLAC/WAV/MP3 recordings.",
        legalNote = "Per-file licence metadata; needs careful attribution and search retry handling before enabling.",
        homepageUrl = "https://commons.wikimedia.org/wiki/Category:Audio_files",
        priority = 20,
    )

    val OPENVERSE = ProviderDescriptor(
        id = "openverse",
        name = "Openverse Audio",
        kind = ProviderKind.DISCOVERY,
        readiness = ProviderReadiness.NEEDS_KEY,
        requiresKey = true,
        capabilities = setOf(ProviderCapability.AUDIO_SEARCH, ProviderCapability.FULL_LENGTH_AUDIO),
        description = "Aggregated CC audio (Jamendo, Wikimedia, Freesound). Anonymous quota is only ~10 searches/day.",
        legalNote = "Production use needs a free OAuth client and a backend proxy; client secrets must never ship in the APK.",
        homepageUrl = "https://api.openverse.org/v1/audio/",
        priority = 30,
    )

    val JAMENDO = ProviderDescriptor(
        id = "jamendo",
        name = "Jamendo",
        kind = ProviderKind.DISCOVERY,
        readiness = ProviderReadiness.NEEDS_KEY,
        requiresKey = true,
        capabilities = setOf(ProviderCapability.AUDIO_SEARCH, ProviderCapability.FULL_LENGTH_AUDIO),
        description = "Independent artist catalogue with full-length downloads when audiodownload_allowed is true.",
        legalNote = "Requires a free client_id and respect for each artist's CC licence and Jamendo terms.",
        homepageUrl = "https://developer.jamendo.com",
        priority = 40,
    )

    val INCOMPETECH = ProviderDescriptor(
        id = "incompetech",
        name = "Incompetech (Kevin MacLeod)",
        kind = ProviderKind.DISCOVERY,
        readiness = ProviderReadiness.PLANNED,
        requiresKey = false,
        capabilities = setOf(ProviderCapability.AUDIO_SEARCH, ProviderCapability.FULL_LENGTH_AUDIO),
        description = "Curated CC BY 4.0 catalogue (~1,443 tracks) via an undocumented static JSON feed.",
        legalNote = "Attribution-required CC BY 4.0; no API SLA, so it would be an optional curated adapter.",
        homepageUrl = "https://incompetech.com/music/royalty-free/",
        priority = 50,
    )

    val SPOTIFY_EXPORT = ProviderDescriptor(
        id = "spotify_export",
        name = "Your Spotify export",
        kind = ProviderKind.METADATA,
        readiness = ProviderReadiness.READY,
        requiresKey = false,
        capabilities = setOf(ProviderCapability.METADATA_ONLY, ProviderCapability.TRACK_METADATA, ProviderCapability.ALBUM_PROFILE, ProviderCapability.ARTIST_PROFILE, ProviderCapability.COVER_ART),
        description = "Playlists, Liked Songs, albums and artists you imported from your own Spotify data export.",
        legalNote = "Metadata only; no audio and no Spotify account access. Processed locally and never uploaded.",
        priority = 5,
    )

    val TELEGRAM_OWN_BOT = ProviderDescriptor(
        id = "telegram_own_bot",
        name = "Your own Telegram bot",
        kind = ProviderKind.DISCOVERY,
        readiness = ProviderReadiness.READY,
        requiresKey = true,
        capabilities = setOf(ProviderCapability.FULL_LENGTH_AUDIO),
        description = "Connect your own @BotFather bot and add it to a channel or group. Audio and music files posted after the bot joined are downloaded into Telegram Files.",
        legalNote = "Official Bot API only; your bot token stays in app-private storage and is sent only to api.telegram.org. Cloud getFile is capped at 20 MB per file. Sync only files you have the right to use; third-party downloader bots remain unsupported.",
        homepageUrl = "https://core.telegram.org/bots/api#getfile",
        priority = 80,
    )

    val TELEGRAM_THIRD_PARTY_BOTS = ProviderDescriptor(
        id = "telegram_third_party_bots",
        name = "Third-party Telegram downloader bots",
        kind = ProviderKind.DISCOVERY,
        readiness = ProviderReadiness.REJECTED,
        requiresKey = false,
        capabilities = emptySet(),
        description = "Bots such as @DeezerMusicBot and @ahangifybot. Deliberately not integrated.",
        legalNote = "No public API, brittle interactive commands, likely unauthorised copies of copyrighted music, and account/ToS risk.",
        priority = 999,
    )

    val DEAD_SOURCES = listOf(
        ProviderDescriptor(
            id = "freemusicarchive",
            name = "Free Music Archive API",
            kind = ProviderKind.DISCOVERY,
            readiness = ProviderReadiness.UNAVAILABLE,
            requiresKey = false,
            capabilities = emptySet(),
            description = "Legacy API is offline; the site no longer offers a public JSON API.",
            legalNote = "Excluded from Muify.",
            priority = 998,
        ),
        ProviderDescriptor(
            id = "ccmixter",
            name = "ccMixter API",
            kind = ProviderKind.DISCOVERY,
            readiness = ProviderReadiness.UNAVAILABLE,
            requiresKey = false,
            capabilities = emptySet(),
            description = "Legacy endpoints redirect to the homepage.",
            legalNote = "Excluded from Muify.",
            priority = 998,
        ),
        ProviderDescriptor(
            id = "pixabay_music",
            name = "Pixabay Music",
            kind = ProviderKind.DISCOVERY,
            readiness = ProviderReadiness.UNAVAILABLE,
            requiresKey = true,
            capabilities = emptySet(),
            description = "No documented music API; downloads sit behind Cloudflare.",
            legalNote = "Excluded from Muify.",
            priority = 998,
        ),
    )

    val ALL: List<ProviderDescriptor> = listOf(
        INTERNET_ARCHIVE,
        TORRENT,
        TORRENTS_CSV,
        BT4G,
        KNABEN,
        PIRATE_BAY,
        REDACTED,
        ORPHEUS,
        RUTRACKER,
        MUSICBRAINZ,
        COVER_ART_ARCHIVE,
        WIKIPEDIA,
        DEEZER_METADATA,
        ITUNES_METADATA,
        LRCLIB,
        SPOTIFY_EXPORT,
        WIKIMEDIA_COMMONS,
        OPENVERSE,
        JAMENDO,
        INCOMPETECH,
        TELEGRAM_OWN_BOT,
        TELEGRAM_THIRD_PARTY_BOTS,
    ) + DEAD_SOURCES
}
