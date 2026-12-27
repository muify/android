package com.muify.app.torrent

import com.muify.app.model.Track
import com.muify.app.search.MuSearch
import com.muify.app.search.SmartTrackMatcher
import com.muify.app.search.SmartTrackMatcher.Flag
import java.util.Locale
import kotlin.math.min

/** Target metadata used to pick the single matching audio file inside a torrent. */
data class TorrentFileTarget(
    val title: String,
    val artist: String = "",
    val albumTitle: String = "",
    val trackNumber: Int = 0,
    val durationMs: Long = 0L,
) {
    companion object {
        fun fromTrack(track: Track): TorrentFileTarget = TorrentFileTarget(
            title = track.title,
            artist = track.artists.firstOrNull()?.name.orEmpty(),
            albumTitle = track.albumTitle,
            trackNumber = track.trackNumber,
            durationMs = track.durationMs,
        )
    }
}

data class TorrentReleaseMatch(
    val accepted: Boolean,
    val score: Int,
    val titleMatched: Boolean,
    val albumMatched: Boolean,
    val collectionMatched: Boolean,
    val artistMatched: Boolean,
    val quality: TorrentQuality,
    val reasons: List<String>,
    val confidence: Float = 0f,
)

/** Ranked, source-agnostic download candidate produced by the smart resolver. */
sealed interface SmartSourceCandidate {
    val score: Int
    val sourceLabel: String
    val qualityLabel: String
    val matchSummary: String

    data class Direct(
        val track: Track,
        val url: String,
        val providerLabel: String = "Direct link",
        override val score: Int = SmartCandidateRanker.directScore(url),
    ) : SmartSourceCandidate {
        override val sourceLabel: String get() = providerLabel
        override val qualityLabel: String get() = SmartCandidateRanker.urlQualityLabel(url)
        override val matchSummary: String get() = "Direct audio link"
    }

    data class Archive(
        /** Existing library track with the pinned archive file's provenance copied onto it. */
        val attachedTrack: Track,
        val url: String,
        val matchScore: Int,
        val confidence: Float,
        val providerLabel: String = "Internet Archive",
        override val matchSummary: String,
    ) : SmartSourceCandidate {
        override val sourceLabel: String get() = providerLabel
        override val qualityLabel: String get() = SmartCandidateRanker.urlQualityLabel(url)
        override val score: Int get() = SmartCandidateRanker.archiveScore(matchScore, url)
    }

    data class Torrent(
        val hit: TorrentSearchHit,
        val match: TorrentReleaseMatch,
    ) : SmartSourceCandidate {
        override val score: Int get() = match.score
        override val sourceLabel: String get() = hit.providerName
        override val qualityLabel: String get() = hit.quality.label
        override val matchSummary: String get() = match.reasons.joinToString(" · ")
    }
}

object SmartCandidateRanker {
    private const val DIRECT_PRIORITY = 1600
    private const val ARCHIVE_RELIABILITY = 300

    fun directScore(url: String): Int = DIRECT_PRIORITY + urlQualityBonus(url)

    fun archiveScore(matchScore: Int, url: String): Int = ARCHIVE_RELIABILITY + matchScore + urlQualityBonus(url)

    fun urlQualityBonus(url: String): Int = when (fileExtension(url)) {
        "flac" -> 550
        "wav", "aiff", "aif" -> 500
        "m4a", "aac", "mp4" -> 200
        "opus", "ogg", "oga" -> 120
        "mp3" -> 60
        else -> 0
    }

    fun urlQualityLabel(url: String): String = when (fileExtension(url)) {
        "flac", "wav", "aiff", "aif" -> "Lossless"
        "m4a", "aac", "mp4", "opus", "ogg", "oga" -> "High bitrate"
        "mp3" -> "MP3"
        else -> "Audio"
    }

    /** Effective quality label from the actual matched file extension, not the release title. */
    fun fileQualityLabel(path: String): String = when (fileExtension(path)) {
        "flac" -> "FLAC"
        "wav", "aiff", "aif" -> "WAV"
        "m4a", "mp4" -> "M4A"
        "aac" -> "AAC"
        "opus" -> "Opus"
        "ogg", "oga" -> "OGG"
        "mp3" -> "MP3"
        "webm" -> "WebM"
        "m4b" -> "M4B"
        else -> "Audio"
    }

