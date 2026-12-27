package com.muify.app.playback

import androidx.media3.common.PlaybackParameters
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessorChain
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor

/**
 * Fixed Media3 processor chain for seamless medley playback:
 *
 *  1. [channelMixer] folds every decoder channel layout (1..16) down to stereo.
 *  2. [trimmer] drops leading/trailing near-silence at each track's edges so dead air baked into
 *     files cannot create a pause between tracks (internal silence is left untouched).
 *  3. [sonic] resamples every track to [SeamlessAudio.TARGET_SAMPLE_RATE_HZ].
 *
 * Because all three stages normalise their output, the downstream sink keeps one AudioTrack alive
 * across queue items (identical 48 kHz / stereo / 16-bit configuration).
 *
 * Media3's `DefaultAudioSink` corrects playback position by adding
 * [getSkippedOutputFrameCount] to the rendered output position. Trimmed frames before [sonic]
 * are in the input sample rate, so this chain converts them to output frames and accumulates
 * across gapless items until the sink flushes/seeks (which resets the sink's own baseline).
 */
class SeamlessAudioProcessorChain(
    private val channelMixer: ChannelMixingAudioProcessor,
    private val trimmer: EdgeSilenceAudioProcessor,
    private val sonic: SonicAudioProcessor,
) : AudioProcessorChain {
    private val processors: Array<AudioProcessor> = arrayOf(channelMixer, trimmer, sonic)
    private var committedSkippedOutputFrames: Long = 0L

    init {
        trimmer.onStreamBoundary = { skippedInputFrames, inputSampleRate ->
            if (skippedInputFrames > 0L && inputSampleRate > 0) {
                committedSkippedOutputFrames += SeamlessAudio.scaleFrames(
                    frames = skippedInputFrames,
                    fromRate = inputSampleRate,
                    toRate = SeamlessAudio.TARGET_SAMPLE_RATE_HZ,
                )
            }
        }
        trimmer.onFlushReset = { committedSkippedOutputFrames = 0L }
    }

    override fun getAudioProcessors(): Array<AudioProcessor> = processors

    override fun applyPlaybackParameters(playbackParameters: PlaybackParameters): PlaybackParameters {
        sonic.setSpeed(playbackParameters.speed)
        sonic.setPitch(playbackParameters.pitch)
        return playbackParameters
    }

    override fun applySkipSilenceEnabled(skipSilenceEnabled: Boolean): Boolean = skipSilenceEnabled

    override fun getMediaDuration(mediaDurationUs: Long): Long =
        if (sonic.isActive) sonic.getMediaDuration(mediaDurationUs) else mediaDurationUs

    override fun getSkippedOutputFrameCount(): Long {
        val inputRate = trimmer.inputSampleRate
        val current = if (inputRate > 0) {
            SeamlessAudio.scaleFrames(
                frames = trimmer.skippedFrames,
                fromRate = inputRate,
                toRate = SeamlessAudio.TARGET_SAMPLE_RATE_HZ,
            )
        } else {
            0L
        }
        return committedSkippedOutputFrames + current
    }
}
