package com.muify.app.search

import com.muify.app.model.Track
import java.util.Locale
import kotlin.math.abs

enum class MatchVerdict { EXACT, STRONG, POSSIBLE, REJECT }

data class TrackIdentity(
    val title: String,
    val artists: List<String> = emptyList(),
    val albumTitle: String? = null,
    val durationMs: Long = 0L,
    val year: Int? = null,
    val isrc: String? = null,
    val mbid: String? = null,
    val trackNumber: Int = 0,
    val explicit: Boolean? = null,
)

data class TrackMatchResult(
    val score: Int,
    val verdict: MatchVerdict,
    val pinAllowed: Boolean,
    val confidence: Float,
    val reasons: List<String>,
) {
    val isMatch: Boolean get() = verdict != MatchVerdict.REJECT
}

data class RankedCandidate<T>(
    val value: T,
    val match: TrackMatchResult,
)

/**
 * Metadata-only identity matcher used before pinning a downloadable source to a track.
 *
 * The matcher is intentionally strict about version identity: live, acoustic, demo, remix,
 * instrumental, cover, mono, extended/edit and remastered variants never auto-match a different
 * edition unless an ISRC/MBID proves the exact recording. Pairing title + primary artist + album +
 * duration + year + track number is required before a candidate can be pinned; a candidate with
 * missing duration or missing artist evidence can at best be POSSIBLE and is never auto-downloaded.
 */
object SmartTrackMatcher {
    enum class Flag { LIVE, ACOUSTIC, DEMO, REMIX, INSTRUMENTAL, COVER, MONO, REMASTER, EXTENDED, EDIT, STUDIO }

    private data class ParsedIdentity(
        val core: String,
        val tokens: List<String>,
        val flags: Set<Flag>,
    )

    private enum class ArtistEvidence { STRONG, NONE, MISMATCH }

    private val BRACKET = Regex("""[(\[\{]([^)\]}]*)[)\]}]+""")
    private val FEAT_BRACKET = Regex("""(?i)\s*[(\[]\s*(feat\.?|ft\.?|featuring)\s+[^)\]]*[)\]]""")
    private val FEAT_TRAILING = Regex("""(?i)\s+(feat\.?|ft\.?|featuring)\s+.+$""")
    private val DASH = Regex("""\s+[-–—]\s+""")
    private val TRAILING_VERSION = Regex(
        """(?i)\s+(remastered|remaster|live|acoustic|demo|remix|rmx|instrumental|mono|extended|radio edit|single edit|studio version|acoustic version|live version)$""",
    )
    private val EDITION_WORDS = setOf(
        "deluxe", "bonus", "anniversary", "edition", "expanded", "special", "tour", "collector", "collectors",
        "classics", "original", "reissue", "legacy", "complete", "unplugged", "remastered", "remaster",
        "live", "acoustic", "demo", "remix", "instrumental", "mono", "extended", "edit", "version",
        "radio", "single", "studio", "feat", "featuring", "ft", "explicit", "clean",
    )
    private val VERSION_CORE_WORDS = setOf(
        "remastered", "remaster", "remastering", "live", "acoustic", "demo", "remix", "rmx", "instrumental",
        "karaoke", "mono", "extended", "edit", "studio", "version",
    )
    private val GENERIC_ARTISTS = setOf(
        "various artists", "various", "unknown", "unknown artist", "va", "anonymous", "uncredited",
    )
    private val ROMAN = mapOf(
        "i" to "1", "ii" to "2", "iii" to "3", "iv" to "4", "v" to "5",
        "vi" to "6", "vii" to "7", "viii" to "8", "ix" to "9", "x" to "10",
    )

