package com.muify.app.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.muify.app.MainActivity
import com.muify.app.MuifyApplication
import com.muify.app.R

/**
 * Owns the single ExoPlayer instance and exposes it through a MediaSession. The UI talks to the
 * session via a MediaController owned by [PlaybackEngine].
 */
@UnstableApi
class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        // Gapless, seamless local audio (medleys and mixed-format queue items):
        //  - skipSilence stays OFF: Media3's generic skip-silence shortens quiet passages in the
        //    middle of songs. Instead, our chain trims only the leading/trailing near-silence at
        //    each track's edges (EdgeSilenceAudioProcessor), which is where real-world MP3s often
        //    carry 0.5-5 s of dead air even when the player itself is gapless.
        //  - pauseAtEndOfMediaItems stays OFF so ExoPlayer preloads the next queue item and the
        //    AudioSink transitions in-place. Tracks are queued as one continuous playlist and
        //    PlaybackEngine never pauses/prepares between items, so continuous mixes play with
        //    no injected silence or fade. MP3/AAC encoder delay/padding is trimmed from gapless
        //    metadata (LAME/Xing Info) by the sink's TrimmingAudioProcessor before our chain;
        //    FLAC/WAV/OGG/Opus are gapless natively.
        //  - SeamlessRenderersFactory normalises EVERY track to 48 kHz / stereo / 16-bit PCM
        //    through one fixed processing chain. Media3's DefaultAudioSink only reuses the live
        //    AudioTrack when the output configuration matches field-for-field; otherwise it
        //    plays out pending data, flushes and rebuilds the AudioTrack, which is the audible
        //    gap when a 44.1 kHz or mono file follows a 48 kHz stereo one. With a constant output
        //    format, canReuseAudioTrack is true across every queue boundary, so AudioTrack stays
        //    alive and the tracks are joined sample-continuously.
        //  - Float output is intentionally disabled: in Media3 1.5.1 DefaultAudioSink skips the
        //    custom AudioProcessorChain for high-resolution PCM when enableFloatOutput is on
        //    (and outputs Float PCM, a different outputPcmFrameSize/encoding than 16-bit
        //    tracks), which would recreate the AudioTrack whenever bit depths mix. The tradeoff
        //    is 16-bit/48 kHz output precision for guaranteed gapless transitions; float output
        //    and custom processing cannot coexist in Media3 1.5.1.
        //  - a slightly deeper buffer reduces underrun risk on slow storage.
        val renderersFactory = SeamlessRenderersFactory(this)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(20_000, 60_000, 2_000, 4_000)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        // Cloud streaming: local files keep the stock local data sources (uncached), while
        // http(s) cloud tracks stream through the authenticated, write-through SimpleCache data
        // source. The token is resolved lazily from the current cloud state on every load.
        val container = (application as MuifyApplication).container
        val streamDataSourceFactory = CloudStreamDataSourceFactory(
            context = applicationContext,
            tokenProvider = { container.repository.data.value.cloud.token },
            cacheProvider = { CloudStreamCache.get(applicationContext) },
        )

        val player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(streamDataSourceFactory))
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setSkipSilenceEnabled(false)
            .setPauseAtEndOfMediaItems(false)
            .setLoadControl(loadControl)
            .build()

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(PLAYBACK_CHANNEL_ID)
            .setChannelName(R.string.playback_channel)
            .setNotificationId(PLAYBACK_NOTIFICATION_ID)
            .build()
        setMediaNotificationProvider(notificationProvider)

        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivity)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaSession?.let { session ->
            session.player.release()
            session.release()
        }
        mediaSession = null
        super.onDestroy()
    }

    companion object {
        const val PLAYBACK_CHANNEL_ID = "muify_playback"
        const val PLAYBACK_NOTIFICATION_ID = 1001
    }
}

/**
 * Renderers factory whose [AudioSink] always emits the same PCM format
 * ([SeamlessAudio.TARGET_SAMPLE_RATE_HZ] / stereo / 16-bit) regardless of the source file.
 *
 * Media3 1.5.1's `DefaultAudioSink` keeps one `AudioTrack` alive across queue items only when
 * `Configuration.canReuseAudioTrack` sees identical output mode, encoding, sample rate, channel
 * config, PCM frame size, audio-track-playback-params flag and offload-gapless flag. The stock
 * pipeline forwards the decoder's sample rate and (after any channel mapping) channel count, so
 * mixed queues flush and rebuild the AudioTrack at each boundary (audible gap). The fixed chain
 * below — on top of Media3's built-in ToInt16PcmAudioProcessor, TrimmingAudioProcessor and
 * ChannelMappingAudioProcessor — closes that gap:
 *  1. ChannelMixingAudioProcessor downmixes all input layouts 1..16 channels to stereo using
 *     [SeamlessAudio.stereoDownmixCoefficients] (a matrix exists for every supported count, so
 *     no "No mixing matrix" failure can occur for unusual files).
 *  2. EdgeSilenceAudioProcessor removes leading/trailing near-silence at each track boundary
 *     (keeping a short pre-roll/tail and every internal pause) so dead air baked into files
 *     cannot create a gap between tracks; its skipped-frame count is reported to the sink so
 *     the playhead stays aligned with the source timeline.
 *  3. SonicAudioProcessor resamples every sample rate to [SeamlessAudio.TARGET_SAMPLE_RATE_HZ].
 */
@UnstableApi
private class SeamlessRenderersFactory(context: Context) : DefaultRenderersFactory(context) {
    init {
        setEnableDecoderFallback(true)
        // Float output would bypass the chain for high-resolution PCM and change AudioTrack's
        // encoding/frame size between tracks; see the class comment.
        setEnableAudioFloatOutput(false)
    }

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink {
        val channelMixing = ChannelMixingAudioProcessor()
        for (channels in 1..SeamlessAudio.MAX_INPUT_CHANNELS) {
            channelMixing.putChannelMixingMatrix(
                ChannelMixingMatrix(
                    channels,
                    SeamlessAudio.TARGET_CHANNEL_COUNT,
                    SeamlessAudio.stereoDownmixCoefficients(channels),
                ),
            )
        }
        val trimmer = EdgeSilenceAudioProcessor()
        val sonic = SonicAudioProcessor().apply {
            setOutputSampleRateHz(SeamlessAudio.TARGET_SAMPLE_RATE_HZ)
        }
        val chain = SeamlessAudioProcessorChain(
            channelMixer = channelMixing,
            trimmer = trimmer,
            sonic = sonic,
        )
        return DefaultAudioSink.Builder(context)
            // Force the int16 processing path; enableFloatOutput is intentionally ignored.
            .setEnableFloatOutput(false)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .setAudioProcessorChain(chain)
            // A multi-second AudioTrack buffer absorbs the track-boundary reconfiguration
            // (configure + processor flush + next decoder output). With the default ~0.36 s
            // buffer, AudioTrack underruns for a few hundred ms at each boundary, which is the
            // audible cut between medley songs despite one reused AudioTrack.
            .setAudioTrackBufferSizeProvider(
                DefaultAudioTrackBufferSizeProvider.Builder()
                    .setMinPcmBufferDurationUs(3_000_000)
                    .setMaxPcmBufferDurationUs(5_000_000)
                    .setPcmBufferMultiplicationFactor(4)
                    .build(),
            )
            .build()
    }
}
