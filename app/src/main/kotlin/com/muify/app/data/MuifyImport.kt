package com.muify.app.data

import com.muify.app.i18n.AppLanguage
import com.muify.app.i18n.AppStrings
import com.muify.app.i18n.stringsFor
import com.muify.app.model.AlbumIdentity
import com.muify.app.model.SourceKind
import com.muify.app.model.stableId
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

const val MUIFY_IMPORT_FORMAT = "muify-import-v1"

@Serializable
data class MuifyImport(
    val format: String = MUIFY_IMPORT_FORMAT,
    val name: String = "Imported Library",
    val tracks: List<MuifyImportTrack> = emptyList(),
    val playlists: List<MuifyImportPlaylist> = emptyList(),
    val liked: List<String> = emptyList(),
)

@Serializable
data class MuifyImportTrack(
    val id: String? = null,
    val title: String,
    val artists: List<String> = emptyList(),
    val album: String = "",
    val albumId: String? = null,
    val durationMs: Long = 0L,
    val trackNumber: Int = 0,
    val discNumber: Int = 1,
    val explicit: Boolean = false,
    val coverUrl: String? = null,
    val previewUrl: String? = null,
    val year: Int? = null,
    val genre: String? = null,
    val license: String? = null,
    val attribution: String? = null,
    val sourceUrl: String? = null,
    val downloadUrl: String? = null,
    val source: String? = null,
    val isrc: String? = null,
    val spotifyUri: String? = null,
    val spotifyId: String? = null,
    /** Asset path bundled inside the APK (used by the starter library only). */
    val audioAsset: String? = null,
    val coverAsset: String? = null,
)

@Serializable
data class MuifyImportPlaylist(
    val id: String? = null,
    val name: String,
    val description: String = "",
    val coverUrl: String? = null,
    val coverColors: List<Long>? = null,
    val trackIds: List<String> = emptyList(),
    val pinned: Boolean = false,
    val owner: String = "You",
)

data class ParsedImport(
    val sourceName: String,
    val tracks: List<MuifyImportTrack>,
    val playlists: List<MuifyImportPlaylist>,
    val liked: List<String>,
    val priority: Int = 1,
)

class ImportException(message: String) : Exception(message)

/**
 * Parses three JSON shapes:
 *  - Muify's portable "muify-import-v1" bundle (also produced by tools/spotify_to_muify.py)
 *  - Spotify account export files Playlist1.json and YourLibrary.json
 *  - A Spotify Web API backup (`playlists.json` with rich track metadata), if small enough
 *
 * Files are kept local; nothing is uploaded anywhere.
 */
