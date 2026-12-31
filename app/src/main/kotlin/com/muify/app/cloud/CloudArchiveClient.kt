package com.muify.app.cloud

import com.muify.app.model.CloudStatsSnapshot
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

// ------------------------------------------------------------------------------------------------
// Wire DTOs (kotlinx.serialization; every field defaulted so partial/older server responses parse)
// ------------------------------------------------------------------------------------------------

/**
 * Decodes whole-number JSON decimals (for example `1700000000000.0`) into [Long]. Older or
 * imported archive docs can store timestamps as JSON floats; strict kotlinx decoding would
 * otherwise reject the entire manifest page.
 */
internal object FlexibleLongSerializer : KSerializer<Long> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("muify.FlexibleLong", PrimitiveKind.LONG)

    override fun serialize(encoder: Encoder, value: Long) {
        encoder.encodeLong(value)
    }

    override fun deserialize(decoder: Decoder): Long {
        val jsonDecoder = decoder as? JsonDecoder ?: return decoder.decodeLong()
        val raw = (jsonDecoder.decodeJsonElement() as? JsonPrimitive)?.contentOrNull
            ?: throw SerializationException("Expected a number for Long")
        raw.toLongOrNull()?.let { return it }
        raw.toDoubleOrNull()?.let { value ->
            if (value.isFinite() && value >= Long.MIN_VALUE.toDouble() && value <= Long.MAX_VALUE.toDouble()) {
                return value.toLong()
            }
        }
        throw SerializationException("Expected a number for Long")
    }
}

@Serializable
data class CloudHealthDto(
    val status: String = "",
    val db: String = "",
    val version: String = "",
)

@Serializable
data class CloudImportRequestDto(
    val followed: List<String> = emptyList(),
    val saved: List<String> = emptyList(),
    val playlist: List<String> = emptyList(),
    val requested: Boolean = false,
)

@Serializable
data class CloudDownloadRequestDto(
    val kind: String,
    val artist: String = "",
    val album: String = "",
    val title: String = "",
    val artistId: String? = null,
    val albumId: String? = null,
    val trackId: String? = null,
    val isrc: String? = null,
    val durationMs: Long = 0L,
    val artists: List<String> = emptyList(),
)

@Serializable
data class CloudDownloadRequestResultDto(
    val requestId: String = "",
    val kind: String = "",
    val queued: Int = 0,
    val alreadyQueued: Int = 0,
    val alreadyAvailable: Int = 0,
    val trackIds: List<String> = emptyList(),
    val artistId: String? = null,
    val albumId: String? = null,
    val trackId: String? = null,
    val audioAvailable: Boolean = false,
    val reusedFrom: String? = null,
    val canonicalTrackId: String? = null,
)

@Serializable
data class CloudImportResultDto(
    val created: Int = 0,
    val updated: Int = 0,
    val total: Int = 0,
)

@Serializable
data class CloudPage<T>(
    val items: List<T> = emptyList(),
    val nextCursor: String? = null,
    @Serializable(with = FlexibleLongSerializer::class)
    val serverTime: Long = 0L,
)

@Serializable
data class CloudArtistsStatsDto(
    val total: Int = 0,
    val followed: Int = 0,
    val saved: Int = 0,
    val metadataDone: Int = 0,
    val metadataPending: Int = 0,
    val metadataError: Int = 0,
    val verified: Int = 0,
    val autoVerified: Int = 0,
    val needsReview: Int = 0,
    val unverified: Int = 0,
)

@Serializable
data class CloudAlbumsStatsDto(
    val total: Int = 0,
)

@Serializable
data class CloudTracksStatsDto(
    val total: Int = 0,
    val withAudio: Int = 0,
    val queued: Int = 0,
    val downloading: Int = 0,
    val failed: Int = 0,
    val needsSource: Int = 0,
    val noAudio: Int = 0,
)

@Serializable
data class CloudAudioStatsDto(
    @Serializable(with = FlexibleLongSerializer::class)
    val bytes: Long = 0L,
)

