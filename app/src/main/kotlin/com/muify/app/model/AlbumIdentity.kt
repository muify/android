package com.muify.app.model

import java.text.Normalizer
import java.util.Locale

/**
 * Canonical album identity rules shared by every import path and the one-time library migration.
 *
 * An album is identified by its normalized title and the normalized name of the track's primary
 * (first non-blank) artist, never by a source-provided id (Spotify album id, sample id, ...):
 *
 *   key         = "<normalized album title>|<normalized primary artist>"
 *   canonicalId = stableId("al", key)
 *
 * Normalization only removes differences that are not musical identity:
 *  - Unicode NFC normalization
 *  - trimming and collapsing internal whitespace (including Unicode spaces) to one space
 *  - lowercase (Locale.ROOT)
 *
 * Meaningful edition markers such as "(Deluxe)", "(Remastered)", "EP" or "Live" are preserved,
 * so editions stay separate albums. Blank titles/artists fall back to [UNKNOWN_ALBUM] and
 * [UNKNOWN_ARTIST] respectively.
 *
 * Caveat: [Track] has no separate album-artist field, so compilations whose tracks list
 * different primary artists can still split into multiple albums. When all tracks of an album
 * share their first credited artist (the normal case, including features listed after the main
 * artist) they unify.
 */
object AlbumIdentity {
    private val WHITESPACE = Regex("[\\s\\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000]+")

    /** NFC-normalized, whitespace-collapsed, trimmed, lowercased text (empty for blank input). */
    fun normalize(value: String?): String {
        if (value.isNullOrEmpty()) return ""
        val nfc = Normalizer.normalize(value, Normalizer.Form.NFC)
        return WHITESPACE.replace(nfc, " ").trim().lowercase(Locale.ROOT)
    }

    fun normalizeAlbumTitle(albumTitle: String?): String =
        normalize(albumTitle).ifBlank { normalize(UNKNOWN_ALBUM) }

    fun normalizeArtistName(artistName: String?): String =
        normalize(artistName).ifBlank { normalize(UNKNOWN_ARTIST) }

    /** Stable album identity key: normalized title + normalized primary artist. */
    fun key(albumTitle: String?, artistName: String?): String =
        "${normalizeAlbumTitle(albumTitle)}|${normalizeArtistName(artistName)}"

    fun canonicalId(albumTitle: String?, artistName: String?): String =
        stableId("al", key(albumTitle, artistName))

    fun canonicalId(albumTitle: String?, artists: List<ArtistRef>): String =
        canonicalId(albumTitle, artists.firstOrNull { it.name.isNotBlank() }?.name)

    fun canonicalId(track: Track): String =
        canonicalId(track.albumTitle, track.artists)

    /** Returns [track] unchanged when its album id is already canonical. */
    fun canonicalize(track: Track): Track {
        val id = canonicalId(track)
        return if (track.albumId == id) track else track.copy(albumId = id)
    }
}

/** Deterministic ids for metadata-only tracks materialized from catalog tracklists. */
object CatalogTrackIds {
    fun trackId(albumId: String, discNumber: Int, trackNumber: Int, title: String): String =
        stableId(
            "tr",
            "$albumId|${discNumber.coerceAtLeast(1)}|${trackNumber.coerceAtLeast(0)}|${AlbumIdentity.normalize(title)}",
        )
}

/**
 * Pure canonicalization/merge rules for existing library data and enrichment bundles.
 *
 * The repository runs [migrate] once (tracked by [AppData.albumIdentityVersion]) so libraries
 * written by older builds heal automatically, and uses [resolveProfileTargets] when applying
 * enrichment profiles that may still carry a legacy album id.
 */
object AlbumIdentityMigration {
    const val CURRENT_VERSION = 1

    internal data class AlbumDescriptor(
        val id: String,
        val titleNorm: String,
        val primaryArtistNorm: String,
        val artistLineNorm: String,
    )

    /**
     * Reusable per-library snapshot lookup tables for resolving enrichment profiles. Building
     * this once per apply avoids re-canonicalizing (SHA-1 + normalization) every track for each
     * album profile in the bundle.
     */
    class TargetContext internal constructor(
        internal val known: Map<String, AlbumDescriptor>,
        internal val legacy: Map<String, Set<String>>,
    )

