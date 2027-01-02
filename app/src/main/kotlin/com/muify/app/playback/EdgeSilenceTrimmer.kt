package com.muify.app.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Streaming boundary-silence trimmer for interleaved 16-bit little-endian PCM.
 *
 * Real music libraries often carry dead air at track edges — encoder padding when gapless
 * metadata is missing, leading silence from rips, or several seconds of digital silence at the
 * end of a track. Sample-continuous playback alone cannot hide that; the next track simply starts
 * with silence and the listener hears a cut. This trimmer removes near-silence **only at the
 * start and end of each stream** while leaving every internal pause untouched:
 *
 *  - Leading: frames at or below [thresholdLevel] are dropped until the first audible frame,
 *    keeping at most the last [keepLeadingMs] as a short pre-roll so the attack is not clipped.
 *  - Internal: once audio has started, a silent run is buffered and flushed in full if sound
 *    resumes, so quiet passages inside a song are preserved exactly.
 *  - Trailing: at end of stream, a trailing silent run of at least [minTrailingTrimMs] is cut down
 *    to [keepTrailingMs]; shorter tails are kept as-is.
 *
 * [skippedFrames] reports dropped input frames so the audio sink can add them back to the
 * timeline (playback position stays aligned with the source duration). Memory is bounded by
 * [maxTrailingBufferMs] for internal/trailing silence and [keepLeadingMs] for the pre-roll; a
 * silence longer than [maxTrailingBufferMs] is flushed live to keep the buffer bounded, and the
 * final buffered window is still trimmed to [keepTrailingMs].
 *
 * Pure Kotlin over byte arrays (no Android/Media3 types) so the trimming rules are unit-tested
 * on the JVM. [EdgeSilenceAudioProcessor] adapts it to Media3.
 */