    private fun fileExtension(path: String): String =
        path.substringBefore('?').substringBefore('#').substringAfterLast('/').substringAfterLast('.', "").lowercase(Locale.ROOT)

    /** Best candidate first; duplicate URLs/info hashes are removed. */
    fun rank(candidates: List<SmartSourceCandidate>): List<SmartSourceCandidate> {
        val seen = HashSet<String>()
        return candidates.filter { candidate ->
            val key = when (candidate) {
                is SmartSourceCandidate.Direct -> "url:${candidate.url}"
                is SmartSourceCandidate.Archive -> "url:${candidate.url}"
                is SmartSourceCandidate.Torrent -> "hash:${candidate.hit.infoHash.lowercase(Locale.ROOT)}"
            }
            seen.add(key)
        }.sortedWith(
            compareByDescending<SmartSourceCandidate> { it.score }
                .thenByDescending { candidate ->
                    when (candidate) {
                        is SmartSourceCandidate.Torrent -> candidate.match.quality.rank
                        is SmartSourceCandidate.Direct -> urlQualityBonus(candidate.url)
                        is SmartSourceCandidate.Archive -> urlQualityBonus(candidate.url)
                    }
                },
        )
    }
}

/**
 * Metadata-only matching between a library track and a torrent release / its audio file names.
 * Used by the one-tap smart downloader, so it rejects uncertain matches: wrong artist, incompatible
 * live/acoustic/remix/cover/remaster/alternate versions, dead torrents and non-music releases are
 * never auto-downloaded. Title/album phrases must align with the release segment after the artist
 * prefix; unexplained extra words or numbers reject the match (e.g. "Harbor" vs "Harbor Part 2").
 */
object SmartTorrentMatcher {
    private val DASH = Regex("""\s+[-–—]\s+""")
    private val LEADING_TRACK_NUMBER = Regex("""^\s*(?:\d{1,3}|[A-Za-z]\d{1,2})\s*(?:[-._)\]]+\s*|\s+)""")
    private val QUALITY_NOISE = Regex(
        """(?i)\b(flac|alac|wav|ape|lossless|hi-?res|hires|dsd|dsf|dff|mqa|sacd|mp3|aac|m4a|ogg|opus|320\s*kbps|320kbps|\b320\b|v0|v2|kbps|khz|16\s*[-/]?\s*(?:bit|\d{2,3})|24\s*[-/]?\s*(?:bit|\d{2,3})|(?:44|48|88|96|176|192)\s*k(?:hz)?|eac|cue|scene|cd\s*rip|cd-rip|web-?rip|web\s*dl|webdl|vinyl\s*rip|vinyl|digipak)\b""",
    )
    private val TRIBUTE_NOISE = Regex(
        """(?i)\b(tribute|karaoke|cover band|originally performed|made famous by|in the style of)\b""",
    )
    private val NON_MUSIC_NOISE = Regex(
        """(?i)\b(audiobook|podcast|sample pack|samplepack|sound effects|sfx|ringtone)\b""",
    )
    private val ALTERNATE_VARIANT = Regex(
        """(?i)\b(reprise|rerecord(?:ed)?|re-record(?:ed)?|taylor'?s version|sped up|slowed|nightcore|8d|acapella|a cappella)\b""",
    )
    private val DISCOGRAPHY = Regex("""(?i)\b(discography|full discography|complete works|all albums)\b""")
    private val STOP_WORDS = setOf("the", "a", "an", "of", "and", "with", "from", "into", "for", "to", "in", "on")
    private val COMMON_EXTRA_TAGS = setOf(
        "official", "video", "audio", "lyric", "lyrics", "visualizer", "visualiser", "hq", "hd", "4k",
        "full", "album", "stream", "streaming", "exclusive", "premiere", "deluxe", "edition", "expanded",
        "special", "anniversary", "bonus", "tracks", "remaster", "remastered", "version", "ep", "lp",
        "single", "cd", "disc", "disk", "vol", "volume",
    )
    private val GENERIC_ARTISTS = setOf("various artists", "various", "unknown", "unknown artist", "va", "anonymous", "uncredited")
    private val GENERIC_ALBUMS = setOf(
        "unknown album", "unknown", "singles", "single", "greatest hits", "best of", "the best of", "hits",
        "collection", "anthology", "compilation", "essential", "essentials", "complete",
    )

