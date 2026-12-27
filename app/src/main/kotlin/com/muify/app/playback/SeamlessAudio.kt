package com.muify.app.playback

import kotlin.math.roundToLong

/**
 * Pure mixing math and target format for the seamless (gapless) audio output pipeline.
 *
 * Media3's `DefaultAudioSink` only keeps the live `AudioTrack` across a track boundary when the
 * sink's output configuration is identical (`Configuration.canReuseAudioTrack`): same output
 * mode, output encoding, sample rate, channel config, PCM frame size, audio-track-playback-params
 * flag and offload-gapless flag. When any of those differ, the sink
 * drains and plays out pending data, flushes, and rebuilds the AudioTrack — the audible hole
 * between tracks in a medley.
 *
 * To keep the output configuration constant for every file, the playback service feeds the sink
 * a fixed processing chain:
 *  1. Media3's ToInt16PcmAudioProcessor converts 8/16/24/32-bit and float PCM to 16-bit.
 *  2. A ChannelMixingAudioProcessor folds every input channel count down to stereo using
 *     [stereoDownmixCoefficients] (mono duplicates to both sides; surround layouts get a
 *     non-negative stereo fold-down).
 *  3. A SonicAudioProcessor resamples everything to [TARGET_SAMPLE_RATE_HZ].
 *
 * Every track therefore reaches AudioTrack as 48 kHz / stereo / 16-bit PCM, so transitions take
 * the AudioTrack-reuse path and playback stays sample-continuous. Gapless encoder delay/padding
 * trimming from LAME/Xing/Opus metadata still runs earlier in the pipeline
 * (TrimmingAudioProcessor) before these processors.
 *
 * This object is intentionally free of Android and Media3 types so it is unit-testable on the JVM.
 */
object SeamlessAudio {
    const val TARGET_SAMPLE_RATE_HZ = 48_000
    const val TARGET_CHANNEL_COUNT = 2

    /** Output index of the left (first) interleaved channel. */
    const val OUTPUT_LEFT = 0

    /** Output index of the right (second) interleaved channel. */
    const val OUTPUT_RIGHT = 1

    /** Largest input channel count accepted by [stereoDownmixCoefficients]. */
    const val MAX_INPUT_CHANNELS = 16

    /**
     * Channel counts 1..[EXPLICIT_LAYOUT_MAX_CHANNELS] have layout-aware matrices. Counts above
     * this use a conservative generic fold-down because decoder channel orders are not portable.
     */
    const val EXPLICIT_LAYOUT_MAX_CHANNELS = 8

    // -3 dB pan law: center and surrounds feed both/one side without dominating the fronts.
    private const val CENTER_GAIN = 0.70710677f
    private const val SURROUND_GAIN = 0.70710677f

    // LFE carries little directional information; keep it present but quiet in a stereo fold.
    private const val LFE_GAIN = 0.5f

    // Back-center and generic fallback feeds are split between both sides at a safe level.
    private const val SPLIT_GAIN = 0.5f

    private const val FRONT_GAIN = 1f

