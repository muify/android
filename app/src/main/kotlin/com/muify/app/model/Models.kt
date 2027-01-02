package com.muify.app.model

import com.muify.app.i18n.AppLanguage
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import java.security.MessageDigest

/** Origin of a track in the local library. */
object SourceKind {
    const val SAMPLE = "sample"
    const val ARCHIVE = "archive"
    const val IMPORT = "import"
    const val DIRECT = "direct"
    const val TORRENT = "torrent"
    const val FOLDER = "folder"
    const val SPOTIFY = "spotify"
    const val TELEGRAM = "telegram"
    const val PREVIEW = "preview"
    /** Metadata-only track materialized from an open catalog (Deezer/iTunes/MusicBrainz). */
    const val CATALOG = "catalog"
    /** Track merged from (or audio downloaded from) the user's Muify Cloud archive server. */
    const val CLOUD = "cloud"
}

object MuifyIds {
    const val LIKED_PLAYLIST = "liked-songs"
    const val LOCAL_FILES_PLAYLIST = "local-files"
    const val TELEGRAM_PLAYLIST = "telegram-files"
    const val DOWNLOADS_PLAYLIST = "recently-downloaded"
    const val RECENT_PLAYS_PLAYLIST = "recent-plays"
    const val CLOUD_PLAYLIST = "cloud-archive"
}

/** Built-in Muify Cloud endpoint. */
const val DEFAULT_CLOUD_BASE_URL = "https://api.muify.ir"

const val UNKNOWN_ARTIST = "Unknown Artist"
const val UNKNOWN_ALBUM = "Unknown Album"

private const val HEX_LOWER = "0123456789abcdef"
private val sha1Digest = object : ThreadLocal<MessageDigest>() {
    override fun initialValue(): MessageDigest = MessageDigest.getInstance("SHA-1")
}

fun stableId(prefix: String, key: String): String {
    val digest = sha1Digest.get()!!
    digest.reset()
    val hash = digest.digest(key.trim().lowercase().toByteArray())
    // First 8 bytes (16 hex chars) without per-byte String.format allocations.
    val chars = CharArray(16)
    for (i in 0 until 8) {
        val value = hash[i].toInt() and 0xFF
        chars[i * 2] = HEX_LOWER[value ushr 4]
        chars[i * 2 + 1] = HEX_LOWER[value and 0x0F]
    }
    return "$prefix-${String(chars)}"
}

@Serializable
data class ArtistRef(
    val id: String,
    val name: String,
)

@Serializable
data class Track(
    val id: String,
    val title: String,
    val artists: List<ArtistRef> = emptyList(),
    val albumId: String? = null,
    val albumTitle: String = "",
    val durationMs: Long = 0L,
    val trackNumber: Int = 0,
    val discNumber: Int = 1,
    val explicit: Boolean = false,
    val coverUrl: String? = null,
    /** Path relative to filesDir, e.g. "covers/foo.jpg". */
    val localCoverPath: String? = null,
    /** Path relative to filesDir, e.g. "audio/foo.mp3". Null means metadata-only. */
    val audioPath: String? = null,
    val source: String = SourceKind.IMPORT,
    val sourceUrl: String? = null,
    /** Direct HTTPS audio URL for remote tracks, used by the download queue. */
    val downloadUrl: String? = null,
    val license: String? = null,
    val attribution: String? = null,
    val previewUrl: String? = null,
    val addedAt: Long = 0L,
    val year: Int? = null,
    val genre: String? = null,
    val isrc: String? = null,
    val spotifyId: String? = null,
    // --- Enrichment metadata (all optional, backward-compatible) ------------------------------
    /** MusicBrainz recording id. */
    val mbid: String? = null,
    val genres: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val label: String? = null,
    val releaseDate: String? = null,
    val albumType: String? = null,
    val enrichedAt: Long = 0L,
    val enrichmentSources: List<String> = emptyList(),
    val enrichmentConfidence: Float = 0f,
    // --- Muify Cloud archive link (all optional, backward-compatible) -------------------------
    /** Stable cloud track id (`tr-<16 hex>`); null for local-only tracks. */
    val cloudTrackId: String? = null,
    val cloudArtistId: String? = null,
    val cloudAlbumId: String? = null,
    /** True when the cloud server currently holds legal audio for this track. */
    val cloudAudioAvailable: Boolean = false,
    /** Cloud `updatedAt` (epoch ms) applied by the last merge. */
    val cloudUpdatedAt: Long = 0L,
    /** True when the playable audio file on this device was downloaded from Muify Cloud. */
    val cloudSource: Boolean = false,
    /** Cloud audio status from the latest manifest/status payload (`none`, `queued`, `available`, ...). */
    val cloudAudioStatus: String = "",
    /** Audio-scoped cloud revision fields from the manifest/status DTO (stream cache keys). */
    val cloudSha256: String? = null,
    val cloudSizeBytes: Long = 0L,
    val cloudDownloadedAt: Long = 0L,
    val cloudContentType: String? = null,
) {
    val artistLine: String
        get() = artists.joinToString(", ") { it.name }.ifBlank { UNKNOWN_ARTIST }

    val primaryArtist: ArtistRef?
        get() = artists.firstOrNull()

    /** Metadata exists locally, and audio was downloaded/imported. */
    val hasAudio: Boolean
        get() = !audioPath.isNullOrBlank()

    val durationLabel: String
        get() = formatDuration(this.durationMs)

    val isEnriched: Boolean
        get() = enrichedAt > 0L || mbid != null || genres.isNotEmpty()
}

