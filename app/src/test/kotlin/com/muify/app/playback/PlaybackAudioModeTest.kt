package com.muify.app.playback

import androidx.media3.common.C
import com.muify.app.model.Settings
import com.muify.app.model.Track
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackAudioModeTest {
    @Test
    fun `enabled lossless setting selects the native float output path`() {
        val mode = PlaybackAudioMode.fromLosslessAudio(true)

        assertEquals(PlaybackAudioMode.LOSSLESS, mode)
        assertTrue(mode.enableFloatOutput)
        assertFalse(mode.usesSeamlessProcessorChain)
        assertNull(mode.forcedSampleRateHz)
        assertFalse(mode.trimsEdgeSilence)
    }

    @Test
    fun `disabled lossless setting keeps the normalized seamless pipeline`() {
        val mode = PlaybackAudioMode.fromLosslessAudio(false)

        assertEquals(PlaybackAudioMode.NORMALIZED_SEAMLESS, mode)
        assertFalse(mode.enableFloatOutput)
        assertTrue(mode.usesSeamlessProcessorChain)
        assertEquals(SeamlessAudio.TARGET_SAMPLE_RATE_HZ, mode.forcedSampleRateHz)
        assertEquals(48_000, mode.forcedSampleRateHz)
        assertTrue(mode.trimsEdgeSilence)
    }

    @Test
    fun `default settings enable lossless audio`() {
        assertTrue(Settings().losslessAudio)
        assertEquals(
            PlaybackAudioMode.LOSSLESS,
            PlaybackAudioMode.fromLosslessAudio(Settings().losslessAudio),
        )
    }

    @Test
    fun `legacy settings json without the lossless field defaults to enabled`() {
        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
        val legacy = """
            {
              "downloadOverWifiOnly": true,
              "downloadQuality": "high",
              "gaplessPlayback": true,
              "normalizeVolume": false,
              "autoplaySimilar": false,
              "includeRestrictedLicenses": false,
              "autoEnrichOnImport": true,
              "torrentsEnabled": false,
              "lastOpenedAt": 0
            }
        """.trimIndent()

        val decoded = json.decodeFromString<Settings>(legacy)

        assertTrue(decoded.losslessAudio)
    }

    @Test
    fun `lossless setting round-trips when disabled`() {
        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        val encoded = json.encodeToString(Settings(losslessAudio = false))

        assertTrue(encoded.contains("\"losslessAudio\":false"))
        assertFalse(json.decodeFromString<Settings>(encoded).losslessAudio)
    }

    @Test
    fun `float decoder output is requested only for high-resolution FLAC`() {
        val lossless = PlaybackAudioMode.LOSSLESS
        assertTrue(lossless.requestsFloatOutputFor("audio/flac", C.ENCODING_PCM_24BIT))
        assertTrue(lossless.requestsFloatOutputFor("audio/flac", C.ENCODING_PCM_32BIT))
        assertTrue(lossless.requestsFloatOutputFor("audio/flac", C.ENCODING_PCM_24BIT_BIG_ENDIAN))
        assertTrue(lossless.requestsFloatOutputFor("audio/flac", C.ENCODING_PCM_32BIT_BIG_ENDIAN))

        assertFalse(lossless.requestsFloatOutputFor("audio/flac", C.ENCODING_PCM_16BIT))
        assertFalse(lossless.requestsFloatOutputFor("audio/flac", C.ENCODING_PCM_8BIT))

        val unsupported = listOf(
            "audio/alac" to C.ENCODING_PCM_24BIT,
            "audio/mpeg" to C.ENCODING_PCM_16BIT,
            "audio/mp4a-latm" to C.ENCODING_PCM_16BIT,
            "audio/opus" to C.ENCODING_PCM_16BIT,
            "audio/raw" to C.ENCODING_PCM_24BIT,
            "audio/ac3" to C.ENCODING_PCM_16BIT,
            null to C.ENCODING_PCM_24BIT,
        )
        for ((mime, encoding) in unsupported) {
            assertFalse(
                "Unexpected float request for $mime/$encoding",
                lossless.requestsFloatOutputFor(mime, encoding),
            )
        }

        val normalized = PlaybackAudioMode.NORMALIZED_SEAMLESS
        assertFalse(normalized.requestsFloatOutputFor("audio/flac", C.ENCODING_PCM_24BIT))
        assertFalse(normalized.switchesToSixteenBitPcmFor("audio/flac"))
    }

    @Test
    fun `lossy and FLAC codecs switch to the 16-bit path while ALAC is left native`() {
        val lossless = PlaybackAudioMode.LOSSLESS
        for (mime in listOf("audio/flac", "audio/mpeg", "audio/mp4a-latm", "audio/opus", "audio/vorbis", "audio/ac3")) {
            assertTrue("Expected 16-bit path for $mime", lossless.switchesToSixteenBitPcmFor(mime))
        }
        for (mime in listOf("audio/alac", "audio/raw", "audio/wav", "video/mp4", null)) {
            assertFalse("Unexpected 16-bit switch for $mime", lossless.switchesToSixteenBitPcmFor(mime))
        }
    }

    @Test
    fun `queue policy keeps lossless for uniform queues and selects medley for mixed formats`() {
        assertEquals(PlaybackAudioMode.LOSSLESS, PlaybackQueuePolicy.effectiveMode(true, emptyList()))
        assertEquals(PlaybackAudioMode.LOSSLESS, PlaybackQueuePolicy.effectiveMode(true, listOf("flac", "flac")))
        assertEquals(PlaybackAudioMode.LOSSLESS, PlaybackQueuePolicy.effectiveMode(true, listOf("unknown", "unknown")))
        assertEquals(
            PlaybackAudioMode.NORMALIZED_SEAMLESS,
            PlaybackQueuePolicy.effectiveMode(true, listOf("flac", "mp3")),
        )
        assertEquals(
            PlaybackAudioMode.NORMALIZED_SEAMLESS,
            PlaybackQueuePolicy.effectiveMode(false, listOf("flac", "flac")),
        )
        assertEquals(
            PlaybackAudioMode.NORMALIZED_SEAMLESS,
            PlaybackQueuePolicy.effectiveMode(false, emptyList()),
        )
    }

    @Test
    fun `format signatures normalize extensions and MIME content types`() {
        assertEquals("flac", PlaybackQueuePolicy.formatSignature("audio/Song.FLAC", null))
        assertEquals("mp3", PlaybackQueuePolicy.formatSignature("audio/song.mp3", null))
        assertEquals("flac", PlaybackQueuePolicy.formatSignature("audio/song.flac?x=1", null))
        assertEquals("m4a", PlaybackQueuePolicy.formatSignature("audio/song.m4b", null))
        assertEquals("ogg", PlaybackQueuePolicy.formatSignature("audio/song.oga", null))
        assertEquals("m4a", PlaybackQueuePolicy.formatSignature(null, "audio/mp4"))
        assertEquals("flac", PlaybackQueuePolicy.formatSignature(null, "audio/flac"))
        assertEquals("mp3", PlaybackQueuePolicy.formatSignature(null, "audio/mpeg; charset=binary"))
        assertEquals("aac", PlaybackQueuePolicy.formatSignature(null, "audio/aac"))
        assertEquals("unknown", PlaybackQueuePolicy.formatSignature(null, null))
        assertEquals("unknown", PlaybackQueuePolicy.formatSignature("", "application/octet-stream"))

        val track = Track(id = "t1", title = "Song", audioPath = "audio/song.flac")
        assertEquals("flac", PlaybackQueuePolicy.formatSignature(track))
        val cloudTrack = Track(id = "c1", title = "Cloud", cloudContentType = "audio/flac")
        assertEquals("flac", PlaybackQueuePolicy.formatSignature(cloudTrack))
        val unknownCloud = Track(id = "c2", title = "Cloud", cloudContentType = "application/octet-stream")
        assertEquals("unknown", PlaybackQueuePolicy.formatSignature(unknownCloud))
    }
}