    // Hoisted patterns: match() runs on every candidate, and compiling Regex per call dominated
    // parsing CPU during large folder-sync / torrent-candidate comparisons.
    private val ALBUM_REMASTER = Regex("(?i)remaster")
    private val ALBUM_LIVE = Regex("(?i)(live\\s+(at|from|in|on|&|and)|unplugged|in concert|\\((live|live at|live from)[^)]*\\)|\\[live[^]]*]|- live$)")
    private val ALBUM_ACOUSTIC = Regex("(?i)acoustic|unplugged")
    private val ALBUM_DEMO = Regex("(?i)demo")
    private val ALBUM_INSTRUMENTAL = Regex("(?i)instrumental|karaoke")
    private val ALBUM_REMIX = Regex("(?i)remix|rmx|rework|bootleg")
    private val ALBUM_COVER = Regex("(?i)cover|tribute")
    private val ALBUM_MONO = Regex("(?i)\\bmono\\b")
    private val VERSION_REMASTER = Regex("remaster")
    private val VERSION_UNPLUGGED = Regex("unplugged")
    private val VERSION_LIVE = Regex("\\blive\\b|in concert")
    private val VERSION_ACOUSTIC = Regex("\\bacoustic\\b")
    private val VERSION_DEMO = Regex("\\bdemo\\b")
    private val VERSION_INSTRUMENTAL = Regex("instrumental|karaoke|backing track")
    private val VERSION_REMIX = Regex("remix|\\brmx\\b|rework|bootleg|mashup")
    private val VERSION_COVER = Regex("\\bcover\\b|tribute|originally performed")
    private val VERSION_MONO = Regex("\\bmono\\b")
    private val VERSION_EXTENDED = Regex("\\bextended\\b")
    private val VERSION_EDIT = Regex("radio edit|single edit|\\bedit\\b")
    private val VERSION_STUDIO = Regex("\\bstudio\\b")
    private val ARTIST_THE_PREFIX = Regex("^the ")
    private val WHITESPACE_RUN = Regex("\\s+")

    fun fromTrack(track: Track): TrackIdentity = TrackIdentity(
        title = track.title,
        artists = track.artists.map { it.name },
        albumTitle = track.albumTitle.takeIf { it.isNotBlank() },
        durationMs = track.durationMs,
        year = track.year,
        isrc = track.isrc,
        mbid = track.mbid,
        trackNumber = track.trackNumber,
        explicit = track.explicit,
    )

    /** Normalized, edition-stripped title tokens used by search/source matchers. */
    fun titleCoreTokens(rawTitle: String): List<String> = parse(rawTitle, null, album = false).tokens

    /** Normalized, edition-stripped album tokens used by search/source matchers. */
    fun albumCoreTokens(rawAlbum: String): List<String> {
        if (rawAlbum.isBlank()) return emptyList()
        return parseAlbum(rawAlbum).core.split(' ').filter { it.isNotEmpty() }
    }

    /** Version/edition flags detected in a raw title (plus optional album context). */
    fun versionFlags(rawTitle: String, rawAlbum: String? = null): Set<Flag> =
        parse(rawTitle, rawAlbum, album = false).flags