@Serializable
data class Playlist(
    val id: String,
    val name: String,
    val description: String = "",
    val coverUrl: String? = null,
    val coverColors: List<Long>? = null,
    val trackIds: List<String> = emptyList(),
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val pinned: Boolean = false,
    val isLiked: Boolean = false,
    val isEditable: Boolean = true,
    val owner: String = "You",
    val source: String = "user",
)

@Serializable
data class Settings(
    /**
     * UI language code: "fa" (Persian, default) or "en" (English). Persisted in library.json so
     * the choice survives app updates; missing values from older libraries default to Persian.
     */
    val language: String = AppLanguage.DEFAULT,
    val downloadOverWifiOnly: Boolean = true,
    /** Cosmetic preference for future lossy sources: "normal", "high", "very_high". */
    val downloadQuality: String = "high",
    val gaplessPlayback: Boolean = true,
    /**
     * When true (default), uniform-format queues play at their native sample rate and bit depth
     * with no resampling, stereo fold-down or edge trimming. When false, every queue goes
     * through the normalized 48 kHz / stereo / 16-bit seamless chain.
     */
    val losslessAudio: Boolean = true,
    val normalizeVolume: Boolean = false,
    val autoplaySimilar: Boolean = false,
    /** When false, Internet Archive search only shows CC BY / BY-SA / CC0 / public-domain items. */
    val includeRestrictedLicenses: Boolean = false,
    val autoEnrichOnImport: Boolean = true,
    /**
     * Torrent search and downloads stay off by default on the phone (the full torrent logic is
     * still present); turn this on in Music sources when wanted.
     */
    val torrentsEnabled: Boolean = false,
    val lastOpenedAt: Long = 0L,
    /** Opt-in on-device diagnostics logging (crashes, playback and cloud-sync events). */
    val debugLoggingEnabled: Boolean = false,
)

/** Sanitizes persisted settings: unknown language codes fall back to the default (fa). */
fun Settings.normalized(): Settings {
    val normalizedLanguage = AppLanguage.normalize(language)
    return if (normalizedLanguage == language) this else copy(language = normalizedLanguage)
}

/**
 * Applies a partial settings transform on top of [this] snapshot (copy-based, so every field not
 * touched by [transform] — including [Settings.language] — is preserved) and normalizes the
 * result. Used by Repository updates, backup restore and merge paths so partial updates never
 * clobber unrelated settings.
 */
fun Settings.patched(transform: (Settings) -> Settings): Settings = transform(this).normalized()

/** Merges two settings snapshots by keeping every field of [base] and taking only [language] from [incoming]. */
fun Settings.withLanguageFrom(incoming: Settings): Settings =
    if (incoming.language == language) this else copy(language = AppLanguage.normalize(incoming.language))

// ------------------------------------------------------------------------------------------------
// Enrichment profiles and bundles
// ------------------------------------------------------------------------------------------------

/** One track in a complete album tracklist fetched from an open catalog. */
@Serializable
data class AlbumTrackEntry(
    val title: String = "",
    val artists: List<String> = emptyList(),
    val durationMs: Long = 0L,
    val trackNumber: Int = 0,
    val discNumber: Int = 1,
    val explicit: Boolean = false,
    val isrc: String? = null,
    val mbid: String? = null,
    val providerId: String? = null,
)

/**
 * Enriched release metadata keyed by the local album id. Persisted in AppData so it survives
 * restarts and is merged into the derived [Album] model.
 */