@Serializable
data class CloudArchiveStatsDto(
    val completionPercent: Double = 0.0,
    val metadataPercent: Double = 0.0,
)

@Serializable
data class CloudJobsStatsDto(
    val queued: Int = 0,
    val running: Int = 0,
    val done: Int = 0,
    val failed: Int = 0,
    val needsSource: Int = 0,
)

@Serializable
data class CloudStatsDto(
    @Serializable(with = FlexibleLongSerializer::class)
    val updatedAt: Long = 0L,
    val artists: CloudArtistsStatsDto = CloudArtistsStatsDto(),
    val albums: CloudAlbumsStatsDto = CloudAlbumsStatsDto(),
    val tracks: CloudTracksStatsDto = CloudTracksStatsDto(),
    val audio: CloudAudioStatsDto = CloudAudioStatsDto(),
    val archive: CloudArchiveStatsDto = CloudArchiveStatsDto(),
    val jobs: CloudJobsStatsDto = CloudJobsStatsDto(),
) {
    fun toSnapshot(): CloudStatsSnapshot = CloudStatsSnapshot(
        updatedAt = updatedAt,
        artistsTotal = artists.total,
        artistsMetadataDone = artists.metadataDone,
        artistsMetadataPending = artists.metadataPending,
        artistsMetadataError = artists.metadataError,
        albumsTotal = albums.total,
        tracksTotal = tracks.total,
        tracksWithAudio = tracks.withAudio,
        tracksQueued = tracks.queued,
        tracksDownloading = tracks.downloading,
        tracksFailed = tracks.failed,
        tracksNeedsSource = tracks.needsSource,
        tracksNoAudio = tracks.noAudio,
        audioBytes = audio.bytes,
        completionPercent = archive.completionPercent,
        metadataPercent = archive.metadataPercent,
        jobsQueued = jobs.queued,
        jobsRunning = jobs.running,
        jobsDone = jobs.done,
        jobsFailed = jobs.failed,
        jobsNeedsSource = jobs.needsSource,
    )
}

@Serializable
data class CloudArtistStatsDto(
    val albumCount: Int = 0,
    val trackCount: Int = 0,
    val audioAvailable: Int = 0,
    val audioQueued: Int = 0,
    val audioMissing: Int = 0,
    val audioFailed: Int = 0,
)

@Serializable
data class CloudArtistDto(
    @SerialName("_id") val id: String = "",
    val name: String = "",
    val sortName: String? = null,
    val imageUrl: String? = null,
    val bio: String? = null,
    val shortBio: String? = null,
    val genres: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val country: String? = null,
    val formedYear: Int? = null,
    val disbandedYear: Int? = null,
    val members: List<String> = emptyList(),
    val stats: CloudArtistStatsDto? = null,
    @Serializable(with = FlexibleLongSerializer::class)
    val updatedAt: Long = 0L,
)

@Serializable
data class CloudAlbumDto(
    @SerialName("_id") val id: String = "",
    val artistId: String = "",
    val title: String = "",
    val releaseDate: String? = null,
    val year: Int? = null,
    val albumType: String? = null,
    val coverUrl: String? = null,
    val trackCount: Int = 0,
    val label: String? = null,
    val genres: List<String> = emptyList(),
    @Serializable(with = FlexibleLongSerializer::class)
    val updatedAt: Long = 0L,
)

@Serializable
data class CloudTrackAudioDto(
    val status: String = "none",
    val provider: String? = null,
    @Serializable(with = FlexibleLongSerializer::class)
    val sizeBytes: Long = 0L,
    val contentType: String? = null,
    val bitrateKbps: Int? = null,
    val sha256: String? = null,
    /** Relative URL such as `/v1/tracks/{id}/audio`; the app prepends the configured base URL. */
    val streamUrl: String? = null,
    val downloadedAt: Long? = null,
    val error: String? = null,
) {
    val available: Boolean
        get() = status.equals("available", ignoreCase = true) ||
            (status.isBlank() && !streamUrl.isNullOrBlank())
}

