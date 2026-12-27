package com.muify.app.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InternetArchiveSourceTest {
    @Test
    fun `parses archive lengths`() {
        assertEquals(276_000L, InternetArchiveSource.parseLengthMs("04:36"))
        assertEquals(276_870L, InternetArchiveSource.parseLengthMs("276.87"))
        assertEquals(3_723_000L, InternetArchiveSource.parseLengthMs("01:02:03"))
        assertEquals(0L, InternetArchiveSource.parseLengthMs(null))
        assertEquals(0L, InternetArchiveSource.parseLengthMs(""))
        assertEquals(0L, InternetArchiveSource.parseLengthMs("unknown"))
    }

    @Test
    fun `permissive license filter accepts cc by and cc0`() {
        assertTrue(InternetArchiveSource.isAllowedLicense("https://creativecommons.org/licenses/by/3.0/", true))
        assertTrue(InternetArchiveSource.isAllowedLicense("http://creativecommons.org/licenses/by/4.0/", true))
        assertTrue(InternetArchiveSource.isAllowedLicense("https://creativecommons.org/licenses/by-sa/4.0/", true))
        assertTrue(InternetArchiveSource.isAllowedLicense("https://creativecommons.org/publicdomain/zero/1.0/", true))
        assertTrue(InternetArchiveSource.isAllowedLicense("https://creativecommons.org/publicdomain/mark/1.0/", true))
    }

    @Test
    fun `permissive filter rejects nc nd and missing licenses but include mode allows them`() {
        val nc = "http://creativecommons.org/licenses/by-nc-sa/4.0/"
        val nd = "http://creativecommons.org/licenses/by-nd/4.0/"
        val ncNd = "http://creativecommons.org/licenses/by-nc-nd/3.0/"
        assertFalse(InternetArchiveSource.isAllowedLicense(nc, true))
        assertFalse(InternetArchiveSource.isAllowedLicense(nd, true))
        assertFalse(InternetArchiveSource.isAllowedLicense(ncNd, true))
        assertTrue(InternetArchiveSource.isAllowedLicense(nc, false))
        assertTrue(InternetArchiveSource.isAllowedLicense(nd, false))
        assertFalse(InternetArchiveSource.isAllowedLicense(null, false))
        assertFalse(InternetArchiveSource.isAllowedLicense("", false))
        assertFalse(InternetArchiveSource.isAllowedLicense("https://example.com/license", false))
    }

    @Test
    fun `license labels are human readable`() {
        assertEquals("CC0 1.0 (public domain)", InternetArchiveSource.licenseLabel("https://creativecommons.org/publicdomain/zero/1.0/"))
        assertEquals("Public Domain Mark", InternetArchiveSource.licenseLabel("https://creativecommons.org/publicdomain/mark/1.0/"))
        assertEquals("CC BY 4.0", InternetArchiveSource.licenseLabel("https://creativecommons.org/licenses/by/4.0/"))
        assertEquals("CC BY-SA 3.0", InternetArchiveSource.licenseLabel("http://creativecommons.org/licenses/by-sa/3.0/"))
        assertEquals("CC BY-NC 4.0", InternetArchiveSource.licenseLabel("http://creativecommons.org/licenses/by-nc/4.0/"))
        assertEquals("CC BY 3.0 US", InternetArchiveSource.licenseLabel("http://creativecommons.org/licenses/by/3.0/us/"))
        assertEquals("Licence not specified", InternetArchiveSource.licenseLabel(null))
    }

    @Test
    fun `cleans html and entities from text`() {
        assertEquals("Hello & World", InternetArchiveSource.cleanText("<p>Hello &amp; World</p>"))
        assertEquals("A - B", InternetArchiveSource.cleanText(" A   -   B "))
    }
}