class EdgeSilenceTrimmerCore(
    val channelCount: Int,
    val sampleRate: Int,
    val thresholdLevel: Int = DEFAULT_THRESHOLD_LEVEL,
    keepLeadingMs: Int = DEFAULT_KEEP_LEADING_MS,
    keepTrailingMs: Int = DEFAULT_KEEP_TRAILING_MS,
    minTrailingTrimMs: Int = DEFAULT_MIN_TRAILING_TRIM_MS,
    maxTrailingBufferMs: Int = DEFAULT_MAX_TRAILING_BUFFER_MS,
) {
    init {
        require(channelCount > 0) { "channelCount must be positive" }
        require(sampleRate > 0) { "sampleRate must be positive" }
        require(thresholdLevel in 0..Short.MAX_VALUE.toInt()) { "thresholdLevel must be in 0..32767" }
        require(keepLeadingMs >= 0 && keepTrailingMs >= 0 && minTrailingTrimMs >= 0 && maxTrailingBufferMs > 0)
    }

    val frameSize: Int = channelCount * 2
    private val leadingCapacityFrames: Int = msToFrames(keepLeadingMs).coerceAtLeast(0)
    private val keepTrailingFrames: Int = msToFrames(keepTrailingMs)
    private val minTrailingFrames: Int = msToFrames(minTrailingTrimMs)
    private val trailingCapacityFrames: Int = maxOf(1, msToFrames(maxTrailingBufferMs))

    private val leadingRing = ByteArray(leadingCapacityFrames * frameSize)
    private var leadingStart = 0
    private var leadingCount = 0
    private var leadingDroppedFrames = 0L

    // Up to 20 s of silence can be buffered, so allocate this (~3.8 MB at 48 kHz stereo) only
    // when the stream actually contains a near-silent frame. Most tracks/seek positions never
    // touch it, avoiding a large allocation and GC pause on every configure()/flush().
    private var trailingRing: ByteArray? = null
    private var trailingStart = 0
    private var trailingCount = 0
    private var trailingOverflowed = false

    private fun trailingBuffer(): ByteArray =
        trailingRing ?: ByteArray(trailingCapacityFrames * frameSize).also { trailingRing = it }

    /** True once the first audible frame has been seen in this stream. */
    var started: Boolean = false
        private set

    /** Frames removed from the leading edge of the current stream. */
    var skippedLeadingFrames: Long = 0L
        private set

    /** Frames removed from the trailing edge of the current stream (finalised in [finish]). */
    var skippedTrailingFrames: Long = 0L
        private set

    /** Total input frames dropped from the current stream. */
    val skippedFrames: Long get() = skippedLeadingFrames + skippedTrailingFrames

    /**
     * Processes [length] bytes from [input] starting at [offset]; [length] must be a multiple of
     * [frameSize]. Kept bytes are delivered through [emit] in source order; pointers passed to
     * [emit] may reference internal ring buffers, so copy them before the next call.
     */
    fun process(
        input: ByteArray,
        offset: Int = 0,
        length: Int = input.size - offset,
        emit: (buffer: ByteArray, offset: Int, length: Int) -> Unit,
    ) {
        require(offset >= 0 && length >= 0 && offset + length <= input.size)
        require(length % frameSize == 0) { "PCM input must be frame-aligned" }
        var position = offset
        val end = offset + length
        // Contiguous audible frames are emitted as one span when a silent frame or the buffer
        // ends instead of one emit() callback per 4-byte frame (48k callbacks/s at 48 kHz).
        var audibleRunStart = -1
        while (position < end) {
            val audible = isAudible(input, position)
            if (!started) {
                if (audible) {
                    emitRing(leadingRing, leadingStart, leadingCount, emit)
                    skippedLeadingFrames = leadingDroppedFrames
                    leadingCount = 0
                    leadingDroppedFrames = 0L
                    started = true
                    audibleRunStart = position
                } else {
                    appendLeading(input, position)
                }
            } else if (audible) {
                if (trailingCount > 0) {
                    if (audibleRunStart >= 0) {
                        emit(input, audibleRunStart, position - audibleRunStart)
                        audibleRunStart = -1
                    }
                    // Sound resumed: this was an internal pause, so keep all of it.
                    emitRing(trailingBuffer(), trailingStart, trailingCount, emit)
                    trailingStart = 0
                    trailingCount = 0
                    trailingOverflowed = false
                }
                if (audibleRunStart < 0) audibleRunStart = position
            } else {
                if (audibleRunStart >= 0) {
                    emit(input, audibleRunStart, position - audibleRunStart)
                    audibleRunStart = -1
                }
                appendTrailing(input, position, emit)
            }
            position += frameSize
        }
        if (audibleRunStart >= 0) {
            emit(input, audibleRunStart, end - audibleRunStart)
        }
    }

    /**
     * Signals end of stream, flushing the kept pre-roll or the shortened trailing tail.
     * Idempotent: a second call emits nothing.
     */
    fun finish(emit: (buffer: ByteArray, offset: Int, length: Int) -> Unit) {
        if (!started) {
            // Entire stream was at/below threshold. Keep the bounded pre-roll rather than
            // emitting an unbounded silent track; the sink timeline is corrected by skippedFrames.
            emitRing(leadingRing, leadingStart, leadingCount, emit)
            skippedLeadingFrames = leadingDroppedFrames
            leadingCount = 0
            leadingDroppedFrames = 0L
            return
        }
        if (trailingCount > 0) {
            val silentFrames = trailingCount
            val ring = trailingBuffer()
            // If the buffer already overflowed, the trailing silence is known to be long even
            // when the remaining buffered window is shorter than minTrailingTrimMs.
            if (trailingOverflowed || silentFrames >= minTrailingFrames) {
                val keep = minOf(silentFrames, keepTrailingFrames)
                emitRing(ring, trailingStart, keep, emit)
                skippedTrailingFrames = (silentFrames - keep).toLong()
            } else {
                emitRing(ring, trailingStart, silentFrames, emit)
            }
            trailingStart = 0
            trailingCount = 0
            trailingOverflowed = false
        }
    }

    private fun isAudible(input: ByteArray, frameOffset: Int): Boolean {
        var index = frameOffset
        repeat(channelCount) {
            val raw = (input[index].toInt() and 0xFF) or ((input[index + 1].toInt() and 0xFF) shl 8)
            if (abs(raw.toShort().toInt()) > thresholdLevel) return true
            index += 2
        }
        return false
    }

    private fun appendLeading(input: ByteArray, frameOffset: Int) {
        if (leadingCapacityFrames <= 0) {
            leadingDroppedFrames++
            return
        }
        if (leadingCount < leadingCapacityFrames) {
            val index = (leadingStart + leadingCount) % leadingCapacityFrames
            System.arraycopy(input, frameOffset, leadingRing, index * frameSize, frameSize)
            leadingCount++
        } else {
            // Ring is full: overwrite the oldest kept frame; it is now permanently trimmed.
            System.arraycopy(input, frameOffset, leadingRing, leadingStart * frameSize, frameSize)
            leadingStart = (leadingStart + 1) % leadingCapacityFrames
            leadingDroppedFrames++
        }
    }

    private fun appendTrailing(
        input: ByteArray,
        frameOffset: Int,
        emit: (buffer: ByteArray, offset: Int, length: Int) -> Unit,
    ) {
        val ring = trailingBuffer()
        if (trailingCount == trailingCapacityFrames) {
            // Bounded buffer: a silence longer than maxTrailingBufferMs is flushed live so we
            // never hold unbounded audio; trimming still applies to the final buffered window.
            emitRing(ring, trailingStart, trailingCount, emit)
            trailingStart = 0
            trailingCount = 0
            trailingOverflowed = true
        }
        val index = (trailingStart + trailingCount) % trailingCapacityFrames
        System.arraycopy(input, frameOffset, ring, index * frameSize, frameSize)
        trailingCount++
    }

    private fun emitRing(
        ring: ByteArray,
        startFrame: Int,
        frameCount: Int,
        emit: (buffer: ByteArray, offset: Int, length: Int) -> Unit,
    ) {
        if (frameCount <= 0) return
        val capacity = ring.size / frameSize
        if (capacity <= 0) return
        val start = ((startFrame % capacity) + capacity) % capacity
        val first = minOf(frameCount, capacity - start)
        emit(ring, start * frameSize, first * frameSize)
        if (first < frameCount) {
            emit(ring, 0, (frameCount - first) * frameSize)
        }
    }

    private fun msToFrames(ms: Int): Int = ((ms.toLong() * sampleRate) / 1000L).toInt()

    companion object {
        /**
         * ~-45 dBFS in signed 16-bit PCM (0.56% of full scale). Deliberately conservative so
         * musical fade-ins/outros above near-silence are never trimmed.
         */
        const val DEFAULT_THRESHOLD_LEVEL: Int = 184

        /**
         * No leading pre-roll: keeping even 25 ms of silent pre-roll would insert an audible gap
         * between medley tracks once both edges are trimmed. The first audible frame is already
         * below -45 dBFS, so starting there cannot click.
         */
        const val DEFAULT_KEEP_LEADING_MS: Int = 0
        const val DEFAULT_KEEP_TRAILING_MS: Int = 35
        const val DEFAULT_MIN_TRAILING_TRIM_MS: Int = 120
        const val DEFAULT_MAX_TRAILING_BUFFER_MS: Int = 20_000
    }
}