    fun match(target: TrackIdentity, candidate: TrackIdentity): TrackMatchResult {
        val reasons = ArrayList<String>()
        val targetParsed = parse(target.title, target.albumTitle, album = false)
        val candidateParsed = parse(candidate.title, candidate.albumTitle, album = false)
        val targetKey = targetParsed.let { canonical(it) }
        val candidateKey = candidateParsed.let { canonical(it) }

        // --- Strong identifiers -----------------------------------------------------------------
        val targetIsrc = normalizeIsrc(target.isrc)
        val candidateIsrc = normalizeIsrc(candidate.isrc)
        if (targetIsrc != null && candidateIsrc != null) {
            if (targetIsrc == candidateIsrc) {
                return TrackMatchResult(
                    score = 260,
                    verdict = MatchVerdict.EXACT,
                    pinAllowed = true,
                    confidence = 1f,
                    reasons = listOf("ISRC exact match ($targetIsrc)"),
                )
            }
            return reject("ISRC mismatch ($targetIsrc vs $candidateIsrc)")
        }
        val targetMbid = target.mbid?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
        val candidateMbid = candidate.mbid?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
        if (targetMbid != null && candidateMbid != null) {
            if (targetMbid == candidateMbid) {
                return TrackMatchResult(
                    score = 260,
                    verdict = MatchVerdict.EXACT,
                    pinAllowed = true,
                    confidence = 1f,
                    reasons = listOf("MusicBrainz recording id exact match"),
                )
            }
            return reject("MusicBrainz recording id mismatch")
        }

        // --- Version / edition conflicts --------------------------------------------------------
        // STUDIO is the default state; only explicit alternate versions are compared.
        val targetFlags = targetParsed.flags - Flag.STUDIO
        val candidateFlags = candidateParsed.flags - Flag.STUDIO
        val conflictFlags = targetFlags.intersect(candidateFlags).let { shared ->
            targetFlags.union(candidateFlags) - shared
        }
        if (conflictFlags.isNotEmpty()) {
            return reject("version mismatch: " + conflictFlags.joinToString(", ") { it.name.lowercase() })
        }

        // --- Title ------------------------------------------------------------------------------
        if (targetKey.core.isBlank() || candidateKey.core.isBlank()) return reject("missing title")
        var score = 0
        val titleSimilarity = textSimilarity(targetKey.core, candidateKey.core)
        when {
            targetKey.core == candidateKey.core -> {
                score += 80
                reasons += "title exact"
            }
            sortedTokens(targetKey.tokens) == sortedTokens(candidateKey.tokens) && targetKey.tokens.isNotEmpty() -> {
                score += 65
                reasons += "title words match"
            }
            titleSimilarity >= 0.92 -> {
                score += 66
                reasons += "title very close (${(titleSimilarity * 100).toInt()}%)"
            }
            titleSimilarity >= 0.84 -> {
                score += 40
                reasons += "title close (${(titleSimilarity * 100).toInt()}%)"
            }
            else -> return reject("title mismatch")
        }
        // Distinguishing numbers (Part 1 vs Part 2, Vol. 1 vs Vol. 2) must agree.
        val targetNumbers = numbers(targetKey.tokens)
        val candidateNumbers = numbers(candidateKey.tokens)
        if (targetNumbers.isNotEmpty() && candidateNumbers.isNotEmpty() && targetNumbers != candidateNumbers) {
            return reject("numbered part/volume mismatch")
        }

        // --- Artists ----------------------------------------------------------------------------
        val artistEvidence = artistMatch(target.artists, candidate.artists)
        when (artistEvidence) {
            ArtistEvidence.MISMATCH -> return reject("artist mismatch")
            ArtistEvidence.STRONG -> {
                score += 45
                reasons += "artist match"
            }
            ArtistEvidence.NONE -> reasons += "artist unknown in candidate"
        }

        // --- Duration ---------------------------------------------------------------------------
        var durationConfirmed = false
        var durationWithinPinTolerance = false
        if (target.durationMs > 0L && candidate.durationMs > 0L) {
            val diffMs = abs(target.durationMs - candidate.durationMs)
            val diffSeconds = diffMs / 1000.0
            when {
                diffMs <= 1_500L -> {
                    score += 35
                    reasons += "duration matches (${"%.1f".format(diffSeconds)}s)"
                }
                diffMs <= 3_000L -> {
                    score += 28
                    reasons += "duration close (${"%.1f".format(diffSeconds)}s)"
                }
                diffMs <= 6_000L -> {
                    score += 16
                    reasons += "duration ±${"%.1f".format(diffSeconds)}s"
                }
                diffMs <= 10_000L -> {
                    score += 4
                    reasons += "duration ±${"%.1f".format(diffSeconds)}s"
                }
                else -> return reject("duration differs by ${"%.1f".format(diffSeconds)}s")
            }
            durationConfirmed = true
            durationWithinPinTolerance = diffMs <= 8_000L
        } else if (target.durationMs > 0L) {
            reasons += "duration unknown in candidate"
        }

        // --- Album ------------------------------------------------------------------------------
        val targetAlbum = target.albumTitle?.takeIf { it.isNotBlank() }?.let { parseAlbum(it) }
        val candidateAlbum = candidate.albumTitle?.takeIf { it.isNotBlank() }?.let { parseAlbum(it) }
        if (targetAlbum != null && candidateAlbum != null && targetAlbum.core.isNotBlank() && candidateAlbum.core.isNotBlank()) {
            val albumSimilarity = textSimilarity(targetAlbum.core, candidateAlbum.core)
            when {
                targetAlbum.core == candidateAlbum.core -> {
                    score += 18
                    reasons += "album exact"
                }
                albumSimilarity >= 0.86 -> {
                    score += 9
                    reasons += "album close"
                }
                albumSimilarity >= 0.70 -> {
                    score += 3
                }
            }
        }

        // --- Year / track number / explicit -----------------------------------------------------
        if (target.year != null && candidate.year != null) {
            val diff = abs(target.year - candidate.year)
            if (diff <= 1) {
                score += 8
                reasons += "year matches"
            } else if (diff <= 2) {
                score += 4
            }
        }
        if (target.trackNumber > 0 && candidate.trackNumber > 0 && target.trackNumber == candidate.trackNumber) {
            score += 4
        }
        if (target.explicit == true && candidate.explicit == false) {
            return reject("explicit/clean version mismatch")
        }

        // --- Verdict ----------------------------------------------------------------------------
        val hasArtistEvidence = artistEvidence == ArtistEvidence.STRONG
        val titleStrong = targetKey.core == candidateKey.core || titleSimilarity >= 0.84
        val canPin = hasArtistEvidence && titleStrong && durationWithinPinTolerance && score >= 120
        val verdict = when {
            score >= 150 && canPin -> MatchVerdict.EXACT
            score >= 120 && canPin -> MatchVerdict.STRONG
            score >= 85 && hasArtistEvidence && titleStrong -> MatchVerdict.POSSIBLE
            score >= 85 -> MatchVerdict.POSSIBLE
            else -> MatchVerdict.REJECT
        }
        val confidence = when {
            canPin -> (score / 200.0).coerceIn(0.6, 1.0).toFloat()
            verdict == MatchVerdict.POSSIBLE -> (score / 300.0).coerceIn(0.25, 0.7).toFloat()
            else -> 0f
        }
        return TrackMatchResult(
            score = score,
            verdict = verdict,
            pinAllowed = canPin,
            confidence = confidence,
            reasons = reasons,
        )
    }