@Serializable
data class AlbumProfile(
    val albumId: String = "",
    /** MusicBrainz release-group id. */
    val mbid: String? = null,
    val title: String? = null,
    val artistName: String? = null,
    val albumType: String? = null,
    val releaseDate: String? = null,
    val year: Int? = null,
    val genres: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val label: String? = null,
    val description: String? = null,
    val coverUrl: String? = null,
    val localCoverPath: String? = null,
    val trackCount: Int? = null,
    /** Provider-specific album ids (e.g. deezer, itunes, musicbrainz) for fast refresh. */
    val externalIds: Map<String, String> = emptyMap(),
    /** Complete tracklist from open catalogs; missing entries are materialized as metadata-only tracks. */
    val tracklist: List<AlbumTrackEntry> = emptyList(),
    val tracklistUpdatedAt: Long = 0L,
    val sourceUrls: Map<String, String> = emptyMap(),
    val sources: List<String> = emptyList(),
    val confidence: Float = 0f,
    val enrichedAt: Long = 0L,
    /** Muify Cloud album id (`al-<16 hex>`) when merged from the cloud archive. */
    val cloudAlbumId: String? = null,
    val cloudUpdatedAt: Long = 0L,
)

@Serializable
data class DiscographyRelease(
    val title: String,
    val mbid: String? = null,
    val year: Int? = null,
    val releaseDate: String? = null,
    /** Album, EP, Single, Live, Compilation or Other. */
    val albumType: String = "Album",
    val coverUrl: String? = null,
    val localCoverPath: String? = null,
    val trackCount: Int? = null,
    /** Local library album id when this release is represented in the user's library. */
    val albumId: String? = null,
)

/** Enriched artist metadata keyed by the local artist id (stableId("ar", lowercase(name))). */
@Serializable
data class ArtistProfile(
    val artistId: String = "",
    val mbid: String? = null,
    val name: String? = null,
    val sortName: String? = null,
    val disambiguation: String? = null,
    val bio: String? = null,
    val shortBio: String? = null,
    val imageUrl: String? = null,
    val localImagePath: String? = null,
    val bannerUrl: String? = null,
    val genres: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val country: String? = null,
    val area: String? = null,
    val formedYear: Int? = null,
    val disbandedYear: Int? = null,
    val members: List<String> = emptyList(),
    val fanCount: Long? = null,
    val discography: List<DiscographyRelease> = emptyList(),
    val aliases: List<String> = emptyList(),
    val sourceUrls: Map<String, String> = emptyMap(),
    val sources: List<String> = emptyList(),
    val confidence: Float = 0f,
    val enrichedAt: Long = 0L,
    /** Muify Cloud artist id (`ar-<16 hex>`) when merged from the cloud archive. */
    val cloudArtistId: String? = null,
    val cloudUpdatedAt: Long = 0L,
)

/** Partial enrichment for one track. Null fields mean "provider had no value". */
@Serializable
data class TrackEnrichment(
    val trackId: String? = null,
    val title: String? = null,
    val artists: List<String>? = null,
    val albumTitle: String? = null,
    val albumId: String? = null,
    val durationMs: Long? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val year: Int? = null,
    val releaseDate: String? = null,
    val albumType: String? = null,
    val explicit: Boolean? = null,
    val isrc: String? = null,
    val mbid: String? = null,
    val genres: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val label: String? = null,
    val coverUrl: String? = null,
    val localCoverPath: String? = null,
    val sources: List<String> = emptyList(),
    val confidence: Float = 0f,
    val enrichedAt: Long = 0L,
)

@Serializable
data class PlaylistEnrichment(
    val playlistId: String,
    val coverUrl: String? = null,
    val description: String? = null,
    val sources: List<String> = emptyList(),
    val enrichedAt: Long = 0L,
)

@Serializable
data class EnrichmentBundle(
    val schema: String = "muify-enrichment-v1",
    val generatedAt: Long = 0L,
    val trackEnrichments: List<TrackEnrichment> = emptyList(),
    val albumProfiles: List<AlbumProfile> = emptyList(),
    val artistProfiles: List<ArtistProfile> = emptyList(),
    val playlistEnrichments: List<PlaylistEnrichment> = emptyList(),
    /** dest path relative to filesDir -> asset path inside the APK (debug seed bundles). */
    val assetImages: Map<String, String> = emptyMap(),
)

@Serializable
data class SyncedFileRecord(
    val documentUri: String,
    val relativePath: String,
    val trackId: String,
    val sizeBytes: Long = 0L,
    val lastModified: Long = 0L,
    val importedAt: Long = 0L,
    /** True when the sync created the library track; false when attached to existing metadata. */
    val ownedTrack: Boolean = true,
    /** True when the sync supplied the track's audio (false for a merge into an already-playable track). */
    val ownsAudio: Boolean = true,
    /**
     * SHA-256 hex of the source audio bytes copied by the sync, used by deep content
     * verification. Null for legacy records and merges that didn't copy audio.
     */
    val contentHash: String? = null,
)