    private const val SCORE_ARTIST = 45
    private const val SCORE_TITLE_PHRASE = 110
    private const val SCORE_TITLE_TOKENS = 85
    private const val SCORE_ALBUM_PHRASE = 75
    private const val SCORE_ALBUM_TOKENS = 60
    private const val SCORE_COLLECTION = 35
    private const val SCORE_TITLE_AND_ALBUM = 15
    private const val UNKNOWN_SEEDERS_PENALTY = 340

    fun qualityBonus(quality: TorrentQuality): Int = when (quality) {
        TorrentQuality.HI_RES -> 650
        TorrentQuality.LOSSLESS -> 550
        TorrentQuality.HIGH -> 220
        TorrentQuality.MP3 -> 60
        TorrentQuality.UNKNOWN -> 0
        TorrentQuality.OTHER -> 0
    }

    /** Assesses whether a torrent release title plausibly contains the target track. */
    fun assessRelease(track: Track, hit: TorrentSearchHit): TorrentReleaseMatch {
        val quality = if (hit.quality == TorrentQuality.UNKNOWN) TorrentQualityClassifier.classify(hit.title) else hit.quality
        if (TorrentQualityClassifier.isJunk(hit.title)) return reject(quality, "junk/executable release")
        if (quality == TorrentQuality.OTHER) return reject(quality, "not an audio release")
        if (hit.seeders != null && hit.seeders <= 0) return reject(quality, "no seeders")
        if (TRIBUTE_NOISE.containsMatchIn(hit.title)) return reject(quality, "tribute/cover release")
        if (NON_MUSIC_NOISE.containsMatchIn(hit.title)) return reject(quality, "non-music release")
        val targetContext = track.title + " " + track.albumTitle
        if (ALTERNATE_VARIANT.containsMatchIn(hit.title) && !ALTERNATE_VARIANT.containsMatchIn(targetContext)) {
            return reject(quality, "alternate version")
        }

        val reasons = ArrayList<String>()
        val artistTokens = cleanArtistTokens(track.artists.firstOrNull()?.name.orEmpty())
        val hasArtist = artistTokens.isNotEmpty()
        val artistEvidence = if (hasArtist) artistPrefixMatch(artistTokens, hit.title) else ArtistEvidence(false, 0)
        if (hasArtist && !artistEvidence.matched) return reject(quality, "artist mismatch")
        if (artistEvidence.matched) reasons += "artist match"

        // Version conflicts (live/acoustic/demo/remix/cover/remaster/extended/edit/mono).
        val targetFlags = SmartTrackMatcher.versionFlags(track.title, track.albumTitle)
        val releaseFlags = SmartTrackMatcher.versionFlags(hit.title, null)
        val conflict = versionConflict(targetFlags, releaseFlags)
        if (conflict.isNotEmpty()) {
            return reject(quality, "version mismatch: " + conflict.joinToString(", ") { it.name.lowercase(Locale.ROOT) })
        }

        val releaseCore = SmartTrackMatcher.titleCoreTokens(stripQuality(hit.title))
        if (releaseCore.isEmpty()) return reject(quality, "empty release title")
        val segment = when {
            artistEvidence.matched -> releaseCore.drop(artistEvidence.prefixLength)
            !hasArtist -> {
                val parts = DASH.split(hit.title)
                if (parts.size > 1) SmartTrackMatcher.titleCoreTokens(stripQuality(parts.drop(1).joinToString(" - "))) else releaseCore
            }
            else -> releaseCore
        }
        if (segment.isEmpty()) return reject(quality, "missing title/album after artist")

        val titleCore = SmartTrackMatcher.titleCoreTokens(track.title)
        val titleSig = titleCore.filter { it !in STOP_WORDS }
        val albumCore = SmartTrackMatcher.albumCoreTokens(track.albumTitle)
        val albumKey = albumCore.joinToString(" ")
        val albumSig = albumCore.filter { it !in STOP_WORDS }
        val albumEligible = albumCore.isNotEmpty() && albumKey !in GENERIC_ALBUMS && albumSig.isNotEmpty() &&
            albumSig.joinToString(" ").length >= 3

        val releaseExtras = HashSet<String>().apply {
            addAll(albumCore)
            addAll(albumSig)
            addAll(STOP_WORDS)
            addAll(COMMON_EXTRA_TAGS)
        }
        val titleNeedle = when {
            titleCore.isNotEmpty() && containsPhrase(segment, titleCore) -> titleCore
            titleSig.isNotEmpty() && containsPhrase(segment, titleSig) -> titleSig
            else -> emptyList()
        }
        val titleLeftovers = if (titleNeedle.isNotEmpty()) removePhrase(segment, titleNeedle) else emptyList()
        val titleMatched = titleNeedle.isNotEmpty() && titleLeftovers.all { token ->
            token in releaseExtras || token in titleCore || token in titleSig || isYearToken(token)
        }
        val titlePhraseMatch = titleMatched && titleNeedle == titleCore && containsPhrase(segment, titleCore)

        val albumExtras = HashSet<String>().apply {
            addAll(titleCore)
            addAll(titleSig)
            addAll(STOP_WORDS)
            addAll(COMMON_EXTRA_TAGS)
        }
        val albumNeedle = when {
            !albumEligible -> emptyList()
            containsPhrase(segment, albumCore) -> albumCore
            albumSig.isNotEmpty() && containsPhrase(segment, albumSig) -> albumSig
            else -> emptyList()
        }
        val albumLeftovers = if (albumNeedle.isNotEmpty()) removePhrase(segment, albumNeedle) else emptyList()
        val albumMatched = albumEligible && albumNeedle.isNotEmpty() && albumLeftovers.all { token ->
            token in albumExtras || token in albumCore || token in albumSig || isYearToken(token)
        }
        val albumPhraseMatch = albumMatched && albumNeedle == albumCore && containsPhrase(segment, albumCore)

        val collectionMatched = !titleMatched && !albumMatched && DISCOGRAPHY.containsMatchIn(stripQuality(hit.title))

        val evidenceOk = if (hasArtist) {
            artistEvidence.matched && (titleMatched || albumMatched || collectionMatched)
        } else {
            titleMatched
        }
        if (!evidenceOk) {
            return reject(quality, if (titleMatched || albumMatched) "artist unknown" else "title/album mismatch")
        }

        var score = 0
        if (artistEvidence.matched) score += SCORE_ARTIST
        if (titleMatched) {
            if (titlePhraseMatch) {
                score += SCORE_TITLE_PHRASE
                reasons += "title exact phrase"
            } else {
                score += SCORE_TITLE_TOKENS
                reasons += "title tokens match"
            }
        }
        if (albumMatched) {
            if (albumPhraseMatch) {
                score += SCORE_ALBUM_PHRASE
                reasons += "album exact phrase"
            } else {
                score += SCORE_ALBUM_TOKENS
                reasons += "album tokens match"
            }
        }
        if (collectionMatched) {
            score += SCORE_COLLECTION
            reasons += "artist discography"
        }
        if (titleMatched && albumMatched) score += SCORE_TITLE_AND_ALBUM

        val baseScore = score
        score += qualityBonus(quality)
        reasons += quality.label.lowercase(Locale.ROOT)
        hit.seeders?.let { seeders ->
            score += min(seeders, 50) * 3 + 15
            reasons += "$seeders seeding"
        } ?: run {
            // Unknown swarm health (BT4G has no seeder count): keep as a fallback behind a
            // strictly pinned direct/archive match, but still usable when nothing else exists.
            score -= UNKNOWN_SEEDERS_PENALTY
            reasons += "seeders unknown"
        }
        val confidence = (baseScore / 260f).coerceIn(0f, 1f).let { match ->
            (match * (0.65f + 0.35f * quality.rank / 5f)).coerceIn(0f, 1f)
        }
        return TorrentReleaseMatch(
            accepted = true,
            score = score,
            titleMatched = titleMatched,
            albumMatched = albumMatched,
            collectionMatched = collectionMatched,
            artistMatched = artistEvidence.matched,
            quality = quality,
            reasons = reasons,
            confidence = confidence,
        )
    }