@Serializable
data class CloudTrackDto(
    @SerialName("_id") val id: String = "",
    val artistId: String = "",
    val albumId: String? = null,
    val albumTitle: String? = null,
    val title: String = "",
    val artists: List<String> = emptyList(),
    @Serializable(with = FlexibleLongSerializer::class)
    val durationMs: Long = 0L,
    val trackNumber: Int = 0,
    val discNumber: Int = 1,
    val explicit: Boolean = false,
    val isrc: String? = null,
    val audio: CloudTrackAudioDto? = null,
    val license: String? = null,
    val sourceUrl: String? = null,
    val attribution: String? = null,
    @Serializable(with = FlexibleLongSerializer::class)
    val updatedAt: Long = 0L,
) {
    /** True when the cloud server currently has downloadable legal audio for this track. */
    val hasCloudAudio: Boolean
        get() = audio?.available == true

    val audioStatus: String
        get() = audio?.status?.lowercase() ?: "none"
}

@Serializable
data class CloudEnqueueResultDto(
    val queued: Int = 0,
    val alreadyQueued: Int = 0,
    val alreadyAvailable: Int = 0,
    val total: Int = 0,
)

@Serializable
data class CloudSearchArtistDto(
    val id: String = "",
    val name: String = "",
    val imageUrl: String? = null,
    val bio: String? = null,
    val albumCount: Int = 0,
    val trackCount: Int = 0,
    val inArchive: Boolean = true,
    val externalIds: Map<String, String> = emptyMap(),
)

@Serializable
data class CloudSearchAlbumDto(
    val id: String = "",
    @SerialName("_id") val rawId: String = "",
    val artistId: String? = null,
    val artistName: String = "",
    val title: String = "",
    val year: Int? = null,
    val albumType: String? = null,
    val coverUrl: String? = null,
    val trackCount: Int = 0,
    val genres: List<String> = emptyList(),
    val inArchive: Boolean = true,
    val externalIds: Map<String, String> = emptyMap(),
) {
    val resolvedId: String get() = id.ifBlank { rawId }
}

@Serializable
data class CloudSearchTrackDto(
    val id: String = "",
    @SerialName("_id") val rawId: String = "",
    val artistId: String? = null,
    val albumId: String? = null,
    val albumTitle: String? = null,
    val coverUrl: String? = null,
    val title: String = "",
    val artists: List<String> = emptyList(),
    @Serializable(with = FlexibleLongSerializer::class)
    val durationMs: Long = 0L,
    val trackNumber: Int = 0,
    val discNumber: Int = 1,
    val isrc: String? = null,
    val audio: CloudTrackAudioDto? = null,
    val inArchive: Boolean = true,
    val externalIds: Map<String, String> = emptyMap(),
) {
    val resolvedId: String get() = id.ifBlank { rawId }
    val audioAvailable: Boolean get() = audio?.available == true
}

@Serializable
private data class SearchDiscoverRequestDto(
    val artists: List<String>,
)

@Serializable
data class CloudSearchTopResultDto(
    val kind: String = "",
    val id: String = "",
)

@Serializable
data class CloudSearchResponseDto(
    val schemaVersion: Int = 1,
    val query: String = "",
    val topResult: CloudSearchTopResultDto? = null,
    val artists: List<CloudSearchArtistDto> = emptyList(),
    val albums: List<CloudSearchAlbumDto> = emptyList(),
    val tracks: List<CloudSearchTrackDto> = emptyList(),
)

@Serializable
data class CloudArtistDetailResponseDto(
    val artist: CloudArtistDto = CloudArtistDto(),
    val albums: List<CloudAlbumDto> = emptyList(),
)

@Serializable
data class CloudArtistTracksResponseDto(
    val items: List<CloudTrackDto> = emptyList(),
    val total: Int = 0,
)