@Serializable
data class SyncedFolder(
    val id: String,
    val uri: String,
    val name: String,
    val addedAt: Long = 0L,
    val lastSyncedAt: Long = 0L,
    val lastResult: String = "",
    val files: List<SyncedFileRecord> = emptyList(),
    /**
     * Metadata fingerprint of the last complete scan (see `FolderSyncPlanner.scanFingerprint`).
     * Empty until the folder has been synced once; lets automatic checks skip unchanged folders.
     */
    val scanFingerprint: String = "",
)

/**
 * Per-chat Telegram state. [joinedAt] is the Unix second the bot joined the chat (from a
 * my_chat_member update) or the earliest message date observed when the chat was first seen.
 * Audio posted before [joinedAt] is never imported.
 */
@Serializable
data class TelegramChatState(
    val chatId: Long = 0L,
    val title: String = "",
    val type: String = "",
    val username: String = "",
    val joinedAt: Long = 0L,
    /** True when [joinedAt] came from a my_chat_member join; false for the first-seen fallback. */
    val joinedAtConfirmed: Boolean = false,
    val active: Boolean = true,
    val lastMessageDate: Long = 0L,
)

/**
 * A Telegram audio file above the active Bot API download limit, kept for a later retry (for
 * example after the user configures a local Bot API server). Unlike processed files, pending
 * files are never discarded and are retried on every sync once a local server is configured.
 */
@Serializable
data class TelegramPendingFile(
    val dedupeKey: String = "",
    val chatId: Long = 0L,
    val chatTitle: String = "",
    val chatUsername: String = "",
    val messageId: Long = 0L,
    val messageDate: Long = 0L,
    val fileId: String = "",
    val fileUniqueId: String = "",
    val fileSize: Long = 0L,
    val fileName: String = "",
    val mimeType: String = "",
    val durationSeconds: Long = 0L,
    val title: String = "",
    val performer: String = "",
    val messageLink: String = "",
    val isChannelPost: Boolean = false,
)

/**
 * Telegram bot inbox state persisted in library.json. Every field has a default so libraries
 * written before Telegram support still deserialize. [token] stays in app-private storage and
 * is only ever sent to the configured Bot API server (official cloud by default, or the local
 * server URL in [apiBaseUrl]).
 */
@Serializable
data class TelegramSyncState(
    val token: String = "",
    val botId: Long = 0L,
    val botUsername: String = "",
    /** Highest handled update_id; getUpdates requests offset = lastUpdateId + 1. */
    val lastUpdateId: Long = 0L,
    /** Keyed by chat id string (Telegram ids exceed 32-bit range). */
    val chats: Map<String, TelegramChatState> = emptyMap(),
    /** Dedupe keys (file_unique_id, or chat/message fallback), oldest first and bounded. */
    val processedFiles: List<String> = emptyList(),
    /** Bot API server base URL; empty means the official cloud API (20 MB file limit). */
    val apiBaseUrl: String = "",
    /** Files above the active download limit, kept for retry with a local Bot API server. */
    val pendingLargeFiles: List<TelegramPendingFile> = emptyList(),
    val lastSyncAt: Long = 0L,
    val lastSummary: String = "",
    val lastError: String = "",
)

/**
 * Offline copy of the cloud server's `GET /v1/stats` archive/download statistics, persisted so the
 * Cloud archive card can show completion percentages without a network request.
 */
@Serializable
data class CloudStatsSnapshot(
    val updatedAt: Long = 0L,
    val artistsTotal: Int = 0,
    val artistsMetadataDone: Int = 0,
    val artistsMetadataPending: Int = 0,
    val artistsMetadataError: Int = 0,
    val albumsTotal: Int = 0,
    val tracksTotal: Int = 0,
    val tracksWithAudio: Int = 0,
    val tracksQueued: Int = 0,
    val tracksDownloading: Int = 0,
    val tracksFailed: Int = 0,
    val tracksNeedsSource: Int = 0,
    val tracksNoAudio: Int = 0,
    val audioBytes: Long = 0L,
    val completionPercent: Double = 0.0,
    val metadataPercent: Double = 0.0,
    val jobsQueued: Int = 0,
    val jobsRunning: Int = 0,
    val jobsDone: Int = 0,
    val jobsFailed: Int = 0,
    val jobsNeedsSource: Int = 0,
) {
    /** Percentage of archive tracks whose legal audio is available on the cloud server. */
    val audioPercent: Double
        get() = if (tracksTotal > 0) (tracksWithAudio.toDouble() / tracksTotal.toDouble() * 100.0).coerceIn(0.0, 100.0) else 0.0

    val isEmpty: Boolean
        get() = updatedAt == 0L && artistsTotal == 0 && albumsTotal == 0 && tracksTotal == 0
}

