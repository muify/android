package com.muify.app.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrentSearchTest {
    @Test
    fun classifiesQualityTiersFromReleaseTitles() {
        assertEquals(TorrentQuality.HI_RES, TorrentQualityClassifier.classify("Northwind - Northern Skies (2017) [FLAC 24-96]"))
        assertEquals(TorrentQuality.HI_RES, TorrentQualityClassifier.classify("Northern Skies - Ocean Without A Shore [FLAC] (24bit-48kHz)"))
        assertEquals(TorrentQuality.HI_RES, TorrentQualityClassifier.classify("Album (2020) Hi-Res FLAC"))
        assertEquals(TorrentQuality.HI_RES, TorrentQualityClassifier.classify("Northwind - Far Lights (2010) [FLAC 24-48]"))
        assertEquals(TorrentQuality.OTHER, TorrentQualityClassifier.classify("Northwind - Night Tides (FLAC) Downloader.exe"))
        assertEquals(TorrentQuality.LOSSLESS, TorrentQualityClassifier.classify("Pink Floyd - Wish You Were Here [FLAC]"))
        assertEquals(TorrentQuality.HIGH, TorrentQualityClassifier.classify("Album 320kbps AAC"))
        assertEquals(TorrentQuality.MP3, TorrentQualityClassifier.classify("Album MP3 320"))
        assertEquals(TorrentQuality.OTHER, TorrentQualityClassifier.classify("Concert 1080p x264"))
    }

    @Test
    fun rankingPrefersLosslessEvenWithFewerSeeders() {
        val mp3 = hit("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "Album MP3 320", 400, TorrentQualityClassifier.classify("Album MP3 320"))
        val lossless = hit("bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb", "Album [FLAC]", 3, TorrentQualityClassifier.classify("Album [FLAC]"))
        val hires = hit("cccccccccccccccccccccccccccccccccccccccc", "Album [FLAC 24bit-96kHz]", 1, TorrentQualityClassifier.classify("Album [FLAC 24bit-96kHz]"))
        val ranked = TorrentQualityClassifier.rank(listOf(mp3, lossless, hires))
        assertEquals(listOf("cccccccccccccccccccccccccccccccccccccccc", "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"), ranked.map { it.infoHash })
    }

    @Test
    fun rankingDeduplicatesByInfoHash() {
        val duplicate = hit("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "Album MP3", 10, TorrentQuality.MP3)
        val ranked = TorrentQualityClassifier.rank(listOf(duplicate, duplicate.copy(providerName = "Other")))
        assertEquals(1, ranked.size)
        assertEquals("Torrents-CSV", ranked.first().providerName)
    }

    private fun hit(hash: String, title: String, seeders: Int, quality: TorrentQuality) = TorrentSearchHit(
        id = "torrents_csv:" + hash,
        providerId = TorrentsCsvProvider.ID,
        providerName = "Torrents-CSV",
        title = title,
        infoHash = hash,
        seeders = seeders,
        quality = quality,
    )
}

class TorrentSearchParserTest {
    @Test
    fun parsesTorrentsCsvJsonAndBuildsMagnet() {
        val body = """{"torrents":[{"infohash":"55848c9c8b49c3f23db84eb6cd30a06704367449","name":"Northwind - Northern Skies (2017) [FLAC 24-96]","size_bytes":1155358325,"created_unix":1673336572,"seeders":6,"leechers":2,"completed":13},{"infohash":"bad","name":"broken"}]}"""
        val hits = TorrentsCsvParser.parse(body) { 1700000000000L }
        assertEquals(1, hits.size)
        val hit = hits.first()
        assertEquals("55848c9c8b49c3f23db84eb6cd30a06704367449", hit.infoHash)
        assertEquals(TorrentQuality.HI_RES, hit.quality)
        assertEquals(6, hit.seeders)
        assertEquals(1155358325L, hit.sizeBytes)
        assertNotNull(hit.magnetUri)
        assertTrue(hit.magnetUri!!.startsWith("magnet:?xt=urn:btih:55848c9c8b49c3f23db84eb6cd30a06704367449&dn="))
        assertTrue(hit.magnetUri!!.contains("tracker.opentrackr.org"))
    }

    @Test
    fun parsesBt4gRssWithCdataAndSkipsVideo() {
        val hash = "b92acf7006dd8ce86587e7b468bc9e4219e16b9c"
        val body = "<rss><channel><item><title>Northern Skies (Northwind) - Ocean Without A Shore (2024) [FLAC] (24bit-48kHz)</title>" +
            "<link>magnet:?xt=urn:btih:" + hash + "&amp;dn=Weather+Systems&amp;tr=udp%3A%2F%2Ftracker.example%3A1337%2Fannounce</link>" +
            "<guid isPermaLink=\"true\">https://bt4gprx.com/magnet/abc</guid>" +
            "<pubDate>Thu,26 Sep 2024 20:12:25 -0000</pubDate>" +
            "<description><![CDATA[Northern Skies (Northwind) - Ocean Without a Shore<br>713.61MB<br>Audio<br>" + hash + "]]></description></item>" +
            "<item><title>Concert 1080p x264</title><link>magnet:?xt=urn:btih:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa</link>" +
            "<description><![CDATA[Concert<br>1.2GB<br>Video<br>aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa]]></description></item>" +
            "</channel></rss>"
        val hits = Bt4gRssParser.parse(body)
        assertEquals(1, hits.size)
        val hit = hits.first()
        assertEquals(hash, hit.infoHash)
        assertEquals(TorrentQuality.HI_RES, hit.quality)
        assertEquals("Audio", hit.category)
        assertEquals("https://bt4gprx.com/magnet/abc", hit.sourceUrl)
        assertTrue(hit.magnetUri!!.contains("&dn=Weather+Systems"))
        assertTrue(hit.magnetUri!!.contains("&tr="))
        assertEquals((713.61 * 1024 * 1024).toLong(), hit.sizeBytes)
        assertEquals(1727381545000L, hit.publishedAt)
    }
}


class KnabenParserTest {
    @Test
    fun parsesAudioRowsAndSkipsNonAudio() {
        val hash = "55848c9c8b49c3f23db84eb6cd30a06704367449"
        val body = "<table><tbody>" +
            "<tr data-id=\"" + hash + "\"><td><a>Audio</a> / <a>Lossless</a></td>" +
            "<td><a title=\"Northwind - Far Lights [FLAC 24-96]\" href=\"magnet:?xt=urn:btih:" + hash + "&amp;dn=Northwind\">Northwind</a></td>" +
            "<td title=\"1159641169 Bytes\">1.08 GB</td><td title=\"2023-01-10\">2023-01-10</td><td>6</td><td>2</td><td><a>The Pirate Bay</a></td></tr>" +
            "<tr data-id=\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\"><td><a>Video</a> / <a>Movies</a></td>" +
            "<td><a title=\"Some Movie 1080p\" href=\"magnet:?xt=urn:btih:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\">Movie</a></td>" +
            "<td title=\"1000 Bytes\">1 KB</td><td title=\"2023-01-10\">2023-01-10</td><td>9</td><td>1</td><td><a>TPB</a></td></tr>" +
            "</tbody></table>"
        val hits = KnabenHtmlParser.parse(body)
        assertEquals(1, hits.size)
        val hit = hits.first()
        assertEquals(hash, hit.infoHash)
        assertEquals("Northwind - Far Lights [FLAC 24-96]", hit.title)
        assertEquals(TorrentQuality.HI_RES, hit.quality)
        assertEquals(6, hit.seeders)
        assertEquals(2, hit.leechers)
        assertEquals(1159641169L, hit.sizeBytes)
        assertTrue(hit.magnetUri!!.contains("dn=Northwind"))
        assertEquals("Audio / Lossless", hit.category)
    }

    @Test
    fun rankingDropsExecutablesAndVideo() {
        val good = TorrentSearchHit("knaben:1", "knaben", "Knaben", "Northwind - Northern Skies [FLAC 24-96]", "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb", seeders = 4, quality = TorrentQuality.HI_RES)
        val exe = TorrentSearchHit("bt4g:2", "bt4g", "BT4G", "northwind---alternative-4-1998-eac-flac - Downloader.exe", "cccccccccccccccccccccccccccccccccccccccc", seeders = 99, quality = TorrentQuality.LOSSLESS)
        val video = TorrentSearchHit("bt4g:3", "bt4g", "BT4G", "Concert 1080p x264", "dddddddddddddddddddddddddddddddddddddddd", quality = TorrentQuality.OTHER)
        val ranked = TorrentQualityClassifier.rank(listOf(exe, video, good))
        assertEquals(listOf("bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"), ranked.map { it.infoHash })
    }
}

class ApibayParserTest {
    @Test
    fun parsesApibayEntriesAndSkipsEmptyResults() {
        val hash = "55848C9C8B49C3F23DB84EB6CD30A06704367449"
        val body = """[{"id":"65202173","name":"Northwind - Northern Skies (2017) [FLAC 24-96]","info_hash":"55848C9C8B49C3F23DB84EB6CD30A06704367449","leechers":"1","seeders":"6","size":"1159641169","added":"1673308800","category":"100","num_files":"12","status":"vip","username":"uploader"},{"id":"0","name":"No results returned","info_hash":"0000000000000000000000000000000000000000","leechers":"0","seeders":"0","size":"0","added":"0","category":"0"}]"""
        val hits = ApibayJsonParser.parse(body)
        assertEquals(1, hits.size)
        val hit = hits.first()
        assertEquals(hash.lowercase(), hit.infoHash)
        assertEquals(TorrentQuality.HI_RES, hit.quality)
        assertEquals(6, hit.seeders)
        assertEquals(1, hit.leechers)
        assertEquals(1159641169L, hit.sizeBytes)
        assertEquals("https://thepiratebay.org/description.php?id=65202173", hit.sourceUrl)
        assertTrue(hit.magnetUri!!.startsWith("magnet:?xt=urn:btih:" + hash.lowercase()))
    }
}
