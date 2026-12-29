package com.muify.app.playback

import androidx.media3.common.C

/**
 * Output pipeline selected by the "Lossless audio quality" setting.
 *
 * [LOSSLESS] hands the decoder's native format to the sink: sample rate and channel layout are
 * preserved, high-resolution FLAC (24/32-bit) goes through Media3's float output path on
 * Android 10+, and 16-bit FLAC/lossy codecs stay on the 16-bit path. There is no resampling
 * processor, stereo fold-down or edge-silence trimming. Consecutive tracks with the same output
 * format keep one AudioTrack and stay gapless; a format change at a queue boundary reconfigures
 * the sink briefly.
 *
 * [NORMALIZED_SEAMLESS] keeps the original fixed 48 kHz / stereo / 16-bit processor chain so
 * mixed-format queues (and medleys with dead air at track edges) stay sample-continuous.
 * [PlaybackQueuePolicy] selects this mode automatically for mixed-format queues.
 */
enum class PlaybackAudioMode(
    val enableFloatOutput: Boolean,
    val usesSeamlessProcessorChain: Boolean,
) {
    LOSSLESS(
        enableFloatOutput = true,
        usesSeamlessProcessorChain = false,
    ),
    NORMALIZED_SEAMLESS(
        enableFloatOutput = false,
        usesSeamlessProcessorChain = true,
    ),
    ;

    /** Fixed output rate for the normalized chain, or null when the source rate is preserved. */
    val forcedSampleRateHz: Int?
        get() = if (usesSeamlessProcessorChain) SeamlessAudio.TARGET_SAMPLE_RATE_HZ else null

    val trimsEdgeSilence: Boolean
        get() = usesSeamlessProcessorChain

    /**
     * Media3 asks every decoder that supports it for float PCM whenever the sink advertises
     * float output. Restrict that request to high-resolution FLAC (24/32-bit): 16-bit FLAC and
     * lossy codecs stay on the 16-bit path with Media3's channel mapping and encoder-delay/
     * padding trimming active. Other high-resolution decoders that emit 24/32-bit PCM naturally
     * still take the sink's float path without an explicit float request.
     */
    fun requestsFloatOutputFor(mimeType: String?, pcmEncoding: Int): Boolean =
        enableFloatOutput &&
            mimeType == MIME_FLAC &&
            (
                pcmEncoding == C.ENCODING_PCM_24BIT ||
                    pcmEncoding == C.ENCODING_PCM_24BIT_BIG_ENDIAN ||
                    pcmEncoding == C.ENCODING_PCM_32BIT ||
                    pcmEncoding == C.ENCODING_PCM_32BIT_BIG_ENDIAN
                )

    /**
     * Codecs that should be pinned to 16-bit PCM when float output is enabled: FLAC unless it is
     * eligible for the high-resolution float request, plus lossy codecs (which never need float
     * and rely on Media3's 16-bit trimming/channel-mapping path). Lossless non-FLAC codecs such
     * as ALAC are left alone so a decoder that natively emits 24/32-bit PCM still reaches the
     * sink's float path.
     */
    fun switchesToSixteenBitPcmFor(mimeType: String?): Boolean {
        if (!enableFloatOutput || mimeType == null) return false
        if (mimeType == MIME_FLAC) return true
        return LOSSY_AUDIO_MIME.matches(mimeType)
    }

    companion object {
        private const val MIME_FLAC = "audio/flac"
        private val LOSSY_AUDIO_MIME = Regex(
            "audio/(mpeg|mp3|mp4a-latm|aac|opus|vorbis|ac3|eac3|eac3-joc|ac4|amr|amr-wb|3gpp|3gpp2|midi)",
            RegexOption.IGNORE_CASE,
        )

        fun fromLosslessAudio(enabled: Boolean): PlaybackAudioMode =
            if (enabled) LOSSLESS else NORMALIZED_SEAMLESS
    }
}