/**
 * Muify Cloud archive settings and last-run state persisted in library.json. Every field has a
 * default so libraries written before cloud support still deserialize. [token] is transient:
 * it is never serialized into library.json or sync_state.json; the effective bearer token is
 * supplied at runtime by [com.muify.app.cloud.CloudTokenProvider] from AndroidKeyStore-backed
 * secure storage and is only ever sent to [baseUrl] in the Authorization header.
 */
@Serializable
data class CloudArchiveState(
    val baseUrl: String = DEFAULT_CLOUD_BASE_URL,
    @Transient
    val token: String = "",
    /**
     * Use the cloud archive for missing downloads and sync its available audio. Defaults to on:
     * once a cloud server is configured it is the app's default source. Has no effect until a
     * token is saved.
     */
    val enabled: Boolean = true,
    val lastSyncAt: Long = 0L,
    /** Server watermark (updatedAt ms) for incremental manifest pulls; 0 means a full first sync. */
    val lastCatalogSyncAt: Long = 0L,
    val lastSummary: String = "",
    val lastError: String = "",
    val lastStats: CloudStatsSnapshot = CloudStatsSnapshot(),
    /** Number of cloud-linked tracks in the local library after the last sync. */
    val cloudTracksImported: Int = 0,
    /**
     * Local track IDs whose cloud audio status is still acquiring (`queued`, ...) and must be
     * polled through `POST /v1/tracks/status`.
     */
    val pendingStatusTrackIds: List<String> = emptyList(),
    /**
     * Local track IDs the user explicitly asked to download to this device from the cloud
     * (song/album/artist download buttons). The poller downloads them once audio is available.
     */
    val pendingOfflineDownloadIds: List<String> = emptyList(),
    /**
     * Decode-only legacy field: older builds stored explicit cloud download requests here.
     * Migrated into [pendingOfflineDownloadIds] on load and persisted empty.
     */
    val pendingCloudTrackIds: List<String> = emptyList(),
) {
    /**
     * Migrates legacy [pendingCloudTrackIds] into [pendingOfflineDownloadIds] and clears the
     * legacy field. Idempotent: already-migrated state returns itself unchanged.
     */
    fun migrated(): CloudArchiveState {
        if (pendingCloudTrackIds.isEmpty()) return this
        val capacity = pendingOfflineDownloadIds.size + pendingCloudTrackIds.size
        val merged = ArrayList<String>(capacity)
        val seen = HashSet<String>(capacity)
        for (raw in pendingOfflineDownloadIds) {
            val id = raw.trim()
            if (id.isNotEmpty() && seen.add(id)) merged += id
        }
        for (raw in pendingCloudTrackIds) {
            val id = raw.trim()
            if (id.isNotEmpty() && seen.add(id)) merged += id
        }
        return copy(pendingOfflineDownloadIds = merged, pendingCloudTrackIds = emptyList())
    }
}

