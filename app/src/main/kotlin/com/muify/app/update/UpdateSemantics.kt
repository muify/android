package com.muify.app.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Subset of the GitHub Releases API payload that Muify needs to offer an update. */
@Serializable
data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    val name: String = "",
    val body: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    @SerialName("published_at") val publishedAt: String = "",
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<GitHubAssetDto> = emptyList(),
)

@Serializable
data class GitHubAssetDto(
    val name: String = "",
    @SerialName("browser_download_url") val downloadUrl: String = "",
    val size: Long = 0L,
    @SerialName("content_type") val contentType: String = "",
)

/** A validated, installable GitHub release newer than the running app. */
@Serializable
data class UpdateInfo(
    val version: String,
    val tagName: String,
    val title: String,
    val notes: String,
    val releaseUrl: String,
    val apkName: String,
    val apkUrl: String,
    val apkSizeBytes: Long,
    val publishedAt: String,
)

/** Semantic version with dotted numeric parts and an optional pre-release suffix. */
data class SemVer(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val prerelease: String? = null,
) : Comparable<SemVer> {
    override fun compareTo(other: SemVer): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)
        val left = prerelease
        val right = other.prerelease
        if (left == null && right == null) return 0
        if (left == null) return 1
        if (right == null) return -1
        val leftParts = left.split('.')
        val rightParts = right.split('.')
        for (index in 0 until maxOf(leftParts.size, rightParts.size)) {
            val a = leftParts.getOrNull(index) ?: return -1
            val b = rightParts.getOrNull(index) ?: return 1
            val aNumber = a.toIntOrNull()
            val bNumber = b.toIntOrNull()
            val result = when {
                aNumber != null && bNumber != null -> aNumber.compareTo(bNumber)
                aNumber != null -> -1
                bNumber != null -> 1
                else -> a.compareTo(b, ignoreCase = true)
            }
            if (result != 0) return result
        }
        return 0
    }

    companion object {
        private val Pattern = Regex(
            "^[vV]?(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?(?:-([0-9A-Za-z.-]+))?(?:\\+[0-9A-Za-z.-]+)?$",
        )

        fun parse(raw: String): SemVer? {
            val match = Pattern.matchEntire(raw.trim()) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
            val patch = match.groupValues[3].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
            val prerelease = match.groupValues[4].takeIf { it.isNotEmpty() }
            return SemVer(major, minor, patch, prerelease)
        }
    }
}

internal object UpdateReleaseParser {
    /** True when [tagName] names a stable version newer than [currentVersion]. */
    fun isNewer(currentVersion: String, tagName: String): Boolean {
        val current = SemVer.parse(currentVersion) ?: return false
        val candidate = SemVer.parse(tagName) ?: return false
        return candidate > current
    }

    /**
     * Picks the APK asset to download. Prefers a universal/muify-named APK and ignores checksum
     * sidecars; only HTTPS download URLs are accepted.
     */
    fun selectApk(assets: List<GitHubAssetDto>): GitHubAssetDto? {
        val apks = assets.filter { asset ->
            asset.name.endsWith(".apk", ignoreCase = true) &&
                asset.downloadUrl.startsWith("https://", ignoreCase = true)
        }
        return apks.firstOrNull { it.name.contains("universal", ignoreCase = true) }
            ?: apks.firstOrNull { it.name.contains("muify", ignoreCase = true) }
            ?: apks.firstOrNull()
    }

    /** Validates a GitHub release response and returns update details, or null when none applies. */
    fun parse(dto: GitHubReleaseDto, currentVersion: String): UpdateInfo? {
        if (dto.draft || dto.prerelease) return null
        if (!isNewer(currentVersion, dto.tagName)) return null
        val apk = selectApk(dto.assets) ?: return null
        val version = dto.tagName.trim().removePrefix("v").removePrefix("V")
        val notes = dto.body.trim().ifBlank { "Bug fixes and performance improvements." }
        val title = dto.name.trim().ifBlank { "Muify $version" }
        return UpdateInfo(
            version = version,
            tagName = dto.tagName.trim(),
            title = title,
            notes = notes,
            releaseUrl = dto.htmlUrl.trim().takeIf { it.startsWith("https://") } ?: "",
            apkName = apk.name,
            apkUrl = apk.downloadUrl,
            apkSizeBytes = apk.size.coerceAtLeast(0L),
            publishedAt = dto.publishedAt.trim(),
        )
    }
}