    private data class PendingProfile(
        val rawKey: String,
        val profile: AlbumProfile,
        val targets: List<String>,
    )

    /**
     * One-time migration entry point. Returns [data] unchanged when already migrated; otherwise
     * canonicalizes every track's album id and remaps/merges album profiles onto canonical ids.
     * Track ids, playlists and everything else are untouched.
     */
    fun migrate(data: AppData): AppData {
        if (data.albumIdentityVersion >= CURRENT_VERSION) return data
        val (tracks, albumProfiles) = canonicalize(data.tracks, data.albumProfiles)
        return data.copy(
            tracks = tracks,
            albumProfiles = albumProfiles,
            albumIdentityVersion = CURRENT_VERSION,
        )
    }

    /**
     * Canonicalizes all tracks and remaps [albumProfiles] to canonical album ids.
     *
     * Profile keys that were legacy album ids referenced by tracks map through those tracks.
     * Unreferenced legacy profiles are matched by title + artist against canonical albums, or
     * canonicalized directly when the artist is unambiguous. Profiles that collapse onto the
     * same canonical id are merged with [mergeProfiles] (non-blank fields preserved, local cover
     * kept, lists merged). Idempotent: running it again returns equal data and the same list/map
     * instances when nothing changed.
     */
    fun canonicalize(
        tracks: List<Track>,
        albumProfiles: Map<String, AlbumProfile>,
    ): Pair<List<Track>, Map<String, AlbumProfile>> {
        var tracksChanged = false
        val canonicalTracks = ArrayList<Track>(tracks.size)
        for (track in tracks) {
            val canonical = AlbumIdentity.canonicalize(track)
            if (canonical !== track) tracksChanged = true
            canonicalTracks += canonical
        }
        val outTracks = if (tracksChanged) canonicalTracks else tracks

        val known = knownAlbums(canonicalTracks)
        val legacy = legacyAlbumIds(tracks, canonicalTracks)

        val pending = ArrayList<PendingProfile>(albumProfiles.size)
        for ((key, profile) in albumProfiles) {
            val trimmedKey = key.trim()
            val profileAlbumId = profile.albumId.trim()
            val rawKey = trimmedKey.ifBlank { profileAlbumId }
            val targets = resolveTargets(
                profile = profile,
                rawIds = listOf(trimmedKey, profileAlbumId),
                known = known,
                legacy = legacy,
                extraLegacy = emptyMap(),
                knownProfileKeys = emptySet(),
            ).toList().ifEmpty { listOf(rawKey) }
            pending += PendingProfile(rawKey, profile, targets)
        }
        if (pending.isEmpty()) return outTracks to albumProfiles

        // Process profiles already keyed by their canonical id first so their values win over
        // legacy aliases when fields collide; sorting by rawKey keeps the result deterministic.
        pending.sortWith(
            compareBy<PendingProfile> { if (it.targets.size == 1 && it.targets.first() == it.rawKey) 0 else 1 }
                .thenBy { it.rawKey }
                .thenBy { it.profile.albumId },
        )
        val merged = LinkedHashMap<String, AlbumProfile>(pending.size)
        for (entry in pending) {
            for (target in entry.targets) {
                val existing = merged[target]
                val next = if (existing == null) {
                    if (entry.profile.albumId == target) entry.profile else entry.profile.copy(albumId = target)
                } else {
                    mergeProfiles(existing, entry.profile, target)
                }
                if (existing == null || next != existing) merged[target] = next
            }
        }
        val outProfiles = if (merged == albumProfiles) albumProfiles else merged
        return outTracks to outProfiles
    }

    /**
     * Resolves which canonical album id(s) an incoming (possibly legacy-keyed) profile belongs
     * to. [extraLegacyAlbumIds] maps legacy ids found in an enrichment bundle (e.g. the
     * trackEnrichments' albumId) to canonical track album ids. Returns an empty set only when
     * the profile has neither an id nor title/artist that can be resolved.
     */
    fun targetContext(tracks: List<Track>): TargetContext {
        val canonicalTracks = tracks.map { AlbumIdentity.canonicalize(it) }
        return TargetContext(
            known = knownAlbums(canonicalTracks),
            legacy = legacyAlbumIds(tracks, canonicalTracks),
        )
    }