@Serializable
data class AppData(
    val version: Int = 1,
    val tracks: List<Track> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val recentSearches: List<String> = emptyList(),
    val recentTrackIds: List<String> = emptyList(),
    val settings: Settings = Settings(),
    val seeded: Boolean = false,
    val artistProfiles: Map<String, ArtistProfile> = emptyMap(),
    val albumProfiles: Map<String, AlbumProfile> = emptyMap(),
    /** One-time canonical album-id migration marker (see AlbumIdentityMigration). */
    val albumIdentityVersion: Int = 0,
    val syncedFolders: List<SyncedFolder> = emptyList(),
    val telegram: TelegramSyncState = TelegramSyncState(),
    val cloud: CloudArchiveState = CloudArchiveState(),
) {
    val likedPlaylist: Playlist?
        get() = playlists.firstOrNull { it.isLiked || it.id == MuifyIds.LIKED_PLAYLIST }

    val likedTrackIds: Set<String>
        get() {
            val ids = likedPlaylist?.trackIds ?: return emptySet()
            return AppDataDerivedCache.likedTrackIds(ids)
        }

    val playlistsSorted: List<Playlist>
        get() = AppDataDerivedCache.playlistsSorted(playlists) {
            playlists.sortedWith(
                compareByDescending<Playlist> { it.pinned }
                    .thenByDescending { it.isLiked }
                    .thenByDescending { it.updatedAt },
            )
        }

    // Track lookup is on the hot path for every row, playable check and playlist render.
    // Derived caches are keyed by the identity of the immutable lists/maps they read, so a
    // copy() that only changes sync state/settings reuses the existing indexes instead of
    // rebuilding O(N) maps on the next main-thread lookup.
    fun track(id: String): Track? = AppDataDerivedCache.tracksById(tracks)[id]

    fun tracksFor(playlist: Playlist): List<Track> {
        val byId = AppDataDerivedCache.tracksById(tracks)
        return playlist.trackIds.mapNotNull { byId[it] }
    }

    fun albumsForArtist(artistId: String): List<Album> =
        AppDataDerivedCache.albumsByArtistId(albums)[artistId].orEmpty()

    fun artistProfile(artistId: String): ArtistProfile? = artistProfiles[artistId]

    fun artistProfileByName(name: String): ArtistProfile? =
        artistProfiles.values.firstOrNull { profile ->
            profile.name.equals(name, ignoreCase = true) ||
                profile.aliases.any { it.equals(name, ignoreCase = true) }
        } ?: artistProfiles[stableId("ar", name.lowercase())]

    fun albumProfile(albumId: String): AlbumProfile? = albumProfiles[albumId]

    // Derived collections are expensive with large imported libraries (10k+ tracks). They are
    // computed once per distinct tracks/profiles identity and reused across AppData copies that
    // do not touch those collections (for example sync metadata or settings updates).
    val albums: List<Album>
        get() = AppDataDerivedCache.albums(tracks, albumProfiles) { computeAlbums() }

    val artists: List<Artist>
        get() = AppDataDerivedCache.artists(tracks, artistProfiles) { computeArtists() }

    private fun computeAlbums(): List<Album> {
        val grouped = tracks.groupBy { it.albumId ?: "album:${it.albumTitle.ifBlank { UNKNOWN_ALBUM }}" }
        return grouped.map { (albumId, albumTracks) ->
            val lead = albumTracks.minByOrNull { it.trackNumber.takeIf { n -> n > 0 } ?: Int.MAX_VALUE } ?: albumTracks.first()
            val profile = albumProfiles[albumId]
            val localCover = albumTracks.firstNotNullOfOrNull { it.localCoverPath }
                ?: profile?.localCoverPath?.takeIf { it.isNotBlank() }
            val remoteCover = profile?.coverUrl?.takeIf { it.isNotBlank() } ?: lead.coverUrl
            Album(
                id = albumId,
                title = lead.albumTitle.ifBlank { profile?.title?.takeIf { it.isNotBlank() } ?: UNKNOWN_ALBUM },
                artistNames = lead.artists.map { it.name }.ifEmpty { listOf(UNKNOWN_ARTIST) },
                artistIds = lead.artists.map { it.id },
                coverUrl = localCover ?: remoteCover,
                coverIsLocal = localCover != null,
                year = profile?.year ?: albumTracks.firstNotNullOfOrNull { it.year },
                trackCount = albumTracks.size,
                trackIds = albumTracks.sortedWith(compareBy<Track> { it.discNumber }.thenBy { it.trackNumber.takeIf { n -> n > 0 } ?: Int.MAX_VALUE }.thenBy { it.title }).map { it.id },
                firstAddedAt = albumTracks.maxOfOrNull { it.addedAt } ?: 0L,
                mbid = profile?.mbid,
                albumType = profile?.albumType ?: albumTracks.firstNotNullOfOrNull { it.albumType },
                releaseDate = profile?.releaseDate ?: albumTracks.firstNotNullOfOrNull { it.releaseDate },
                label = profile?.label ?: albumTracks.firstNotNullOfOrNull { it.label },
                description = profile?.description,
                genres = profile?.genres?.takeIf { it.isNotEmpty() } ?: albumTracks.flatMap { it.genres }.distinct(),
                tags = profile?.tags?.takeIf { it.isNotEmpty() } ?: albumTracks.flatMap { it.tags }.distinct(),
                enrichedAt = profile?.enrichedAt ?: albumTracks.maxOfOrNull { it.enrichedAt } ?: 0L,
                enrichmentSources = (profile?.sources ?: emptyList()).ifEmpty { albumTracks.flatMap { it.enrichmentSources }.distinct() },
                tracklistComplete = profile?.tracklist?.isNotEmpty() == true &&
                    albumTracks.size >= profile.tracklist.size,
            )
        }.sortedByDescending { it.firstAddedAt }
    }

    private fun computeArtists(): List<Artist> {
        val credits = LinkedHashMap<String, ArtistRef>()
        val tracksByArtist = HashMap<String, MutableList<Track>>()
        for (track in tracks) {
            for (ref in track.artists) {
                credits.putIfAbsent(ref.id, ref)
                tracksByArtist.getOrPut(ref.id) { ArrayList() }.add(track)
            }
        }
        return credits.map { (id, ref) ->
            val artistTracks = tracksByArtist[id].orEmpty()
            val name = ref.name.ifBlank { UNKNOWN_ARTIST }
            val profile = artistProfiles[id]
            val localImage = profile?.localImagePath?.takeIf { it.isNotBlank() }
                ?: artistTracks.firstNotNullOfOrNull { it.localCoverPath }
            val remoteImage = profile?.imageUrl?.takeIf { it.isNotBlank() }
                ?: artistTracks.firstNotNullOfOrNull { it.coverUrl }
            Artist(
                id = id,
                name = profile?.name?.takeIf { it.isNotBlank() } ?: name,
                trackCount = artistTracks.size,
                albumCount = artistTracks.mapNotNull { it.albumId }.distinct().size,
                coverUrl = localImage ?: remoteImage,
                coverIsLocal = localImage != null,
                firstAddedAt = artistTracks.maxOfOrNull { it.addedAt } ?: 0L,
                mbid = profile?.mbid,
                sortName = profile?.sortName,
                disambiguation = profile?.disambiguation,
                bio = profile?.bio,
                shortBio = profile?.shortBio,
                imageUrl = profile?.imageUrl,
                genres = profile?.genres.orEmpty(),
                tags = profile?.tags.orEmpty(),
                country = profile?.country,
                area = profile?.area,
                formedYear = profile?.formedYear,
                disbandedYear = profile?.disbandedYear,
                members = profile?.members.orEmpty(),
                fanCount = profile?.fanCount,
                discography = profile?.discography.orEmpty(),
                aliases = profile?.aliases.orEmpty(),
                enrichedAt = profile?.enrichedAt ?: 0L,
                enrichmentSources = profile?.sources.orEmpty(),
                sourceUrls = profile?.sourceUrls.orEmpty(),
            )
        }.sortedByDescending { it.firstAddedAt }
    }
}