    /** Ranks candidates; rejected candidates are omitted. Stable for equal scores. */
    fun <T> rank(target: TrackIdentity, candidates: List<T>, identityOf: (T) -> TrackIdentity): List<RankedCandidate<T>> =
        candidates.map { candidate -> RankedCandidate(candidate, match(target, identityOf(candidate))) }
            .filter { it.match.isMatch }
            .sortedWith(
                compareByDescending<RankedCandidate<T>> { it.match.pinAllowed }
                    .thenByDescending { it.match.score }
                    .thenByDescending { it.match.confidence },
            )

    private fun reject(reason: String) = TrackMatchResult(0, MatchVerdict.REJECT, false, 0f, listOf(reason))

    private data class AlbumKey(val core: String, val flags: Set<Flag>)

    private fun parseAlbum(album: String): AlbumKey {
        val lower = album.lowercase(Locale.ROOT)
        val flags = mutableSetOf<Flag>()
        if (ALBUM_REMASTER.containsMatchIn(lower)) flags += Flag.REMASTER
        if (ALBUM_LIVE.containsMatchIn(lower)) {
            flags += Flag.LIVE
        }
        if (ALBUM_ACOUSTIC.containsMatchIn(lower)) flags += Flag.ACOUSTIC
        if (ALBUM_DEMO.containsMatchIn(lower)) flags += Flag.DEMO
        if (ALBUM_INSTRUMENTAL.containsMatchIn(lower)) flags += Flag.INSTRUMENTAL
        if (ALBUM_REMIX.containsMatchIn(lower)) flags += Flag.REMIX
        if (ALBUM_COVER.containsMatchIn(lower)) flags += Flag.COVER
        if (ALBUM_MONO.containsMatchIn(lower)) flags += Flag.MONO
        var core = MuSearch.normalizeText(album)
        // Strip edition words from the album key (Deluxe, Tour Edition, Original Album Classics...).
        val tokens = core.split(' ').filter { token ->
            token.isNotEmpty() && token !in setOf("deluxe", "bonus", "anniversary", "edition", "expanded", "special", "tour", "collector", "collectors", "classics", "original", "reissue", "legacy", "complete", "remastered", "remaster", "explicit", "clean", "version")
        }
        core = tokens.joinToString(" ")
        return AlbumKey(core, flags)
    }