    /** Accepted hits ranked best-first (quality, match strength, seeders). */
    fun rank(track: Track, hits: List<TorrentSearchHit>): List<Pair<TorrentSearchHit, TorrentReleaseMatch>> =
        hits.mapNotNull { hit ->
            val match = assessRelease(track, hit)
            if (match.accepted) hit to match else null
        }.sortedWith(
            compareByDescending<Pair<TorrentSearchHit, TorrentReleaseMatch>> { it.second.score }
                .thenByDescending { it.second.quality.rank }
                .thenByDescending { it.first.seeders ?: 0 },
        )

    /**
     * Picks the audio file inside a torrent that matches the target track title. Returns null when
     * nothing matches confidently. A single-file torrent may fall back to its only audio file only
     * when `allowSingleFileFallback` is true (release title itself matched the target title) and the
     * file was not explicitly rejected for a conflicting version.
     */
    fun selectBestAudioFile(
        files: List<TorrentFileEntry>,
        target: TorrentFileTarget,
        allowSingleFileFallback: Boolean = true,
    ): Int? {
        val audio = files.filter { it.audio }
        if (audio.isEmpty()) return null
        val targetCore = SmartTrackMatcher.titleCoreTokens(target.title)
        val targetSig = targetCore.filter { it !in STOP_WORDS }
        if (targetCore.isEmpty()) {
            return if (allowSingleFileFallback && audio.size == 1) audio.first().index else null
        }
        val targetArtistTokens = cleanArtistTokens(target.artist)
        val targetAlbumCore = SmartTrackMatcher.albumCoreTokens(target.albumTitle)
        val targetAlbumSig = targetAlbumCore.filter { it !in STOP_WORDS }
        val targetFlags = SmartTrackMatcher.versionFlags(target.title, null) - Flag.STUDIO
        val targetContext = target.title + " " + target.albumTitle
        val allowedExtras = HashSet<String>().apply {
            addAll(targetArtistTokens)
            addAll(targetAlbumCore)
            addAll(targetAlbumSig)
            addAll(STOP_WORDS)
            addAll(COMMON_EXTRA_TAGS)
        }
        var best: Pair<TorrentFileEntry, Int>? = null
        var explicitlyRejectedSingle = false
        for (entry in audio) {
            val stem = entry.displayName.substringBeforeLast('.').trim()
            val stripped = LEADING_TRACK_NUMBER.replace(stem, " ")
            if (ALTERNATE_VARIANT.containsMatchIn(stripped) && !ALTERNATE_VARIANT.containsMatchIn(targetContext)) {
                if (audio.size == 1) explicitlyRejectedSingle = true
                continue
            }
            val fileFlags = SmartTrackMatcher.versionFlags(stem, null) - Flag.STUDIO
            if (versionConflict(targetFlags, fileFlags).isNotEmpty()) {
                if (audio.size == 1) explicitlyRejectedSingle = true
                continue
            }
            val fileCore = SmartTrackMatcher.titleCoreTokens(stripQuality(stripped))
            if (fileCore.isEmpty()) continue
            val needle = when {
                containsPhrase(fileCore, targetCore) -> targetCore
                targetSig.isNotEmpty() && containsPhrase(fileCore, targetSig) -> targetSig
                else -> emptyList()
            }
            if (needle.isEmpty()) continue
            val leftovers = removePhrase(fileCore, needle)
            if (!leftovers.all { token -> isFileExtraAllowed(token, allowedExtras, target.trackNumber) }) continue
            var score = if (needle == targetCore && containsPhrase(fileCore, targetCore)) 120 else 95
            score -= min(leftovers.size, 5)
            val leading = leadingTrackNumber(stem)
            if (target.trackNumber in 1..999 && leading == target.trackNumber) score += 15
            score += formatRank(entry.path) / 10
            if (best == null || score > best!!.second) best = entry to score
        }
        if (best != null && best!!.second >= 85) return best!!.first.index
        if (allowSingleFileFallback && audio.size == 1 && !explicitlyRejectedSingle) return audio.first().index
        return null
    }