    /**
     * Returns the stereo downmix coefficients for [inputChannelCount] interleaved input channels.
     *
     * The returned array has `inputChannelCount * TARGET_CHANNEL_COUNT` entries in Media3's
     * `ChannelMixingMatrix` layout:
     * `coefficients[inputChannel * TARGET_CHANNEL_COUNT + outputChannel]`, where output 0 is the
     * left channel and output 1 is the right channel. All coefficients are finite and
     * non-negative, as Media3 requires.
     *
     * Assumed channel orders (the common WAVE/FLAC/FFmpeg order):
     *  - 1: mono (duplicated to left and right)
     *  - 2: L R (identity)
     *  - 3: L R C
     *  - 4: L R BL BR (quad)
     *  - 5: L R C BL BR
     *  - 6: L R C LFE BL BR (5.1)
     *  - 7: L R C LFE BC SL SR (6.1)
     *  - 8: L R C LFE BL BR SL SR (7.1)
     *  - 9..[MAX_INPUT_CHANNELS]: FR/FL prominent, LFE plus every other channel split equally.
     *
     * @throws IllegalArgumentException if [inputChannelCount] is not in `1..MAX_INPUT_CHANNELS`.
     */
    fun stereoDownmixCoefficients(inputChannelCount: Int): FloatArray {
        require(inputChannelCount in 1..MAX_INPUT_CHANNELS) {
            "Unsupported input channel count: $inputChannelCount"
        }
        val coefficients = FloatArray(inputChannelCount * TARGET_CHANNEL_COUNT)
        fun feed(input: Int, left: Float, right: Float) {
            val base = input * TARGET_CHANNEL_COUNT
            coefficients[base + OUTPUT_LEFT] = left
            coefficients[base + OUTPUT_RIGHT] = right
        }
        when (inputChannelCount) {
            1 -> feed(0, FRONT_GAIN, FRONT_GAIN) // mono -> L + R
            2 -> {
                feed(0, FRONT_GAIN, 0f)
                feed(1, 0f, FRONT_GAIN)
            }
            3 -> { // L R C
                feed(0, FRONT_GAIN, 0f)
                feed(1, 0f, FRONT_GAIN)
                feed(2, CENTER_GAIN, CENTER_GAIN)
            }
            4 -> { // L R BL BR (quad)
                feed(0, FRONT_GAIN, 0f)
                feed(1, 0f, FRONT_GAIN)
                feed(2, SURROUND_GAIN, 0f)
                feed(3, 0f, SURROUND_GAIN)
            }
            5 -> { // L R C BL BR
                feed(0, FRONT_GAIN, 0f)
                feed(1, 0f, FRONT_GAIN)
                feed(2, CENTER_GAIN, CENTER_GAIN)
                feed(3, SURROUND_GAIN, 0f)
                feed(4, 0f, SURROUND_GAIN)
            }
            6 -> { // L R C LFE BL BR (5.1)
                feed(0, FRONT_GAIN, 0f)
                feed(1, 0f, FRONT_GAIN)
                feed(2, CENTER_GAIN, CENTER_GAIN)
                feed(3, LFE_GAIN, LFE_GAIN)
                feed(4, SURROUND_GAIN, 0f)
                feed(5, 0f, SURROUND_GAIN)
            }
            7 -> { // L R C LFE BC SL SR (6.1)
                feed(0, FRONT_GAIN, 0f)
                feed(1, 0f, FRONT_GAIN)
                feed(2, CENTER_GAIN, CENTER_GAIN)
                feed(3, LFE_GAIN, LFE_GAIN)
                feed(4, SPLIT_GAIN, SPLIT_GAIN)
                feed(5, SURROUND_GAIN, 0f)
                feed(6, 0f, SURROUND_GAIN)
            }
            8 -> { // L R C LFE BL BR SL SR (7.1)
                feed(0, FRONT_GAIN, 0f)
                feed(1, 0f, FRONT_GAIN)
                feed(2, CENTER_GAIN, CENTER_GAIN)
                feed(3, LFE_GAIN, LFE_GAIN)
                feed(4, SURROUND_GAIN, 0f)
                feed(5, 0f, SURROUND_GAIN)
                feed(6, SURROUND_GAIN, 0f)
                feed(7, 0f, SURROUND_GAIN)
            }
            else -> {
                // 9..16 channels: keep front L/R prominent, fold LFE at its fixed gain and split
                // every remaining channel equally into both sides at a conservative level.
                feed(0, FRONT_GAIN, 0f)
                feed(1, 0f, FRONT_GAIN)
                for (input in 2 until inputChannelCount) {
                    val gain = if (input == 3) LFE_GAIN else SPLIT_GAIN
                    feed(input, gain, gain)
                }
            }
        }
        return coefficients
    }

    /**
     * Reads a coefficient from an array built by [stereoDownmixCoefficients] using Media3's
     * `ChannelMixingMatrix` index convention.
     */
    fun coefficientAt(
        coefficients: FloatArray,
        inputChannel: Int,
        outputChannel: Int,
    ): Float = coefficients[inputChannel * TARGET_CHANNEL_COUNT + outputChannel]

    /**
     * Converts a frame count between sample rates with nearest-integer rounding, used to report
     * frames trimmed before resampling in the sink's output-frame units. Non-positive inputs
     * return 0.
     */
    fun scaleFrames(frames: Long, fromRate: Int, toRate: Int): Long {
        if (frames <= 0L || fromRate <= 0 || toRate <= 0) return 0L
        if (fromRate == toRate) return frames
        return ((frames.toDouble() * toRate.toDouble()) / fromRate.toDouble()).roundToLong()
    }
}