    private fun parse(title: String, albumTitle: String?, album: Boolean): ParsedIdentity {
        val flags = LinkedHashSet<Flag>()
        var working = title.trim()
        // Remove featured-artist clauses; they do not change the version identity.
        working = FEAT_BRACKET.replace(working, " ")
        working = FEAT_TRAILING.replace(working, " ")

        // Bracketed version/edition qualifiers: capture flags and remove from core.
        working = BRACKET.replace(working) { match ->
            val content = match.groupValues[1]
            val contentFlags = detectVersionFlags(content)
            if (contentFlags.isNotEmpty() || isEditionOnly(content)) {
                flags += contentFlags
                " "
            } else {
                // Keep meaningful title parts such as "(Part 2)" but drop the punctuation.
                " " + content + " "
            }
        }

        // Dash-separated version suffixes ("Deep - Remastered", "Song - Live").
        val dashParts = working.split(DASH)
        if (dashParts.size > 1) {
            val kept = ArrayList<String>()
            kept += dashParts.first()
            for (part in dashParts.drop(1)) {
                val partFlags = detectVersionFlags(part)
                if (partFlags.isNotEmpty() || isEditionOnly(part)) {
                    flags += partFlags
                } else {
                    kept += part
                }
            }
            working = kept.joinToString(" ")
        }

        // Trailing unpunctuated version words ("Song Live", "Song Acoustic Version").
        var changed = true
        while (changed) {
            changed = false
            val match = TRAILING_VERSION.find(working)
            if (match != null) {
                flags += detectVersionFlags(match.groupValues[1])
                working = working.removeRange(match.range).trim()
                changed = true
            }
        }

        // Album-level version hints (live/acoustic/remastered) tell us what edition a track is from.
        if (!albumTitle.isNullOrBlank()) {
            val albumKey = parseAlbum(albumTitle)
            flags += albumKey.flags
        }

        val normalized = MuSearch.normalizeText(working)
        val cleanedTokens = normalized.split(' ')
            .filter { it.isNotEmpty() && it !in VERSION_CORE_WORDS && it !in EDITION_WORDS }
            .map { token -> ROMAN[token] ?: when (token) {
                "pt", "pts" -> "part"
                "vol" -> "volume"
                else -> token
            } }
            // "pt." after normalization is "pt", same as above.
            .filter { it.isNotEmpty() }
        return ParsedIdentity(core = cleanedTokens.joinToString(" "), tokens = cleanedTokens, flags = flags)
    }

    private data class Canonical(val core: String, val tokens: List<String>)

    private fun canonical(parsed: ParsedIdentity): Canonical = Canonical(parsed.core, parsed.tokens)

    private fun detectVersionFlags(text: String): Set<Flag> {
        val lower = text.lowercase(Locale.ROOT)
        if (lower.isBlank()) return emptySet()
        val flags = LinkedHashSet<Flag>()
        if (VERSION_REMASTER.containsMatchIn(lower)) flags += Flag.REMASTER
        if (VERSION_UNPLUGGED.containsMatchIn(lower)) {
            flags += Flag.LIVE
            flags += Flag.ACOUSTIC
        } else if (VERSION_LIVE.containsMatchIn(lower)) {
            flags += Flag.LIVE
        }
        if (VERSION_ACOUSTIC.containsMatchIn(lower) && Flag.ACOUSTIC !in flags) flags += Flag.ACOUSTIC
        if (VERSION_DEMO.containsMatchIn(lower)) flags += Flag.DEMO
        if (VERSION_INSTRUMENTAL.containsMatchIn(lower)) flags += Flag.INSTRUMENTAL
        if (VERSION_REMIX.containsMatchIn(lower)) flags += Flag.REMIX
        if (VERSION_COVER.containsMatchIn(lower)) flags += Flag.COVER
        if (VERSION_MONO.containsMatchIn(lower)) flags += Flag.MONO
        if (VERSION_EXTENDED.containsMatchIn(lower)) flags += Flag.EXTENDED
        if (VERSION_EDIT.containsMatchIn(lower)) flags += Flag.EDIT
        if (VERSION_STUDIO.containsMatchIn(lower)) flags += Flag.STUDIO
        return flags
    }

