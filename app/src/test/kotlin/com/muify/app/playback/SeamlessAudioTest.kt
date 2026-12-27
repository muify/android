package com.muify.app.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class SeamlessAudioTest {
    private val centerGain = sqrt(0.5f)

    private fun left(coeffs: FloatArray, input: Int): Float =
        SeamlessAudio.coefficientAt(coeffs, input, SeamlessAudio.OUTPUT_LEFT)

    private fun right(coeffs: FloatArray, input: Int): Float =
        SeamlessAudio.coefficientAt(coeffs, input, SeamlessAudio.OUTPUT_RIGHT)

    private fun assertNear(expected: Float, actual: Float, tolerance: Float = 1e-4f) {
        assertEquals(expected.toDouble(), actual.toDouble(), tolerance.toDouble())
    }

    @Test
    fun `target output format is 48khz stereo`() {
        assertEquals(48_000, SeamlessAudio.TARGET_SAMPLE_RATE_HZ)
        assertEquals(2, SeamlessAudio.TARGET_CHANNEL_COUNT)
    }

    @Test
    fun `mono duplicates into both stereo channels`() {
        val coeffs = SeamlessAudio.stereoDownmixCoefficients(1)
        assertEquals(2, coeffs.size)
        assertTrue(coeffs.contentEquals(floatArrayOf(1f, 1f)))
        assertNear(1f, left(coeffs, 0))
        assertNear(1f, right(coeffs, 0))
    }

    @Test
    fun `stereo is an identity matrix`() {
        val coeffs = SeamlessAudio.stereoDownmixCoefficients(2)
        assertEquals(4, coeffs.size)
        // Media3 layout: [input * 2 + output], output 0 = left, output 1 = right.
        assertTrue(coeffs.contentEquals(floatArrayOf(1f, 0f, 0f, 1f)))
        assertNear(1f, left(coeffs, 0))
        assertNear(0f, right(coeffs, 0))
        assertNear(0f, left(coeffs, 1))
        assertNear(1f, right(coeffs, 1))
    }

    @Test
    fun `three channel layout folds center to both sides`() {
        val coeffs = SeamlessAudio.stereoDownmixCoefficients(3)
        assertEquals(6, coeffs.size)
        assertNear(1f, left(coeffs, 0))
        assertNear(0f, right(coeffs, 0))
        assertNear(0f, left(coeffs, 1))
        assertNear(1f, right(coeffs, 1))
        assertNear(centerGain, left(coeffs, 2))
        assertNear(centerGain, right(coeffs, 2))
    }

    @Test
    fun `quad channels keep left and right surrounds on their own side`() {
        val coeffs = SeamlessAudio.stereoDownmixCoefficients(4)
        assertEquals(8, coeffs.size)
        assertNear(centerGain, left(coeffs, 2))
        assertNear(0f, right(coeffs, 2))
        assertNear(0f, left(coeffs, 3))
        assertNear(centerGain, right(coeffs, 3))
    }

    @Test
    fun `five channel layout mixes center and surrounds without lfe`() {
        val coeffs = SeamlessAudio.stereoDownmixCoefficients(5)
        assertEquals(10, coeffs.size)
        assertNear(centerGain, left(coeffs, 2))
        assertNear(centerGain, right(coeffs, 2))
        assertNear(centerGain, left(coeffs, 3))
        assertNear(0f, right(coeffs, 3))
        assertNear(0f, left(coeffs, 4))
        assertNear(centerGain, right(coeffs, 4))
    }

    @Test
    fun `five point one downmix has fronts center lfe and surrounds`() {
        val coeffs = SeamlessAudio.stereoDownmixCoefficients(6)
        assertEquals(12, coeffs.size)

        // L, R fronts stay on their own side at full level.
        assertNear(1f, left(coeffs, 0))
        assertNear(0f, right(coeffs, 0))
        assertNear(0f, left(coeffs, 1))
        assertNear(1f, right(coeffs, 1))

        // Center feeds both sides at -3 dB.
        assertNear(centerGain, left(coeffs, 2))
        assertNear(centerGain, right(coeffs, 2))

        // LFE is present but quieter on both sides.
        assertNear(0.5f, left(coeffs, 3))
        assertNear(0.5f, right(coeffs, 3))

        // Back left / back right stay on their own side.
        assertNear(centerGain, left(coeffs, 4))
        assertNear(0f, right(coeffs, 4))
        assertNear(0f, left(coeffs, 5))
        assertNear(centerGain, right(coeffs, 5))

        assertMatrixSanity(coeffs, 6)
    }

    @Test
    fun `seven channel layout splits back center equally`() {
        val coeffs = SeamlessAudio.stereoDownmixCoefficients(7)
        assertEquals(14, coeffs.size)
        assertNear(0.5f, left(coeffs, 4))
        assertNear(0.5f, right(coeffs, 4))
        assertNear(centerGain, left(coeffs, 5))
        assertNear(0f, right(coeffs, 5))
        assertNear(0f, left(coeffs, 6))
        assertNear(centerGain, right(coeffs, 6))
        assertMatrixSanity(coeffs, 7)
    }

    @Test
    fun `seven point one downmix maps back and side surrounds to their side`() {
        val coeffs = SeamlessAudio.stereoDownmixCoefficients(8)
        assertEquals(16, coeffs.size)

        assertNear(1f, left(coeffs, 0))
        assertNear(0f, right(coeffs, 0))
        assertNear(0f, left(coeffs, 1))
        assertNear(1f, right(coeffs, 1))
        assertNear(centerGain, left(coeffs, 2))
        assertNear(centerGain, right(coeffs, 2))
        assertNear(0.5f, left(coeffs, 3))
        assertNear(0.5f, right(coeffs, 3))

        // Back left/right (4, 5) and side left/right (6, 7).
        assertNear(centerGain, left(coeffs, 4))
        assertNear(0f, right(coeffs, 4))
        assertNear(0f, left(coeffs, 5))
        assertNear(centerGain, right(coeffs, 5))
        assertNear(centerGain, left(coeffs, 6))
        assertNear(0f, right(coeffs, 6))
        assertNear(0f, left(coeffs, 7))
        assertNear(centerGain, right(coeffs, 7))

        assertMatrixSanity(coeffs, 8)
    }

    @Test
    fun `fallback layouts above eight channels fold conservatively into both sides`() {
        for (channels in (SeamlessAudio.EXPLICIT_LAYOUT_MAX_CHANNELS + 1)..SeamlessAudio.MAX_INPUT_CHANNELS) {
            val coeffs = SeamlessAudio.stereoDownmixCoefficients(channels)
            assertEquals(channels * 2, coeffs.size)

            // Front left and right remain anchored to their own side.
            assertNear(1f, left(coeffs, 0))
            assertNear(0f, right(coeffs, 0))
            assertNear(0f, left(coeffs, 1))
            assertNear(1f, right(coeffs, 1))

            // LFE (index 3) stays quieter; every other channel is split equally.
            assertNear(0.5f, left(coeffs, 3))
            assertNear(0.5f, right(coeffs, 3))
            for (input in 2 until channels) {
                if (input == 3) continue
                assertNear(0.5f, left(coeffs, input))
                assertNear(0.5f, right(coeffs, input))
            }
            assertMatrixSanity(coeffs, channels)
        }
    }

    @Test
    fun `every supported channel count yields a valid stereo matrix`() {
        for (channels in 1..SeamlessAudio.MAX_INPUT_CHANNELS) {
            val coeffs = SeamlessAudio.stereoDownmixCoefficients(channels)
            assertEquals("length for $channels channels", channels * 2, coeffs.size)
            assertMatrixSanity(coeffs, channels)

            // Every input channel contributes to at least one output channel.
            for (input in 0 until channels) {
                assertTrue(
                    "channel $input of $channels is silent",
                    left(coeffs, input) > 0f || right(coeffs, input) > 0f,
                )
            }
            // Left and right both receive signal.
            assertTrue(coeffs.any { it > 0f })
            assertTrue((0 until channels).any { left(coeffs, it) > 0f })
            assertTrue((0 until channels).any { right(coeffs, it) > 0f })
        }
    }

    @Test
    fun `unsupported channel counts are rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            SeamlessAudio.stereoDownmixCoefficients(0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SeamlessAudio.stereoDownmixCoefficients(-2)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SeamlessAudio.stereoDownmixCoefficients(SeamlessAudio.MAX_INPUT_CHANNELS + 1)
        }
    }

    @Test
    fun `coefficient indexing matches media3 channel mixing matrix layout`() {
        // Media3 reads coefficients[inputChannel * outputChannelCount + outputChannel].
        val coeffs = SeamlessAudio.stereoDownmixCoefficients(6)
        val outputCount = SeamlessAudio.TARGET_CHANNEL_COUNT
        assertNear(centerGain, coeffs[2 * outputCount + 0])
        assertNear(centerGain, coeffs[2 * outputCount + 1])
        assertNear(0.5f, coeffs[3 * outputCount + 0])
        assertNear(0.5f, coeffs[3 * outputCount + 1])
        assertNear(0f, coeffs[4 * outputCount + 1])
    }

    private fun assertMatrixSanity(coeffs: FloatArray, channels: Int) {
        assertEquals(channels * SeamlessAudio.TARGET_CHANNEL_COUNT, coeffs.size)
        for (value in coeffs) {
            assertTrue("coefficient must be finite: $value", value.isFinite())
            assertTrue("coefficient must be non-negative: $value", value >= 0f)
            assertTrue("coefficient must stay at or below unity: $value", value <= 1f)
        }
    }

    @Test
    fun `scaleFrames converts between input and target rates`() {
        assertEquals(0L, SeamlessAudio.scaleFrames(0L, 44_100, 48_000))
        assertEquals(0L, SeamlessAudio.scaleFrames(-10L, 44_100, 48_000))
        assertEquals(0L, SeamlessAudio.scaleFrames(100L, 0, 48_000))
        assertEquals(0L, SeamlessAudio.scaleFrames(100L, 44_100, -1))
        assertEquals(1234L, SeamlessAudio.scaleFrames(1234L, 48_000, 48_000))
        // 441 frames at 44.1 kHz is exactly 10 ms, i.e. 480 frames at 48 kHz.
        assertEquals(480L, SeamlessAudio.scaleFrames(441L, 44_100, 48_000))
        // 44,100 input frames = 1 s at 44.1 kHz -> 48,000 output frames.
        assertEquals(48_000L, SeamlessAudio.scaleFrames(44_100L, 44_100, 48_000))
        // Nearest-integer rounding for non-exact ratios.
        assertEquals(1L, SeamlessAudio.scaleFrames(1L, 44_100, 48_000))
        assertEquals(1L, SeamlessAudio.scaleFrames(1L, 48_000, 44_100))
        assertEquals(2L, SeamlessAudio.scaleFrames(2L, 48_000, 44_100))
        assertEquals(9L, SeamlessAudio.scaleFrames(10L, 48_000, 44_100))
    }
}