    fun cleanArtistTokens(name: String): List<String> {
        if (name.isBlank()) return emptyList()
        val normalized = MuSearch.normalizeText(name)
        if (normalized in GENERIC_ARTISTS) return emptyList()
        val withoutThe = normalized.replace(Regex("^the "), "")
        return withoutThe.replace(" and ", " ").split(' ').filter { it.isNotEmpty() }
    }

    private data class ArtistEvidence(val matched: Boolean, val prefixLength: Int)

    private fun artistPrefixMatch(artistTokens: List<String>, releaseTitle: String): ArtistEvidence {
        val parts = DASH.split(releaseTitle)
        if (parts.size > 1) {
            val prefix = SmartTrackMatcher.titleCoreTokens(stripQuality(parts.first()))
            if (prefix.size <= artistTokens.size + 2 && artistTokens.all { it in prefix }) {
                return ArtistEvidence(true, prefix.size)
            }
            return ArtistEvidence(false, 0)
        }
        val core = SmartTrackMatcher.titleCoreTokens(stripQuality(releaseTitle))
        val leadingThe = core.firstOrNull() == "the"
        val withoutThe = if (leadingThe) core.drop(1) else core
        if (withoutThe.take(artistTokens.size) == artistTokens) {
            return ArtistEvidence(true, (if (leadingThe) 1 else 0) + artistTokens.size)
        }
        return ArtistEvidence(false, 0)
    }