    private fun isEditionOnly(text: String): Boolean {
        val tokens = MuSearch.normalizeText(text).split(' ').filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return false
        return tokens.all { token -> token in EDITION_WORDS || token in setOf("the", "of", "a", "and") }
    }

    private fun artistMatch(targetArtists: List<String>, candidateArtists: List<String>): ArtistEvidence {
        val targetKnown = targetArtists.map { it.trim() }.filter { it.isNotBlank() && !isGenericArtist(it) }
        if (targetKnown.isEmpty()) return ArtistEvidence.NONE
        val candidateKnown = candidateArtists.map { it.trim() }.filter { it.isNotBlank() && !isGenericArtist(it) }
        if (candidateKnown.isEmpty()) return ArtistEvidence.NONE
        val primary = targetKnown.first()
        if (candidateKnown.any { equivalentArtist(primary, it) }) return ArtistEvidence.STRONG
        // Some sources list all credited artists in one field ("A, B" or "A feat. B").
        if (candidateKnown.any { candidate -> targetKnown.any { target -> equivalentArtist(target, candidate) } }) {
            return ArtistEvidence.STRONG
        }
        return ArtistEvidence.MISMATCH
    }

    private fun isGenericArtist(name: String): Boolean =
        MuSearch.normalizeText(name) in GENERIC_ARTISTS

    private fun equivalentArtist(a: String, b: String): Boolean {
        val left = cleanArtist(a)
        val right = cleanArtist(b)
        if (left.isBlank() || right.isBlank()) return false
        if (left == right) return true
        val leftTokens = left.split(' ').filter { it.isNotEmpty() }
        val rightTokens = right.split(' ').filter { it.isNotEmpty() }
        if (leftTokens.toSet() == rightTokens.toSet()) return true
        // Reject tribute/cover acts outright.
        val forbidden = setOf("tribute", "cover", "karaoke", "orchestra", "quartet", "ensemble", "choir")
        if (rightTokens.any { it in forbidden } || leftTokens.any { it in forbidden }) return false
        return textSimilarity(left, right) >= 0.92
    }

    private fun cleanArtist(name: String): String {
        var normalized = MuSearch.normalizeText(name)
        normalized = normalized.replace(ARTIST_THE_PREFIX, "")
        // Collapse "and" into nothing so "Doc & Lena" == "Doc and Lena".
        return normalized.replace(" and ", " ").replace(WHITESPACE_RUN, " ").trim()
    }

    private fun normalizeIsrc(raw: String?): String? = raw?.uppercase(Locale.ROOT)?.filter { it.isLetterOrDigit() }?.takeIf { it.isNotBlank() }

    private fun numbers(tokens: List<String>): Set<String> =
        tokens.filter { token -> token.any { it.isDigit() } }.toSet()

    private fun sortedTokens(tokens: List<String>): List<String> = tokens.sorted()

    private fun textSimilarity(a: String, b: String): Double {
        if (a == b) return 1.0
        val maxLength = maxOf(a.length, b.length)
        if (maxLength == 0) return 1.0
        return 1.0 - levenshtein(a, b).toDouble() / maxLength
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            val ca = a[i - 1]
            for (j in 1..b.length) {
                val cost = if (ca == b[j - 1]) 0 else 1
                current[j] = minOf(current[j - 1] + 1, previous[j] + 1, previous[j - 1] + cost)
            }
            val swap = previous
            previous = current
            current = swap
        }
        return previous[b.length]
    }
}