@Serializable
data class Album(
    val id: String,
    val title: String,
    val artistNames: List<String>,
    val artistIds: List<String>,
    val coverUrl: String?,
    val coverIsLocal: Boolean = false,
    val year: Int? = null,
    val trackCount: Int = 0,
    val trackIds: List<String> = emptyList(),
    val firstAddedAt: Long = 0L,
    val mbid: String? = null,
    val albumType: String? = null,
    val releaseDate: String? = null,
    val label: String? = null,
    val description: String? = null,
    val genres: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val enrichedAt: Long = 0L,
    val enrichmentSources: List<String> = emptyList(),
    /** True when the album profile carries a complete catalog tracklist that is fully materialized. */
    val tracklistComplete: Boolean = false,
) {
    val artistLine: String get() = artistNames.joinToString(", ").ifBlank { UNKNOWN_ARTIST }
    val primaryArtistId: String? get() = artistIds.firstOrNull()
    val isEnriched: Boolean get() = enrichedAt > 0L || mbid != null || genres.isNotEmpty()
}

@Serializable
data class Artist(
    val id: String,
    val name: String,
    val trackCount: Int = 0,
    val albumCount: Int = 0,
    val coverUrl: String? = null,
    val coverIsLocal: Boolean = false,
    val firstAddedAt: Long = 0L,
    val mbid: String? = null,
    val sortName: String? = null,
    val disambiguation: String? = null,
    val bio: String? = null,
    val shortBio: String? = null,
    val imageUrl: String? = null,
    val genres: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val country: String? = null,
    val area: String? = null,
    val formedYear: Int? = null,
    val disbandedYear: Int? = null,
    val members: List<String> = emptyList(),
    val fanCount: Long? = null,
    val discography: List<DiscographyRelease> = emptyList(),
    val aliases: List<String> = emptyList(),
    val enrichedAt: Long = 0L,
    val enrichmentSources: List<String> = emptyList(),
    val sourceUrls: Map<String, String> = emptyMap(),
) {
    val isEnriched: Boolean get() = enrichedAt > 0L || mbid != null || bio != null || genres.isNotEmpty()
}

object RepeatMode {
    const val OFF = 0
    const val ONE = 1
    const val ALL = 2
}

enum class DownloadStatus { QUEUED, RUNNING, PAUSED, COMPLETED, FAILED, CANCELLED }