    fun resolveProfileTargets(
        profile: AlbumProfile,
        tracks: List<Track>,
        existingProfileKeys: Set<String> = emptySet(),
        extraLegacyAlbumIds: Map<String, Collection<String>> = emptyMap(),
    ): Set<String> = resolveProfileTargets(
        profile = profile,
        context = targetContext(tracks),
        existingProfileKeys = existingProfileKeys,
        extraLegacyAlbumIds = extraLegacyAlbumIds,
    )

    fun resolveProfileTargets(
        profile: AlbumProfile,
        context: TargetContext,
        existingProfileKeys: Set<String> = emptySet(),
        extraLegacyAlbumIds: Map<String, Collection<String>> = emptyMap(),
    ): Set<String> {
        val extra = extraLegacyAlbumIds.entries.associate { (key, ids) ->
            key.trim() to ids.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        }
        return resolveTargets(
            profile = profile,
            rawIds = listOf(profile.albumId.trim()),
            known = context.known,
            legacy = context.legacy,
            extraLegacy = extra,
            knownProfileKeys = existingProfileKeys,
        )
    }

    /**
     * Merges two album profiles that now share [canonicalId]. [existing] wins non-blank scalar
     * fields; list fields are combined; whichever profile has a local cover path is kept and
     * the remote cover URL is preserved as a fallback.
     */
    fun mergeProfiles(existing: AlbumProfile?, incoming: AlbumProfile, canonicalId: String): AlbumProfile {
        if (existing == null) {
            return if (incoming.albumId == canonicalId) incoming else incoming.copy(albumId = canonicalId)
        }
        return existing.copy(
            albumId = canonicalId,
            mbid = existing.mbid?.takeIf { it.isNotBlank() } ?: incoming.mbid?.takeIf { it.isNotBlank() },
            title = existing.title?.takeIf { it.isNotBlank() } ?: incoming.title?.takeIf { it.isNotBlank() },
            artistName = existing.artistName?.takeIf { it.isNotBlank() } ?: incoming.artistName?.takeIf { it.isNotBlank() },
            albumType = existing.albumType?.takeIf { it.isNotBlank() } ?: incoming.albumType?.takeIf { it.isNotBlank() },
            releaseDate = existing.releaseDate?.takeIf { it.isNotBlank() } ?: incoming.releaseDate?.takeIf { it.isNotBlank() },
            year = existing.year ?: incoming.year,
            genres = mergeStrings(existing.genres, incoming.genres, 12),
            tags = mergeStrings(existing.tags, incoming.tags, 16),
            label = existing.label?.takeIf { it.isNotBlank() } ?: incoming.label?.takeIf { it.isNotBlank() },
            description = longerText(existing.description, incoming.description),
            coverUrl = existing.coverUrl?.takeIf { it.isNotBlank() } ?: incoming.coverUrl?.takeIf { it.isNotBlank() },
            localCoverPath = existing.localCoverPath?.takeIf { it.isNotBlank() }
                ?: incoming.localCoverPath?.takeIf { it.isNotBlank() },
            trackCount = existing.trackCount ?: incoming.trackCount,
            externalIds = incoming.externalIds + existing.externalIds,
            tracklist = if (incoming.tracklist.isNotEmpty()) incoming.tracklist else existing.tracklist,
            tracklistUpdatedAt = maxOf(existing.tracklistUpdatedAt, incoming.tracklistUpdatedAt),
            sourceUrls = incoming.sourceUrls + existing.sourceUrls,
            sources = mergeStrings(existing.sources, incoming.sources, 12),
            confidence = maxOf(existing.confidence, incoming.confidence).coerceIn(0f, 1f),
            enrichedAt = maxOf(existing.enrichedAt, incoming.enrichedAt),
        )
    }

