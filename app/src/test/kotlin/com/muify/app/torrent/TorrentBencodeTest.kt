package com.muify.app.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrentBencodeTest {
    private fun str(value: String): String = value.length.toString() + ":" + value

    @Test
    fun extractsTrackersAndWebSeeds() {
        val torrent = "d" +
            str("announce") + str("http://tracker.example.org/announce") +
            str("announce-list") + "ll" + str("http://tracker.example.org/announce") + "el" + str("udp://tracker2.example:6969") + "ee" +
            str("url-list") + "l" + str("https://archive.org/download/") + str("/relative/items/") + "e" +
            str("httpseeds") + str("http://seed.example/file") +
            "e"
        val locators = TorrentBencode.locators(torrent.toByteArray())
        assertEquals(listOf("http://tracker.example.org/announce", "udp://tracker2.example:6969"), locators.trackers)
        assertEquals(listOf("https://archive.org/download/", "http://seed.example/file"), locators.urlSeeds)
    }

    @Test
    fun urlListAcceptsSingleString() {
        val torrent = "d" + str("url-list") + str("https://example.org/base/") + "e"
        val locators = TorrentBencode.locators(torrent.toByteArray())
        assertEquals(listOf("https://example.org/base/"), locators.urlSeeds)
        assertTrue(locators.trackers.isEmpty())
    }

    @Test
    fun malformedInputReturnsEmpty() {
        val locators = TorrentBencode.locators("not-bencode".toByteArray())
        assertTrue(locators.trackers.isEmpty() && locators.urlSeeds.isEmpty())
        assertTrue(TorrentBencode.locators(byteArrayOf()).urlSeeds.isEmpty())
    }
}