@Serializable
data class CloudTrackStatusDto(
    val id: String = "",
    val found: Boolean = false,
    val audioStatus: String = "none",
    val audioAvailable: Boolean = false,
    val streamUrl: String? = null,
    val audioSha256: String? = null,
    @Serializable(with = FlexibleLongSerializer::class)
    val audioSizeBytes: Long = 0L,
    val audioContentType: String? = null,
    val audioDownloadedAt: Long? = null,
    @Serializable(with = FlexibleLongSerializer::class)
    val updatedAt: Long = 0L,
)

@Serializable
data class CloudTrackStatusResponseDto(
    val items: List<CloudTrackStatusDto> = emptyList(),
    @Serializable(with = FlexibleLongSerializer::class)
    val serverTime: Long = 0L,
)

@Serializable
private data class CloudTrackStatusRequestDto(
    val ids: List<String> = emptyList(),
)

@Serializable
private data class CloudErrorBody(
    val code: String? = null,
    val message: String? = null,
)

@Serializable
private data class CloudErrorEnvelope(
    val error: CloudErrorBody? = null,
)

/** User-facing cloud API failure. Messages never contain the bearer token. */
class CloudApiException(
    val statusCode: Int?,
    val errorCode: String? = null,
    message: String,
) : Exception(message)

/** Result of streaming one cloud audio file; [contentType] is the server's Content-Type header. */
data class CloudAudioDownload(
    val bytesWritten: Long,
    val contentType: String,
)

/** Pure URL helpers for the cloud base URL setting. */
object CloudUrls {
    /**
     * Normalizes a user-entered server base URL: trims whitespace/trailing slashes and drops any
     * query or fragment. Returns null when the value isn't a plain http(s) origin/path or when it
     * embeds credentials.
     */
    fun normalizeBaseUrl(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty().trimEnd('/')
        if (trimmed.isEmpty()) return null
        val parsed = trimmed.toHttpUrlOrNull() ?: return null
        if (parsed.scheme != "https" && parsed.scheme != "http") return null
        if (parsed.host.isBlank()) return null
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null
        return parsed.newBuilder().query(null).fragment(null).build().toString().trimEnd('/')
    }
}

/**
 * Thin OkHttp + kotlinx.serialization client for the Muify Cloud Provider HTTP API
 * (see cloud/CONTRACT.md). The bearer token is passed per call from app-private
 * [com.muify.app.model.CloudArchiveState], is only sent in the Authorization header, and is
 * never logged or embedded in exception messages. All calls fail with [CloudApiException].
 */