data class DownloadTask(
    val id: String,
    val trackId: String,
    val title: String,
    val artist: String,
    val album: String,
    val sourceLabel: String,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = -1L,
    val error: String? = null,
) {
    val progress: Float?
        get() = if (totalBytes > 0) (bytesDownloaded.toFloat() / totalBytes).coerceIn(0f, 1f) else null
    val isActive: Boolean get() = status == DownloadStatus.QUEUED || status == DownloadStatus.RUNNING
    val isPaused: Boolean get() = status == DownloadStatus.PAUSED
}

fun formatDuration(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSeconds = ms / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds) else "%d:%02d".format(minutes, seconds)
}

private data class TrackIndexCache(val tracks: List<Track>, val byId: Map<String, Track>)
private data class AlbumListCache(
    val tracks: List<Track>,
    val profiles: Map<String, AlbumProfile>,
    val albums: List<Album>,
)
private data class ArtistListCache(
    val tracks: List<Track>,
    val profiles: Map<String, ArtistProfile>,
    val artists: List<Artist>,
)
private data class SortedPlaylistsCache(val playlists: List<Playlist>, val sorted: List<Playlist>)
private data class AlbumsByArtistCache(val albums: List<Album>, val byArtistId: Map<String, List<Album>>)
private data class LikedIdsCache(val trackIds: List<String>, val set: Set<String>)

/**
 * Cross-snapshot memoization for the expensive AppData derived indexes. AppData instances are
 * immutable value snapshots whose lists/maps are reused by reference across copy() calls, so
 * identity checks on those references are both exact and O(1).
 */
private object AppDataDerivedCache {
    @Volatile private var trackIndex: TrackIndexCache? = null
    @Volatile private var albumList: AlbumListCache? = null
    @Volatile private var artistList: ArtistListCache? = null
    @Volatile private var sortedPlaylists: SortedPlaylistsCache? = null
    @Volatile private var albumsByArtist: AlbumsByArtistCache? = null
    @Volatile private var likedIds: LikedIdsCache? = null

    fun tracksById(tracks: List<Track>): Map<String, Track> {
        val cached = trackIndex
        if (cached != null && cached.tracks === tracks) return cached.byId
        synchronized(this) {
            val current = trackIndex
            if (current != null && current.tracks === tracks) return current.byId
            val built = tracks.associateBy { it.id }
            trackIndex = TrackIndexCache(tracks, built)
            return built
        }
    }

    fun albums(
        tracks: List<Track>,
        profiles: Map<String, AlbumProfile>,
        compute: () -> List<Album>,
    ): List<Album> {
        val cached = albumList
        if (cached != null && cached.tracks === tracks && cached.profiles === profiles) return cached.albums
        synchronized(this) {
            val current = albumList
            if (current != null && current.tracks === tracks && current.profiles === profiles) return current.albums
            val built = compute()
            albumList = AlbumListCache(tracks, profiles, built)
            return built
        }
    }

    fun artists(
        tracks: List<Track>,
        profiles: Map<String, ArtistProfile>,
        compute: () -> List<Artist>,
    ): List<Artist> {
        val cached = artistList
        if (cached != null && cached.tracks === tracks && cached.profiles === profiles) return cached.artists
        synchronized(this) {
            val current = artistList
            if (current != null && current.tracks === tracks && current.profiles === profiles) return current.artists
            val built = compute()
            artistList = ArtistListCache(tracks, profiles, built)
            return built
        }
    }

    fun playlistsSorted(playlists: List<Playlist>, compute: () -> List<Playlist>): List<Playlist> {
        val cached = sortedPlaylists
        if (cached != null && cached.playlists === playlists) return cached.sorted
        synchronized(this) {
            val current = sortedPlaylists
            if (current != null && current.playlists === playlists) return current.sorted
            val built = compute()
            sortedPlaylists = SortedPlaylistsCache(playlists, built)
            return built
        }
    }

    fun albumsByArtistId(albums: List<Album>): Map<String, List<Album>> {
        val cached = albumsByArtist
        if (cached != null && cached.albums === albums) return cached.byArtistId
        synchronized(this) {
            val current = albumsByArtist
            if (current != null && current.albums === albums) return current.byArtistId
            val built = HashMap<String, MutableList<Album>>()
            for (album in albums) {
                for (artistId in album.artistIds) {
                    built.getOrPut(artistId) { mutableListOf() }.add(album)
                }
            }
            albumsByArtist = AlbumsByArtistCache(albums, built)
            return built
        }
    }

    fun likedTrackIds(trackIds: List<String>): Set<String> {
        val cached = likedIds
        if (cached != null && cached.trackIds === trackIds) return cached.set
        synchronized(this) {
            val current = likedIds
            if (current != null && current.trackIds === trackIds) return current.set
            val built = trackIds.toHashSet()
            likedIds = LikedIdsCache(trackIds, built)
            return built
        }
    }
}