/**
 * Media3 [AudioProcessor] wrapper around [EdgeSilenceTrimmerCore]. Input must be 16-bit PCM
 * (Media3's `ToInt16PcmAudioProcessor` runs earlier in the sink pipeline, and channel mixing
 * runs before this processor). Output format equals input format, so downstream processors and
 * the sink are unaffected.
 */
class EdgeSilenceAudioProcessor(
    private val thresholdLevel: Int = EdgeSilenceTrimmerCore.DEFAULT_THRESHOLD_LEVEL,
    private val keepLeadingMs: Int = EdgeSilenceTrimmerCore.DEFAULT_KEEP_LEADING_MS,
    private val keepTrailingMs: Int = EdgeSilenceTrimmerCore.DEFAULT_KEEP_TRAILING_MS,
    private val minTrailingTrimMs: Int = EdgeSilenceTrimmerCore.DEFAULT_MIN_TRAILING_TRIM_MS,
    private val maxTrailingBufferMs: Int = EdgeSilenceTrimmerCore.DEFAULT_MAX_TRAILING_BUFFER_MS,
) : AudioProcessor {
    private var inputFormat: AudioProcessor.AudioFormat = AudioProcessor.AudioFormat.NOT_SET
    private var core: EdgeSilenceTrimmerCore? = null
    /**
     * Direct native-order buffer, matching Media3's BaseAudioProcessor contract. Returning a
     * big-endian heap buffer here makes downstream processors (SonicAudioProcessor reads
     * `asShortBuffer()` in the buffer's order) interpret every 16-bit sample byte-swapped, which
     * is heard as loud static/noise. AudioTrack.write also requires a direct ByteBuffer.
     */
    private var outputBuffer: ByteBuffer = EMPTY_BUFFER
    private var hasPendingOutput = false
    /**
     * Reusable staging area for one queueInput() result. The previous ByteArrayOutputStream +
     * toByteArray() allocated a fresh copy for every decoder buffer (~50x per second), creating
     * constant GC pressure on the audio thread during playback.
     */
    private var staged = ByteArray(0)
    private var stagedSize = 0
    private val stage: (ByteArray, Int, Int) -> Unit = { buffer, offset, length ->
        val needed = stagedSize + length
        if (staged.size < needed) staged = staged.copyOf(maxOf(needed, staged.size * 2))
        System.arraycopy(buffer, offset, staged, stagedSize, length)
        stagedSize = needed
    }
    private var work = ByteArray(0)
    private var carry = ByteArray(0)
    private var carrySize = 0
    private var inputEnded = false
    private var active = false

    /**
     * Invoked in [configure] before switching to a new stream, with the previous stream's final
     * skipped-frame count and input sample rate. Chains use this to accumulate timeline offsets
     * across gapless items without a sink flush.
     */
    var onStreamBoundary: ((skippedInputFrames: Long, inputSampleRate: Int) -> Unit)? = null

    /** Invoked when the sink flushes/seeks (prepare/reset), resetting any accumulated offsets. */
    var onFlushReset: (() -> Unit)? = null

    /** Input frames dropped from the current stream (or the last completed one after flush). */
    val skippedFrames: Long get() = core?.skippedFrames ?: 0L

    /** Input sample rate of the current stream, or 0 before configuration. */
    val inputSampleRate: Int
        get() = if (inputFormat == AudioProcessor.AudioFormat.NOT_SET) 0 else inputFormat.sampleRate

    override fun configure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        // Commit the previous stream before replacing core state.
        onStreamBoundary?.invoke(skippedFrames, inputSampleRate)
        inputFormat = inputAudioFormat
        core = EdgeSilenceTrimmerCore(
            channelCount = inputAudioFormat.channelCount,
            sampleRate = inputAudioFormat.sampleRate,
            thresholdLevel = thresholdLevel,
            keepLeadingMs = keepLeadingMs,
            keepTrailingMs = keepTrailingMs,
            minTrailingTrimMs = minTrailingTrimMs,
            maxTrailingBufferMs = maxTrailingBufferMs,
        )
        hasPendingOutput = false
        carrySize = 0
        inputEnded = false
        active = true
        return inputAudioFormat
    }

    private fun publishStaged() {
        val size = stagedSize
        stagedSize = 0
        if (size == 0) {
            hasPendingOutput = false
            return
        }
        if (outputBuffer.capacity() < size) {
            outputBuffer = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())
        } else {
            outputBuffer.clear()
        }
        outputBuffer.put(staged, 0, size)
        outputBuffer.flip()
        hasPendingOutput = true
    }

    override fun isActive(): Boolean = active

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (inputEnded) return
        val current = core ?: return
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return
        val total = carrySize + remaining
        if (work.size < total) work = ByteArray(total)
        if (carrySize > 0) System.arraycopy(carry, 0, work, 0, carrySize)
        inputBuffer.get(work, carrySize, remaining)
        val usable = total - (total % current.frameSize)
        val leftover = total - usable
        if (leftover > 0) {
            if (carry.size < current.frameSize) carry = ByteArray(current.frameSize)
            System.arraycopy(work, usable, carry, 0, leftover)
        }
        carrySize = leftover
        if (usable == 0) {
            hasPendingOutput = false
            return
        }
        stagedSize = 0
        current.process(work, 0, usable, stage)
        publishStaged()
    }

    override fun queueEndOfStream() {
        if (inputEnded) return
        val current = core
        if (current != null) {
            stagedSize = 0
            current.finish(stage)
            publishStaged()
        } else {
            hasPendingOutput = false
        }
        inputEnded = true
    }

    override fun getOutput(): ByteBuffer {
        if (!hasPendingOutput) return EMPTY_BUFFER
        hasPendingOutput = false
        return outputBuffer
    }

    override fun isEnded(): Boolean = inputEnded && !hasPendingOutput

    override fun flush() {
        onFlushReset?.invoke()
        hasPendingOutput = false
        carrySize = 0
        inputEnded = false
        core = if (inputFormat == AudioProcessor.AudioFormat.NOT_SET) {
            null
        } else {
            EdgeSilenceTrimmerCore(
                channelCount = inputFormat.channelCount,
                sampleRate = inputFormat.sampleRate,
                thresholdLevel = thresholdLevel,
                keepLeadingMs = keepLeadingMs,
                keepTrailingMs = keepTrailingMs,
                minTrailingTrimMs = minTrailingTrimMs,
                maxTrailingBufferMs = maxTrailingBufferMs,
            )
        }
    }

    override fun reset() {
        onFlushReset?.invoke()
        inputFormat = AudioProcessor.AudioFormat.NOT_SET
        core = null
        hasPendingOutput = false
        carrySize = 0
        inputEnded = false
        active = false
    }

    private companion object {
        val EMPTY_BUFFER: ByteBuffer = ByteBuffer.allocateDirect(0)
            .order(ByteOrder.nativeOrder())
            .asReadOnlyBuffer()
    }
}