class CloudArchiveClient(
    private val httpClient: OkHttpClient,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        encodeDefaults = true
    }

    /** `GET /health` (open endpoint, no token required). */
    suspend fun health(baseUrl: String): CloudHealthDto {
        val request = requestBuilder(buildUrl(baseUrl, listOf("health")), null)
            .get()
            .build()
        return requestJson(request, CloudHealthDto.serializer())
    }

    /** `GET /v1/stats` — archive/download statistics. */
    suspend fun stats(baseUrl: String, token: String): CloudStatsDto {
        val request = requestBuilder(buildUrl(baseUrl, listOf("v1", "stats")), token)
            .get()
            .build()
        return requestJson(request, CloudStatsDto.serializer())
    }

    suspend fun archiveArtists(
        baseUrl: String,
        token: String,
        since: Long = 0L,
        limit: Int = DEFAULT_PAGE_LIMIT,
        cursor: String? = null,
    ): CloudPage<CloudArtistDto> = archivePage(
        baseUrl = baseUrl,
        token = token,
        collection = "artists",
        since = since,
        limit = limit,
        cursor = cursor,
        deserializer = CloudPage.serializer(CloudArtistDto.serializer()),
    )

    suspend fun archiveAlbums(
        baseUrl: String,
        token: String,
        since: Long = 0L,
        limit: Int = DEFAULT_PAGE_LIMIT,
        cursor: String? = null,
    ): CloudPage<CloudAlbumDto> = archivePage(
        baseUrl = baseUrl,
        token = token,
        collection = "albums",
        since = since,
        limit = limit,
        cursor = cursor,
        deserializer = CloudPage.serializer(CloudAlbumDto.serializer()),
    )

    suspend fun archiveTracks(
        baseUrl: String,
        token: String,
        since: Long = 0L,
        limit: Int = DEFAULT_PAGE_LIMIT,
        cursor: String? = null,
    ): CloudPage<CloudTrackDto> = archivePage(
        baseUrl = baseUrl,
        token = token,
        collection = "tracks",
        since = since,
        limit = limit,
        cursor = cursor,
        deserializer = CloudPage.serializer(CloudTrackDto.serializer()),
    )

    /** `GET /v1/search` — public metadata search across artists, albums and tracks. */
    suspend fun search(
        baseUrl: String,
        query: String,
        type: String = "all",
        limit: Int = 10,
        token: String? = null,
    ): CloudSearchResponseDto {
        val trimmed = query.replace(Regex("\\s+"), " ").trim().take(80)
        if (trimmed.isEmpty()) return CloudSearchResponseDto()
        val safeType = when (type) {
            "artists", "albums", "tracks" -> type
            else -> "all"
        }
        val url = buildUrl(
            baseUrl,
            listOf("v1", "search"),
            mapOf(
                "q" to trimmed,
                "type" to safeType,
                "limit" to limit.coerceIn(1, 25).toString(),
            ),
        )
        val request = requestBuilder(url, token)
            .get()
            .build()
        return requestJson(request, CloudSearchResponseDto.serializer())
    }

    /**
     * `POST /v1/search/discover` — queues search-discovered missing artists with
     * highest priority. Falls back to `importSpotify` on older servers (404/405).
     */
    suspend fun discoverArtists(
        baseUrl: String,
        token: String,
        names: List<String>,
    ): Boolean {
        val cleaned = names.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(5)
        if (cleaned.isEmpty()) return false
        val url = buildUrl(baseUrl, listOf("v1", "search", "discover"))
        val payload = json.encodeToString(
            SearchDiscoverRequestDto.serializer(),
            SearchDiscoverRequestDto(artists = cleaned),
        )
        val request = requestBuilder(url, token)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return try {
            val raw = executeRaw(request)
            if (raw.code !in 200..299) throw errorFrom(raw.code, raw.body)
            true
        } catch (error: CloudApiException) {
            if (error.statusCode == 404 || error.statusCode == 405) {
                importSpotify(baseUrl, token, playlist = cleaned, requested = true)
                true
            } else {
                throw error
            }
        }
    }

    /** `GET /v1/artists/{artistId}` — public artist profile and albums metadata. */
    suspend fun artistDetail(
        baseUrl: String,
        artistId: String,
        name: String? = null,
        token: String? = null,
    ): CloudArtistDetailResponseDto {
        val cleanName = name?.replace(Regex("\\s+"), " ")?.trim()?.take(200).orEmpty()
        val query = if (cleanName.isNotEmpty()) mapOf("name" to cleanName) else emptyMap()
        val url = buildUrl(baseUrl, listOf("v1", "artists", artistId), query)
        val request = requestBuilder(url, token)
            .get()
            .build()
        return requestJson(request, CloudArtistDetailResponseDto.serializer())
    }

    /** `GET /v1/artists/{artistId}/tracks` — public track metadata for an artist. */
    suspend fun artistTracks(
        baseUrl: String,
        artistId: String,
        limit: Int = MAX_PAGE_LIMIT,
        offset: Int = 0,
        token: String? = null,
    ): CloudArtistTracksResponseDto {
        val url = buildUrl(
            baseUrl,
            listOf("v1", "artists", artistId, "tracks"),
            mapOf(
                "limit" to limit.coerceIn(1, MAX_PAGE_LIMIT).toString(),
                "offset" to offset.coerceAtLeast(0).toString(),
            ),
        )
        val request = requestBuilder(url, token)
            .get()
            .build()
        return requestJson(request, CloudArtistTracksResponseDto.serializer())
    }

    /** `GET /v1/tracks/{trackId}` — full metadata for one cloud track. */
    suspend fun track(baseUrl: String, token: String, trackId: String): CloudTrackDto {
        val request = requestBuilder(buildUrl(baseUrl, listOf("v1", "tracks", trackId)), token)
            .get()
            .build()
        return requestJson(request, CloudTrackDto.serializer())
    }

    /**
     * `POST /v1/import/spotify` — adds artist names to the cloud archive queue (used when the
     * user adds songs/artists/playlists from the global search or imports). Existing artists keep
     * their priority; new artists get metadata crawled and downloads queued.
     */
    suspend fun importSpotify(
        baseUrl: String,
        token: String,
        followed: List<String> = emptyList(),
        saved: List<String> = emptyList(),
        playlist: List<String> = emptyList(),
        requested: Boolean = false,
    ): CloudImportResultDto {
        val url = buildUrl(baseUrl, listOf("v1", "import", "spotify"))
        val payload = json.encodeToString(
            CloudImportRequestDto.serializer(),
            CloudImportRequestDto(followed = followed, saved = saved, playlist = playlist, requested = requested),
        )
        val request = requestBuilder(url, token)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return requestJson(request, CloudImportResultDto.serializer())
    }

    /**
     * `POST /v1/requests` — asks the cloud server to download a track/album/artist with top
     * priority in the provider queue (used by the phone's download buttons).
     */
    suspend fun requestDownload(
        baseUrl: String,
        token: String,
        kind: String,
        artist: String = "",
        album: String = "",
        title: String = "",
        artistId: String? = null,
        albumId: String? = null,
        trackId: String? = null,
        isrc: String? = null,
        durationMs: Long = 0L,
        artists: List<String> = emptyList(),
    ): CloudDownloadRequestResultDto {
        val url = buildUrl(baseUrl, listOf("v1", "requests"))
        val payload = json.encodeToString(
            CloudDownloadRequestDto.serializer(),
            CloudDownloadRequestDto(
                kind = kind,
                artist = artist,
                album = album,
                title = title,
                artistId = artistId,
                albumId = albumId,
                trackId = trackId,
                isrc = isrc?.trim()?.takeIf { it.isNotEmpty() },
                durationMs = durationMs.coerceAtLeast(0L),
                artists = artists.map { it.trim() }.filter { it.isNotEmpty() },
            ),
        )
        val request = requestBuilder(url, token)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return requestJson(request, CloudDownloadRequestResultDto.serializer())
    }

    /** `POST /v1/artists/{id}/enqueue` — asks the cloud server to fetch missing audio. */
    suspend fun enqueueArtist(baseUrl: String, token: String, artistId: String): CloudEnqueueResultDto {
        val url = buildUrl(baseUrl, listOf("v1", "artists", artistId, "enqueue"))
        val request = requestBuilder(url, token)
            .post("{}".toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return requestJson(request, CloudEnqueueResultDto.serializer())
    }

    /**
     * `POST /v1/tracks/status` — batch audio status + audio-scoped revision lookup (1..200 IDs
     * per call, server-enforced). Unknown IDs come back as `{id, found: false}`.
     */
    suspend fun fetchTrackStatuses(
        baseUrl: String,
        token: String,
        ids: List<String>,
    ): CloudTrackStatusResponseDto {
        val url = buildUrl(baseUrl, listOf("v1", "tracks", "status"))
        val payload = json.encodeToString(
            CloudTrackStatusRequestDto.serializer(),
            CloudTrackStatusRequestDto(ids = ids),
        )
        val request = requestBuilder(url, token)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return requestJson(request, CloudTrackStatusResponseDto.serializer())
    }

    /**
     * Streams `GET /v1/tracks/{id}/audio` into [destination]. The file is deleted when the
     * request fails, the response is empty, or the transfer is cancelled. Returns the number of
     * bytes written and the server's Content-Type.
     *
     * [onProgress] is invoked from the HTTP callback thread with `(bytesDownloaded, totalBytes)`
     * (total is `-1` when the server does not send Content-Length) so callers can show progress.
     */
    suspend fun downloadTrackAudio(
        baseUrl: String,
        token: String,
        trackId: String,
        destination: File,
        maxBytes: Long = MAX_AUDIO_BYTES,
        onProgress: ((Long, Long) -> Unit)? = null,
    ): CloudAudioDownload {
        val url = buildUrl(baseUrl, listOf("v1", "tracks", trackId, "audio"))
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${token.trim()}")
            .header("User-Agent", USER_AGENT)
            .header("Accept", "audio/*,application/octet-stream,*/*")
            .get()
            .build()
        return suspendCancellableCoroutine { continuation ->
            val call = httpClient.newCall(request)
            continuation.invokeOnCancellation { runCatching { call.cancel() } }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    destination.delete()
                    if (!continuation.isActive) return
                    continuation.resumeWithException(networkError())
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching {
                        response.use { res ->
                            if (!res.isSuccessful) {
                                val body = runCatching { res.body?.string().orEmpty() }.getOrDefault("")
                                throw if (res.code == 404) {
                                    CloudApiException(404, "not_found", "Cloud audio isn't available for this track.")
                                } else {
                                    errorFrom(res.code, body)
                                }
                            }
                            val body = res.body ?: throw CloudApiException(res.code, "empty", "The cloud server sent an empty audio file.")
                            val contentType = res.header("Content-Type")?.takeIf { it.isNotBlank() }
                                ?: body.contentType()?.toString().orEmpty()
                            val totalBytes = body.contentLength()
                            if (totalBytes > maxBytes) throw audioTooLarge()
                            destination.parentFile?.mkdirs()
                            runCatching { onProgress?.invoke(0L, totalBytes) }
                            var total = 0L
                            body.byteStream().use { input ->
                                FileOutputStream(destination).use { output ->
                                    val buffer = ByteArray(32 * 1024)
                                    while (true) {
                                        val read = input.read(buffer)
                                        if (read < 0) break
                                        total += read.toLong()
                                        if (total > maxBytes) throw audioTooLarge()
                                        output.write(buffer, 0, read)
                                        runCatching { onProgress?.invoke(total, totalBytes) }
                                    }
                                }
                            }
                            if (total <= 0L) throw CloudApiException(res.code, "empty", "The cloud server sent an empty audio file.")
                            CloudAudioDownload(
                                bytesWritten = total,
                                contentType = contentType,
                            )
                        }
                    }
                    if (!continuation.isActive) {
                        destination.delete()
                        return
                    }
                    result.fold(
                        onSuccess = { continuation.resume(it) },
                        onFailure = { error ->
                            destination.delete()
                            val mapped = when (error) {
                                is CloudApiException -> error
                                is IOException -> networkError()
                                else -> CloudApiException(null, "bad_response", "Couldn't download that cloud audio file.")
                            }
                            continuation.resumeWithException(mapped)
                        },
                    )
                }
            })
        }
    }

    private suspend fun <T> archivePage(
        baseUrl: String,
        token: String,
        collection: String,
        since: Long,
        limit: Int,
        cursor: String?,
        deserializer: kotlinx.serialization.KSerializer<T>,
    ): T {
        val query = buildMap {
            if (since > 0L) put("since", since.toString())
            put("limit", limit.coerceIn(1, MAX_PAGE_LIMIT).toString())
            if (!cursor.isNullOrBlank()) put("cursor", cursor)
        }
        val url = buildUrl(baseUrl, listOf("v1", "archive", collection), query)
        val request = requestBuilder(url, token)
            .get()
            .build()
        return requestJson(request, deserializer)
    }

    private fun buildUrl(
        baseUrl: String,
        path: List<String>,
        query: Map<String, String> = emptyMap(),
    ): HttpUrl {
        val normalized = CloudUrls.normalizeBaseUrl(baseUrl) ?: throw CloudApiException(
            statusCode = null,
            errorCode = "invalid_url",
            message = "Enter a valid cloud server URL, for example https://muify.example.com.",
        )
        val base = normalized.toHttpUrlOrNull() ?: throw CloudApiException(
            statusCode = null,
            errorCode = "invalid_url",
            message = "Enter a valid cloud server URL, for example https://muify.example.com.",
        )
        val builder = base.newBuilder()
        for (segment in path) builder.addPathSegment(segment)
        for ((key, value) in query) builder.addQueryParameter(key, value)
        return builder.build()
    }

    private fun requestBuilder(url: HttpUrl, token: String?): Request.Builder {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
        if (!token.isNullOrBlank()) builder.header("Authorization", "Bearer ${token.trim()}")
        return builder
    }

    private suspend fun <T> requestJson(
        request: Request,
        deserializer: kotlinx.serialization.DeserializationStrategy<T>,
    ): T {
        val raw = executeRaw(request)
        if (raw.code !in 200..299) throw errorFrom(raw.code, raw.body)
        return try {
            json.decodeFromString(deserializer, raw.body)
        } catch (error: Exception) {
            throw CloudApiException(
                statusCode = raw.code,
                errorCode = "bad_response",
                message = "The cloud server sent an unexpected response.",
            )
        }
    }

    private suspend fun executeRaw(request: Request): RawResponse = suspendCancellableCoroutine { continuation ->
        val call = httpClient.newCall(request)
        continuation.invokeOnCancellation { runCatching { call.cancel() } }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!continuation.isActive) return
                continuation.resumeWithException(networkError())
            }

            override fun onResponse(call: Call, response: Response) {
                val raw = runCatching {
                    response.use { res ->
                        RawResponse(code = res.code, body = res.body?.string().orEmpty())
                    }
                }
                if (!continuation.isActive) return
                raw.fold(
                    onSuccess = { continuation.resume(it) },
                    onFailure = {
                        continuation.resumeWithException(
                            CloudApiException(null, "network", "Couldn't read the cloud server response."),
                        )
                    },
                )
            }
        })
    }

    private fun errorFrom(code: Int, body: String): CloudApiException {
        val envelope = runCatching { json.decodeFromString<CloudErrorEnvelope>(body) }.getOrNull()
        val serverCode = envelope?.error?.code?.takeIf { it.isNotBlank() }
        val serverMessage = envelope?.error?.message?.trim().orEmpty()
        val message = when (code) {
            401, 403 -> "Cloud token was rejected. Check the token in Music sources."
            404 -> "The cloud server couldn't find that archive item."
            429 -> "Too many requests right now. Try again shortly."
            400, 422 -> serverMessage.ifBlank { "The cloud server rejected the request." }
            in 500..599 -> "The cloud server had a problem (HTTP $code). Try again later."
            else -> serverMessage.ifBlank { "Cloud server request failed (HTTP $code)." }
        }
        return CloudApiException(code, serverCode, message)
    }

    private fun networkError(): CloudApiException = CloudApiException(
        statusCode = null,
        errorCode = "network",
        message = "Couldn't reach the cloud server. Check the server URL and your connection.",
    )

    private fun audioTooLarge(): CloudApiException = CloudApiException(
        statusCode = null,
        errorCode = "too_large",
        message = "That cloud audio file is too large to download.",
    )

    private data class RawResponse(
        val code: Int,
        val body: String,
    )

    companion object {
        const val DEFAULT_PAGE_LIMIT = 200
        const val MAX_PAGE_LIMIT = 500
        const val MAX_AUDIO_BYTES = 512L * 1024 * 1024
        private const val USER_AGENT = "Muify/0.1 (Android; local music player)"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
