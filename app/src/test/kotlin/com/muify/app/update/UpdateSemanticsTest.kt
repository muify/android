package com.muify.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateSemanticsTest {
    @Test
    fun `semantic versions compare numerically and pre-releases sort before releases`() {
        assertTrue(SemVer.parse("1.2.0")!! > SemVer.parse("1.1.9")!!)
        assertTrue(SemVer.parse("1.10.0")!! > SemVer.parse("1.9.9")!!)
        assertTrue(SemVer.parse("v2.0.0")!! > SemVer.parse("1.99.99")!!)
        assertTrue(SemVer.parse("1.0.0")!! > SemVer.parse("1.0.0-beta.2")!!)
        assertTrue(SemVer.parse("1.0.0-beta.2")!! > SemVer.parse("1.0.0-beta.1")!!)
        assertEquals(0, SemVer.parse("1.2")!!.compareTo(SemVer.parse("1.2.0")!!))
        assertNull(SemVer.parse("latest"))
        assertFalse(UpdateReleaseParser.isNewer("1.0.0", "v1.0.0"))
        assertTrue(UpdateReleaseParser.isNewer("1.0.0", "v1.0.1"))
    }

    @Test
    fun `apk selection prefers universal and ignores checksums`() {
        val assets = listOf(
            GitHubAssetDto(name = "muify-1.1.0.apk.sha256", downloadUrl = "https://example.test/muify-1.1.0.apk.sha256"),
            GitHubAssetDto(name = "muify-arm64-1.1.0.apk", downloadUrl = "https://example.test/arm64.apk", size = 10),
            GitHubAssetDto(name = "muify-universal-1.1.0.apk", downloadUrl = "https://example.test/universal.apk", size = 20),
        )
        assertEquals("muify-universal-1.1.0.apk", UpdateReleaseParser.selectApk(assets)?.name)
        assertNull(UpdateReleaseParser.selectApk(assets.map { it.copy(downloadUrl = "http://insecure.test/x.apk") }))
    }

    @Test
    fun `release parsing accepts only stable newer releases with an apk asset`() {
        val dto = GitHubReleaseDto(
            tagName = "v1.2.0",
            name = "Muify 1.2.0",
            body = "Faster library sync\nBug fixes",
            htmlUrl = "https://github.com/muify/android/releases/tag/v1.2.0",
            assets = listOf(
                GitHubAssetDto(
                    name = "muify-universal-v1.2.0.apk",
                    downloadUrl = "https://github.com/muify/android/releases/download/v1.2.0/muify-universal-v1.2.0.apk",
                    size = 42_000_000L,
                    contentType = "application/vnd.android.package-archive",
                ),
            ),
        )
        val parsed = UpdateReleaseParser.parse(dto, "1.0.0")
        assertNotNull(parsed)
        assertEquals("1.2.0", parsed!!.version)
        assertEquals("v1.2.0", parsed.tagName)
        assertEquals("Muify 1.2.0", parsed.title)
        assertEquals("Faster library sync\nBug fixes", parsed.notes)
        assertEquals(42_000_000L, parsed.apkSizeBytes)

        assertNull("current version is not an update", UpdateReleaseParser.parse(dto, "1.2.0"))
        assertNull("draft releases are ignored", UpdateReleaseParser.parse(dto.copy(draft = true), "1.0.0"))
        assertNull("pre-releases are ignored", UpdateReleaseParser.parse(dto.copy(prerelease = true), "1.0.0"))
        assertNull("missing apk asset", UpdateReleaseParser.parse(dto.copy(assets = emptyList()), "1.0.0"))
    }

    @Test
    fun `release without notes uses a friendly default`() {
        val dto = GitHubReleaseDto(
            tagName = "1.1.0",
            assets = listOf(GitHubAssetDto(name = "muify.apk", downloadUrl = "https://example.test/muify.apk")),
        )
        val parsed = UpdateReleaseParser.parse(dto, "1.0.0")!!
        assertEquals("Muify 1.1.0", parsed.title)
        assertEquals("Bug fixes and performance improvements.", parsed.notes)
    }
}