object ImportParser {
    const val MAX_IMPORT_BYTES = 12 * 1024 * 1024

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        allowStructuredMapKeys = false
        coerceInputValues = true
    }

    fun parse(
        fileName: String,
        bytes: ByteArray,
        strings: AppStrings = stringsFor(AppLanguage.EN),
    ): ParsedImport {
        if (bytes.size > MAX_IMPORT_BYTES) {
            throw ImportException(
                strings.format("data.import.too_large", bytes.size / (1024 * 1024)),
            )
        }
        val text = bytes.decodeToString()
        val head = text.take(2048)
        // Fast path: decoding the typed model directly avoids building a huge JsonElement tree
        // (several times faster for the full multi-thousand-track library).
        if (head.contains("\"format\"") && head.contains(MUIFY_IMPORT_FORMAT)) {
            val parsed = runCatching { json.decodeFromString<MuifyImport>(text) }
                .getOrElse {
                    throw ImportException(strings.format("data.import.malformed_muify", it.message))
                }
            return parsedFromMuifyImport(parsed)
        }
        val root = runCatching { json.parseToJsonElement(text) }
            .getOrElse { throw ImportException(strings["data.import.invalid_json"]) }
        val obj = root as? JsonObject ?: throw ImportException(strings["data.import.unrecognized_format"])
        val format = obj.string("format")
        return when {
            format == MUIFY_IMPORT_FORMAT -> parseMuifyImport(obj, strings)
            obj["playlists"] is JsonArray && looksLikeAccountExport(obj) -> parseSpotifyAccountExport(obj)
            obj["playlists"] is JsonArray && looksLikeRichBackup(obj) -> parseRichBackup(obj)
            obj["tracks"] is JsonArray || obj["albums"] is JsonArray -> parseSpotifyLibrary(obj)
            else -> throw ImportException(strings.format("data.import.unrecognized_format_in", fileName))
        }
    }

    fun merge(
        parts: List<ParsedImport>,
        strings: AppStrings = stringsFor(AppLanguage.EN),
    ): ParsedImport {
        if (parts.isEmpty()) throw ImportException(strings["data.import.no_files_selected"])
        val sorted = parts.sortedBy { it.priority }
        val tracks = LinkedHashMap<String, MuifyImportTrack>()
        for (part in sorted) {
            for (track in part.tracks) {
                val id = track.id ?: importTrackId(track)
                val normalized = track.copy(id = id)
                val existing = tracks[id]
                tracks[id] = if (existing == null) normalized else mergeTrack(existing, normalized)
            }
        }
        val playlists = LinkedHashMap<String, MuifyImportPlaylist>()
        val playlistPriority = HashMap<String, Int>()
        for (part in sorted) {
            for (playlist in part.playlists) {
                val id = playlist.id ?: stableId("pl", playlist.name)
                val normalized = playlist.copy(id = id)
                var key: String? = if (playlists.containsKey(id)) id else null
                if (key == null) {
                    // Merge raw account-export playlists with a richer backup of the same playlist.
                    val nameKey = normalizePlaylistName(playlist.name)
                    key = playlists.entries.firstOrNull { (existingKey, existing) ->
                        normalizePlaylistName(existing.name) == nameKey && (playlistPriority[existingKey] ?: 0) < part.priority
                    }?.key
                }
                val existing = key?.let { playlists[it] }
                if (existing == null) {
                    playlists[id] = normalized
                    playlistPriority[id] = part.priority
                } else {
                    val mergeKey = key!!
                    playlists[mergeKey] = existing.copy(
                        name = normalized.name.ifBlank { existing.name },
                        description = normalized.description.ifBlank { existing.description },
                        coverUrl = normalized.coverUrl ?: existing.coverUrl,
                        coverColors = normalized.coverColors ?: existing.coverColors,
                        trackIds = normalized.trackIds.ifEmpty { existing.trackIds },
                        owner = normalized.owner.ifBlank { existing.owner },
                        pinned = normalized.pinned || existing.pinned,
                    )
                    playlistPriority[mergeKey] = maxOf(playlistPriority[mergeKey] ?: 0, part.priority)
                }
            }
        }
        val liked = LinkedHashSet<String>()
        for (part in sorted.reversed()) liked.addAll(part.liked)
        val name = parts.maxByOrNull { it.priority }?.sourceName ?: "Imported Library"
        return ParsedImport(name, tracks.values.toList(), playlists.values.toList(), liked.toList(), priority = 4)
    }

    private fun normalizePlaylistName(name: String): String =
        name.lowercase().filter { it.isLetterOrDigit() }

    private fun mergeTrack(a: MuifyImportTrack, b: MuifyImportTrack): MuifyImportTrack {
        // Later entries in a priority-sorted list have richer metadata.
        return b.copy(
            title = b.title.ifBlank { a.title },
            artists = b.artists.ifEmpty { a.artists },
            album = b.album.ifBlank { a.album },
            albumId = b.albumId?.takeIf { it.isNotBlank() } ?: a.albumId,
            durationMs = b.durationMs.takeIf { it > 0 } ?: a.durationMs,
            trackNumber = b.trackNumber.takeIf { it > 0 } ?: a.trackNumber,
            explicit = b.explicit || a.explicit,
            coverUrl = b.coverUrl?.takeIf { it.isNotBlank() } ?: a.coverUrl,
            previewUrl = b.previewUrl?.takeIf { it.isNotBlank() } ?: a.previewUrl,
            year = b.year ?: a.year,
            genre = b.genre ?: a.genre,
            license = b.license ?: a.license,
            attribution = b.attribution ?: a.attribution,
            sourceUrl = b.sourceUrl ?: a.sourceUrl,
            downloadUrl = b.downloadUrl ?: a.downloadUrl,
            isrc = b.isrc ?: a.isrc,
            spotifyUri = b.spotifyUri ?: a.spotifyUri,
            spotifyId = b.spotifyId ?: a.spotifyId,
            audioAsset = b.audioAsset ?: a.audioAsset,
            coverAsset = b.coverAsset ?: a.coverAsset,
            source = b.source ?: a.source,
        )
    }

    private fun parseMuifyImport(obj: JsonObject, strings: AppStrings): ParsedImport {
        val parsed = runCatching { json.decodeFromJsonElement<MuifyImport>(obj) }
            .getOrElse {
                throw ImportException(strings.format("data.import.malformed_muify", it.message))
            }
        return parsedFromMuifyImport(parsed)
    }

    private fun parsedFromMuifyImport(parsed: MuifyImport): ParsedImport {
        val tracks = parsed.tracks.map { track ->
            val artists = track.artists.map { it.trim() }.filter { it.isNotBlank() }
            track.copy(
                id = track.id ?: importTrackId(track),
                albumId = AlbumIdentity.canonicalId(track.album, artists.firstOrNull()),
            )
        }
        val validIds = tracks.mapNotNull { it.id }.toSet()
        val playlists = parsed.playlists.map { playlist ->
            playlist.copy(
                id = playlist.id ?: stableId("pl", playlist.name),
                trackIds = playlist.trackIds.filter { it in validIds },
            )
        }
        return ParsedImport(
            sourceName = parsed.name,
            tracks = tracks,
            playlists = playlists,
            liked = parsed.liked.filter { it in validIds }.distinct(),
            priority = 4,
        )
    }

    private fun looksLikeAccountExport(obj: JsonObject): Boolean {
        val first = (obj["playlists"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return false
        return first["items"] is JsonArray
    }

    private fun looksLikeRichBackup(obj: JsonObject): Boolean {
        val first = (obj["playlists"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return false
        val tracks = first["tracks"] as? JsonArray ?: return false
        val wrapper = tracks.firstOrNull() as? JsonObject ?: return false
        return wrapper["track"] is JsonObject && wrapper["added_at"] != null
    }

    private fun parseSpotifyAccountExport(obj: JsonObject): ParsedImport {
        val tracks = LinkedHashMap<String, MuifyImportTrack>()
        val playlists = ArrayList<MuifyImportPlaylist>()
        for ((index, element) in (obj["playlists"] as JsonArray).withIndex()) {
            val playlistObj = element as? JsonObject ?: continue
            val pname = playlistObj.string("name")?.trim().orEmpty().ifBlank { "Untitled Playlist" }
            val trackIds = ArrayList<String>()
            val items = playlistObj["items"] as? JsonArray ?: JsonArray(emptyList())
            for (itemEl in items) {
                val item = itemEl as? JsonObject ?: continue
                val trackObj = item["track"] as? JsonObject ?: continue
                val title = trackObj.string("trackName")?.trim().orEmpty().ifBlank { "Unknown Track" }
                val artist = trackObj.string("artistName")?.trim().orEmpty()
                val album = trackObj.string("albumName")?.trim().orEmpty()
                val uri = trackObj.string("trackUri")?.trim()
                val id = spotifyIdFromUri(uri) ?: stableId("tr", "$title|$artist|$album")
                val track = MuifyImportTrack(
                    id = id,
                    title = title,
                    artists = if (artist.isBlank()) emptyList() else listOf(artist),
                    album = album,
                    albumId = AlbumIdentity.canonicalId(album, artist),
                    spotifyUri = uri,
                    spotifyId = uri?.substringAfterLast(":")?.takeIf { it.length > 4 && !it.contains(" ") },
                    source = SourceKind.SPOTIFY,
                )
                if (tracks.putIfAbsent(id, track) == null) Unit
                trackIds.add(id)
            }
            playlists.add(
                MuifyImportPlaylist(
                    id = "sp-pl-export-${stableId("", "$pname|$index").substringAfter("-")}",
                    name = pname,
                    description = "Imported from your Spotify account export",
                    trackIds = trackIds,
                    owner = "You",
                ),
            )
        }
        return ParsedImport(
            sourceName = "Spotify account export",
            tracks = tracks.values.toList(),
            playlists = playlists,
            liked = emptyList(),
            priority = 2,
        )
    }

    private fun parseSpotifyLibrary(obj: JsonObject): ParsedImport {
        val tracks = LinkedHashMap<String, MuifyImportTrack>()
        val liked = ArrayList<String>()
        val trackArray = obj["tracks"] as? JsonArray ?: JsonArray(emptyList())
        for (el in trackArray) {
            val t = el as? JsonObject ?: continue
            val title = t.string("track")?.trim().orEmpty().ifBlank { "Unknown Track" }
            val artist = t.string("artist")?.trim().orEmpty()
            val album = t.string("album")?.trim().orEmpty()
            val uri = t.string("uri")?.trim()
            val id = spotifyIdFromUri(uri) ?: stableId("tr", "$title|$artist|$album")
            tracks.putIfAbsent(
                id,
                MuifyImportTrack(
                    id = id,
                    title = title,
                    artists = if (artist.isBlank()) emptyList() else listOf(artist),
                    album = album,
                    albumId = AlbumIdentity.canonicalId(album, artist),
                    spotifyUri = uri,
                    spotifyId = uri?.substringAfterLast(":")?.takeIf { it.length > 4 && !it.contains(" ") },
                    source = SourceKind.SPOTIFY,
                ),
            )
            liked.add(id)
        }
        return ParsedImport(
            sourceName = "Spotify liked songs",
            tracks = tracks.values.toList(),
            playlists = emptyList(),
            liked = liked.distinct(),
            priority = 2,
        )
    }

    private fun parseRichBackup(obj: JsonObject): ParsedImport {
        val tracks = LinkedHashMap<String, MuifyImportTrack>()
        val playlists = ArrayList<MuifyImportPlaylist>()
        val liked = ArrayList<String>()
        for ((pIndex, el) in (obj["playlists"] as JsonArray).withIndex()) {
            val playlist = el as? JsonObject ?: continue
            val pname = playlist.string("name")?.trim().orEmpty().ifBlank { "Untitled Playlist" }
            val isLiked = pname.equals("Liked Songs", ignoreCase = true)
            val ownerObj = playlist["owner"] as? JsonObject
            val ownerId = ownerObj?.string("id").orEmpty()
            val ownerDisplay = ownerObj?.string("display_name").orEmpty()
            val isSpotifyOwned = ownerId.equals("spotify", ignoreCase = true) || ownerDisplay.equals("Spotify", ignoreCase = true)
            val ownerLabel = if (isSpotifyOwned) "Spotify" else "You"
            val cover = (playlist["images"] as? JsonArray)?.bestImageUrl()
            val entries = playlist["tracks"] as? JsonArray ?: JsonArray(emptyList())
            val ids = ArrayList<String>()
            for (entryEl in entries) {
                val wrapper = entryEl as? JsonObject ?: continue
                val trackObj = wrapper["track"] as? JsonObject ?: continue
                val title = trackObj.string("name")?.trim().orEmpty().ifBlank { "Unknown Track" }
                val artists = (trackObj["artists"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.string("name")?.trim() }.filter { it.isNotBlank() }
                val albumObj = trackObj["album"] as? JsonObject
                val album = albumObj?.string("name")?.trim().orEmpty()
                val albumSpotifyId = albumObj?.string("id")
                val albumCover = (albumObj?.get("images") as? JsonArray)?.bestImageUrl()
                val trackSpotifyId = trackObj.string("id")
                val uri = trackObj.string("uri")
                val id = when {
                    !trackSpotifyId.isNullOrBlank() && trackSpotifyId != "null" -> "sp-$trackSpotifyId"
                    else -> spotifyIdFromUri(uri) ?: stableId("tr", "$title|${artists.joinToString()}|$album")
                }
                val rustTrack = MuifyImportTrack(
                    id = id,
                    title = title,
                    artists = artists,
                    album = album,
                    albumId = AlbumIdentity.canonicalId(album, artists.firstOrNull { it.isNotBlank() }),
                    durationMs = trackObj.long("duration_ms") ?: 0L,
                    trackNumber = trackObj.int("track_number") ?: 0,
                    discNumber = trackObj.int("disc_number") ?: 1,
                    explicit = trackObj.bool("explicit") ?: false,
                    coverUrl = albumCover,
                    previewUrl = trackObj.string("preview_url"),
                    year = (albumObj?.string("release_date") ?: "").take(4).toIntOrNull(),
                    isrc = (trackObj["external_ids"] as? JsonObject)?.string("isrc"),
                    spotifyUri = uri,
                    spotifyId = trackSpotifyId,
                    source = SourceKind.SPOTIFY,
                )
                tracks.putIfAbsent(id, rustTrack)
                ids.add(id)
            }
            if (isLiked) {
                liked.addAll(ids)
            } else {
                playlists.add(
                    MuifyImportPlaylist(
                        id = "sp-pl-${playlist.string("id") ?: stableId("", "$pname|$pIndex")}",
                        name = pname,
                        description = playlist.string("description").orEmpty(),
                        coverUrl = cover,
                        trackIds = ids,
                        owner = ownerLabel,
                    ),
                )
            }
        }
        return ParsedImport(
            sourceName = "Spotify library backup",
            tracks = tracks.values.toList(),
            playlists = playlists,
            liked = liked.distinct(),
            priority = 3,
        )
    }

    private fun importTrackId(track: MuifyImportTrack): String {
        track.spotifyUri?.let { uri -> spotifyIdFromUri(uri)?.let { return it } }
        track.spotifyId?.takeIf { it.isNotBlank() }?.let { return "sp-$it" }
        return stableId(
            "tr",
            "${track.title}|${track.artists.joinToString()}|${track.album}",
        )
    }

    private fun spotifyIdFromUri(uri: String?): String? {
        val raw = uri?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val id = raw.substringAfterLast(":").substringAfterLast("/")
        return if (raw.startsWith("spotify:") && id.length >= 8) "sp-$id" else null
    }

    private fun String.lineKey(): String = trim().lowercase()

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.long(key: String): Long? =
        (this[key] as? JsonPrimitive)?.let { it.longOrNull ?: it.content.toDoubleOrNull()?.toLong() }

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.let { it.intOrNull ?: it.content.toDoubleOrNull()?.toInt() }

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull

    private fun JsonArray?.bestImageUrl(): String? {
        val images = this ?: return null
        return images.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val url = o.string("url") ?: return@mapNotNull null
            val width = o.int("width") ?: 0
            width to url
        }.maxByOrNull { it.first }?.second
    }

    private fun List<JsonElement>.orEmpty(): List<JsonElement> = this

    @Suppress("unused")
    private fun JsonElement.asObjectOrNull(): JsonObject? = this as? JsonObject
}