    private fun resolveTargets(
        profile: AlbumProfile,
        rawIds: List<String>,
        known: Map<String, AlbumDescriptor>,
        legacy: Map<String, Set<String>>,
        extraLegacy: Map<String, Set<String>>,
        knownProfileKeys: Set<String>,
    ): Set<String> {
        for (raw in rawIds) {
            val id = raw.trim()
            if (id.isEmpty()) continue
            if (id in known) return setOf(id)
            extraLegacy[id]?.takeIf { it.isNotEmpty() }?.let { return LinkedHashSet(it) }
            legacy[id]?.takeIf { it.isNotEmpty() }?.let { return LinkedHashSet(it) }
        }

        val title = profile.title?.trim().orEmpty()
        if (title.isNotBlank()) {
            val titleNorm = AlbumIdentity.normalizeAlbumTitle(title)
            val artistRaw = profile.artistName?.trim().orEmpty()
            val titleMatches = known.values.filter { it.titleNorm == titleNorm }
            if (artistRaw.isNotBlank()) {
                val artistNorm = AlbumIdentity.normalize(artistRaw)
                titleMatches.firstOrNull {
                    it.artistLineNorm == artistNorm || it.primaryArtistNorm == artistNorm
                }?.let { return setOf(it.id) }
                val firstArtist = artistRaw.substringBefore(',').trim()
                val candidate = AlbumIdentity.canonicalId(title, firstArtist)
                known[candidate]?.takeIf { it.titleNorm == titleNorm }?.let { return setOf(it.id) }
                val firstArtistNorm = AlbumIdentity.normalize(firstArtist)
                titleMatches.firstOrNull {
                    it.primaryArtistNorm == firstArtistNorm || it.artistLineNorm == firstArtistNorm
                }?.let { return setOf(it.id) }
                // A single artist name is unambiguous. For a comma-separated line we avoid
                // guessing because names themselves may contain commas; only reuse an already
                // known canonical profile key.
                if (!artistRaw.contains(',')) {
                    return setOf(AlbumIdentity.canonicalId(title, artistRaw))
                }
                val fullCandidate = AlbumIdentity.canonicalId(title, artistRaw)
                if (fullCandidate in knownProfileKeys) return setOf(fullCandidate)
            } else {
                val candidate = AlbumIdentity.canonicalId(title, null)
                if (candidate in known) return setOf(candidate)
                val unknownArtistNorm = AlbumIdentity.normalizeArtistName(null)
                titleMatches.firstOrNull { it.primaryArtistNorm == unknownArtistNorm }
                    ?.let { return setOf(it.id) }
                return setOf(candidate)
            }
        }

        for (raw in rawIds) {
            val id = raw.trim()
            if (id.isNotEmpty()) return setOf(id)
        }
        return emptySet()
    }

    private fun knownAlbums(canonicalTracks: List<Track>): Map<String, AlbumDescriptor> {
        val result = LinkedHashMap<String, AlbumDescriptor>()
        for (track in canonicalTracks) {
            val id = track.albumId?.trim().orEmpty()
            if (id.isEmpty() || id in result) continue
            val primary = track.artists.firstOrNull { it.name.isNotBlank() }?.name
            val artistLine = track.artists.map { it.name.trim() }.filter { it.isNotBlank() }.joinToString(", ")
            result[id] = AlbumDescriptor(
                id = id,
                titleNorm = AlbumIdentity.normalizeAlbumTitle(track.albumTitle),
                primaryArtistNorm = AlbumIdentity.normalizeArtistName(primary),
                artistLineNorm = AlbumIdentity.normalize(artistLine).ifBlank { AlbumIdentity.normalizeArtistName(null) },
            )
        }
        return result
    }

    private fun legacyAlbumIds(
        rawTracks: List<Track>,
        canonicalTracks: List<Track>,
    ): Map<String, Set<String>> {
        val result = LinkedHashMap<String, MutableSet<String>>()
        val size = minOf(rawTracks.size, canonicalTracks.size)
        for (index in 0 until size) {
            val oldId = rawTracks[index].albumId?.trim().orEmpty()
            val canonicalId = canonicalTracks[index].albumId?.trim().orEmpty()
            if (oldId.isEmpty() || canonicalId.isEmpty() || oldId == canonicalId) continue
            result.getOrPut(oldId) { LinkedHashSet() }.add(canonicalId)
        }
        return result
    }

    private fun mergeStrings(a: List<String>, b: List<String>, limit: Int): List<String> =
        (a + b).map { it.trim() }.filter { it.isNotBlank() }.distinctBy { it.lowercase() }.take(limit)

    private fun longerText(a: String?, b: String?): String? {
        val left = a?.trim().orEmpty()
        val right = b?.trim().orEmpty()
        return when {
            left.isEmpty() -> right.takeIf { it.isNotEmpty() }
            right.isEmpty() -> left
            right.length > left.length -> right
            else -> left
        }
    }
}
