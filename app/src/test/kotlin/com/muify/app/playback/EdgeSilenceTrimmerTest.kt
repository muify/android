package com.muify.app.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class EdgeSilenceTrimmerTest {
    private val sampleRate = 1000 // 1 ms == 1 frame keeps arithmetic exact.
    private val channels = 2

    private fun core(
        threshold: Int = EdgeSilenceTrimmerCore.DEFAULT_THRESHOLD_LEVEL,
        maxTrailingBufferMs: Int = EdgeSilenceTrimmerCore.DEFAULT_MAX_TRAILING_BUFFER_MS,
    ) = EdgeSilenceTrimmerCore(
        channelCount = channels,
        sampleRate = sampleRate,
        thresholdLevel = threshold,
        maxTrailingBufferMs = maxTrailingBufferMs,
    )

    /** Builds interleaved 16-bit stereo PCM from (frames, signed amplitude) segments. */
    private fun pcm(vararg segments: Pair<Int, Int>): ByteArray {
        val frames = segments.sumOf { it.first }
        val buffer = ByteBuffer.allocate(frames * channels * 2).order(ByteOrder.LITTLE_ENDIAN)
        var sampleIndex = 0
        for ((count, amplitude) in segments) {
            repeat(count) {
                val value = if (amplitude == 0) 0 else if (sampleIndex % 2 == 0) amplitude else -amplitude
                repeat(channels) { buffer.putShort(value.toShort()) }
                sampleIndex++
            }
        }
        return buffer.array()
    }

    private data class Result(
        val output: ByteArray,
        val skipped: Long,
        val skippedLeading: Long,
        val skippedTrailing: Long,
        val started: Boolean,
    ) {
        val outputFrames: Int get() = output.size / 4
    }

    private fun run(
        core: EdgeSilenceTrimmerCore,
        input: ByteArray,
        chunkFrames: Int = Int.MAX_VALUE,
    ): Result {
        val out = ByteArrayOutputStream()
        val frameBytes = core.frameSize
        val chunkBytes = if (chunkFrames == Int.MAX_VALUE) input.size else chunkFrames * frameBytes
        var offset = 0
        while (offset < input.size) {
            val length = minOf(chunkBytes, input.size - offset)
            core.process(input, offset, length) { buf, start, count -> out.write(buf, start, count) }
            offset += length
        }
        core.finish { buf, start, count -> out.write(buf, start, count) }
        return Result(
            output = out.toByteArray(),
            skipped = core.skippedFrames,
            skippedLeading = core.skippedLeadingFrames,
            skippedTrailing = core.skippedTrailingFrames,
            started = core.started,
        )
    }

    @Test
    fun `leading silence is trimmed completely so medley boundaries have no gap`() {
        val result = run(core(), pcm(100 to 0, 50 to 1000))
        assertEquals(50, result.outputFrames)
        assertEquals(100L, result.skipped)
        assertEquals(100L, result.skippedLeading)
        assertEquals(0L, result.skippedTrailing)
        assertTrue(result.started)
        // The stream begins directly on the first audible frame, with no silent pre-roll inserted.
        val out = ByteBuffer.wrap(result.output).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(1000, out.getShort(0).toInt())
    }

    @Test
    fun `trailing silence is trimmed to the tail`() {
        val result = run(core(), pcm(50 to 1000, 300 to 0))
        assertEquals(50 + 35, result.outputFrames)
        assertEquals(265L, result.skipped)
        assertEquals(0L, result.skippedLeading)
        assertEquals(265L, result.skippedTrailing)
    }

    @Test
    fun `short trailing silence below the minimum is preserved`() {
        val result = run(core(), pcm(50 to 1000, 60 to 0))
        assertEquals(110, result.outputFrames)
        assertEquals(0L, result.skipped)
    }

    @Test
    fun `internal pauses are preserved exactly while edges are trimmed`() {
        val result = run(core(), pcm(40 to 1000, 250 to 0, 40 to 1000, 200 to 0))
        // 40 tone + 250 internal silence + 40 tone + 35 kept tail
        assertEquals(365, result.outputFrames)
        assertEquals(165L, result.skipped)
        assertEquals(0L, result.skippedLeading)
        assertEquals(165L, result.skippedTrailing)
        // The 250 frames of internal silence are all present between the two tones.
        val out = ByteBuffer.wrap(result.output).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(-1000, out.getShort(39 * 4).toInt())
        assertEquals(0, out.getShort(40 * 4).toInt())
        assertEquals(0, out.getShort(289 * 4).toInt())
        assertEquals(1000, out.getShort(290 * 4).toInt())
    }

    @Test
    fun `quiet edges below the threshold are trimmed and quiet tails shortened`() {
        val result = run(core(), pcm(100 to 100, 30 to 1000, 150 to 100))
        // 30 tone + 35 tail; 100 below threshold acts as silence on both edges.
        assertEquals(65, result.outputFrames)
        assertEquals(100L, result.skippedLeading)
        assertEquals(115L, result.skippedTrailing)
    }

    @Test
    fun `threshold boundary is conservative - equal counts as silence and above counts as sound`() {
        val threshold = 412
        val equal = run(core(threshold = threshold), pcm(80 to 412, 20 to 1000))
        assertEquals(20, equal.outputFrames)
        assertEquals(80L, equal.skippedLeading)

        val above = run(core(threshold = threshold), pcm(80 to 413, 20 to 1000))
        // First frame is already audible, so no leading frames are dropped.
        assertEquals(100, above.outputFrames)
        assertEquals(0L, above.skipped)
    }

    @Test
    fun `only one audible channel is enough to keep a frame`() {
        val input = ByteBuffer.allocate(120 * 4).order(ByteOrder.LITTLE_ENDIAN)
        repeat(100) {
            input.putShort(0) // L silent
            input.putShort(1000) // R audible
        }
        repeat(20) {
            input.putShort(0)
            input.putShort(0)
        }
        val result = run(core(), input.array())
        // 100 frames from the first audible frame, 20 trailing trimmed to 35? 20 < 120 so kept.
        assertEquals(120, result.outputFrames)
        assertEquals(0L, result.skipped)
    }

    @Test
    fun `chunking does not change output or skip counts`() {
        val input = pcm(100 to 0, 80 to 1000, 250 to 0, 60 to 1000, 400 to 0)
        val whole = run(core(), input)
        for (chunkFrames in listOf(1, 2, 7, 23, 257)) {
            val chunked = run(core(), input, chunkFrames)
            assertArrayEquals("mismatch for chunk $chunkFrames", whole.output, chunked.output)
            assertEquals(whole.skipped, chunked.skipped)
            assertEquals(whole.skippedLeading, chunked.skippedLeading)
            assertEquals(whole.skippedTrailing, chunked.skippedTrailing)
        }
    }

    @Test
    fun `empty stream emits nothing and reports no skips`() {
        val result = run(core(), ByteArray(0))
        assertEquals(0, result.outputFrames)
        assertEquals(0L, result.skipped)
        assertFalse(result.started)
    }

    @Test
    fun `all-silent stream emits nothing and reports every frame skipped`() {
        val result = run(core(), pcm(500 to 0))
        assertEquals(0, result.outputFrames)
        assertEquals(500L, result.skippedLeading)
        assertFalse(result.started)
    }

    @Test
    fun `very long trailing silence is flushed when the bounded buffer fills`() {
        val limited = core(maxTrailingBufferMs = 200)
        val result = run(limited, pcm(50 to 1000, 500 to 0))
        // 50 tone + 400 flushed live (two full buffers) + 35 kept tail; final 65 skipped.
        assertEquals(50 + 400 + 35, result.outputFrames)
        assertEquals(65L, result.skippedTrailing)
    }

    @Test
    fun `audio processor emits direct native-order pcm for downstream resampling`() {
        val processor = EdgeSilenceAudioProcessor()
        val format = AudioProcessor.AudioFormat(sampleRate, channels, C.ENCODING_PCM_16BIT)
        assertEquals(format, processor.configure(format))
        val input = pcm(30 to 0, 20 to 1000, 30 to 0)
        val collected = ByteArrayOutputStream()
        var offset = 0
        // Feed small chunks to exercise carry/frame alignment like the sink does.
        while (offset < input.size) {
            val length = minOf(12, input.size - offset)
            val buffer = ByteBuffer.wrap(input, offset, length).order(ByteOrder.LITTLE_ENDIAN)
            processor.queueInput(buffer)
            val out = processor.getOutput()
            if (out.hasRemaining()) {
                // Media3 AudioTrack requires direct buffers and Sonic reads native order shorts.
                assertTrue("processor output must be direct", out.isDirect)
                assertEquals(ByteOrder.nativeOrder(), out.order())
                val bytes = ByteArray(out.remaining())
                out.get(bytes)
                collected.write(bytes)
            }
            offset += length
        }
        processor.queueEndOfStream()
        val tail = processor.getOutput()
        if (tail.hasRemaining()) {
            assertTrue(tail.isDirect)
            assertEquals(ByteOrder.nativeOrder(), tail.order())
            val bytes = ByteArray(tail.remaining())
            tail.get(bytes)
            collected.write(bytes)
        }
        assertTrue(processor.isEnded())
        val expected = run(core(), input)
        assertArrayEquals(expected.output, collected.toByteArray())
        // Little-endian sample check: the first audible frame (1000) must not be byte-swapped.
        val outShort = ByteBuffer.wrap(collected.toByteArray()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        var sawTone = false
        while (outShort.hasRemaining()) {
            if (outShort.get().toInt() == 1000) {
                sawTone = true
                break
            }
        }
        assertTrue("expected unswapped PCM sample 1000 in processor output", sawTone)
    }

    @Test
    fun `trimmer followed by sonic resampler preserves sample values`() {
        val rate = 44_100
        val targetRate = 48_000
        val frames = 4_800
        val input = ByteBuffer.allocate((rate / 10 + 2 * frames) * 4).order(ByteOrder.LITTLE_ENDIAN)
        repeat(rate / 10) { input.putShort(0); input.putShort(0) }
        repeat(frames) { input.putShort(1000); input.putShort(-1000) }
        repeat(frames) { input.putShort(0); input.putShort(0) }
        val pcmBytes = input.array()

        val trimmer = EdgeSilenceAudioProcessor()
        val sonic = SonicAudioProcessor().apply { setOutputSampleRateHz(targetRate) }
        val format = AudioProcessor.AudioFormat(rate, channels, C.ENCODING_PCM_16BIT)
        val trimmerFormat = trimmer.configure(format)
        trimmer.flush()
        assertEquals(AudioProcessor.AudioFormat(targetRate, channels, C.ENCODING_PCM_16BIT), sonic.configure(trimmerFormat))
        sonic.flush()

        val out = ByteArrayOutputStream()
        var offset = 0
        val chunk = 4096
        while (offset < pcmBytes.size) {
            val length = minOf(chunk, pcmBytes.size - offset)
            val buf = ByteBuffer.wrap(pcmBytes, offset, length).order(ByteOrder.LITTLE_ENDIAN)
            trimmer.queueInput(buf)
            drain(trimmer, sonic, out)
            offset += length
        }
        trimmer.queueEndOfStream()
        drain(trimmer, sonic, out)
        sonic.queueEndOfStream()
        drain(sonic, null, out)

        val shorts = ByteBuffer.wrap(out.toByteArray()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        var sawPositive = false
        var sawNegative = false
        while (shorts.hasRemaining()) {
            val sample = shorts.get().toInt()
            if (sample == 1000) sawPositive = true
            if (sample == -1000) sawNegative = true
        }
        assertTrue("expected unswapped +1000 sample after resampling", sawPositive)
        assertTrue("expected unswapped -1000 sample after resampling", sawNegative)
    }

    private fun drain(
        upstream: AudioProcessor,
        downstream: AudioProcessor?,
        out: ByteArrayOutputStream,
    ) {
        while (true) {
            val chunk = upstream.getOutput()
            if (!chunk.hasRemaining()) break
            if (downstream == null) {
                val bytes = ByteArray(chunk.remaining())
                chunk.get(bytes)
                out.write(bytes)
            } else {
                while (chunk.hasRemaining()) {
                    downstream.queueInput(chunk)
                    val downstreamOut = downstream.getOutput()
                    if (downstreamOut.hasRemaining()) {
                        val bytes = ByteArray(downstreamOut.remaining())
                        downstreamOut.get(bytes)
                        out.write(bytes)
                    }
                }
                val extra = downstream.getOutput()
                if (extra.hasRemaining()) {
                    val bytes = ByteArray(extra.remaining())
                    extra.get(bytes)
                    out.write(bytes)
                }
            }
        }
    }

    @Test
    fun `finish is idempotent`() {
        val trimmer = core()
        val out = ByteArrayOutputStream()
        trimmer.process(pcm(20 to 0, 20 to 1000)) { b, o, l -> out.write(b, o, l) }
        trimmer.finish { b, o, l -> out.write(b, o, l) }
        val sizeAfterFirst = out.size()
        val skippedAfterFirst = trimmer.skippedFrames
        trimmer.finish { b, o, l -> out.write(b, o, l) }
        assertEquals(sizeAfterFirst, out.size())
        assertEquals(skippedAfterFirst, trimmer.skippedFrames)
    }
}