    private fun versionConflict(target: Set<Flag>, candidate: Set<Flag>): Set<Flag> {
        val t = target - Flag.STUDIO
        val c = candidate - Flag.STUDIO
        return t.union(c) - t.intersect(c)
    }

    private fun stripQuality(text: String): String = QUALITY_NOISE.replace(text, " ")

    private fun containsPhrase(haystack: List<String>, needle: List<String>): Boolean {
        if (needle.isEmpty() || needle.size > haystack.size) return false
        for (start in 0..(haystack.size - needle.size)) {
            var ok = true
            for (i in needle.indices) {
                if (haystack[start + i] != needle[i]) {
                    ok = false
                    break
                }
            }
            if (ok) return true
        }
        return false
    }

    /** Removes the first contiguous occurrence of [needle] from [haystack]. */
    private fun removePhrase(haystack: List<String>, needle: List<String>): List<String> {
        if (needle.isEmpty() || needle.size > haystack.size) return haystack
        for (start in 0..(haystack.size - needle.size)) {
            var ok = true
            for (i in needle.indices) {
                if (haystack[start + i] != needle[i]) {
                    ok = false
                    break
                }
            }
            if (ok) return haystack.subList(0, start) + haystack.subList(start + needle.size, haystack.size)
        }
        return haystack
    }

    private fun isYearToken(token: String): Boolean =
        token.length == 4 && token.all { it.isDigit() } && token.toIntOrNull() in 1900..2099

    private fun isFileExtraAllowed(token: String, allowed: Set<String>, trackNumber: Int): Boolean {
        if (token in allowed || isYearToken(token)) return true
        val number = token.toIntOrNull() ?: return false
        if (trackNumber in 1..999 && number == trackNumber) return true
        // Zero-padded track numbers such as "01" embedded in "Artist - Album - 01 - Title".
        return token.length in 2..3 && token.startsWith("0") && number in 1..99
    }

    private fun leadingTrackNumber(stem: String): Int? =
        Regex("""^\s*(\d{1,3})(?:\s*[-._)\]]+\s*|\s+)""").find(stem)?.groupValues?.getOrNull(1)?.toIntOrNull()

    private fun formatRank(path: String): Int = when (path.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
        "flac" -> 100
        "wav" -> 95
        "m4a", "aac" -> 85
        "mp3" -> 80
        "opus" -> 70
        "ogg" -> 60
        "webm" -> 40
        else -> 10
    }

    private fun reject(quality: TorrentQuality, reason: String) = TorrentReleaseMatch(
        accepted = false,
        score = 0,
        titleMatched = false,
        albumMatched = false,
        collectionMatched = false,
        artistMatched = false,
        quality = quality,
        reasons = listOf(reason),
        confidence = 0f,
    )
}
