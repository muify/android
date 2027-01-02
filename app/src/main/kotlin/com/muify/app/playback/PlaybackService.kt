package com.muify.app.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.media.AudioFormat
import android.media.MediaFormat
import android.os.Build
import android.os.Handler
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.muify.app.MainActivity
import com.muify.app.MuifyApplication
import com.muify.app.R
import com.muify.app.i18n.AppLanguage
import com.muify.app.i18n.stringsFor
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Owns the single ExoPlayer instance and exposes it through a MediaSession. The UI talks to the
 * session via a MediaController owned by [PlaybackEngine].
 *
 * Playback has two output pipelines (see [PlaybackAudioMode] and "Lossless audio quality", default
 * on). [PlaybackQueuePolicy] keeps lossless for uniform queues and selects normalized seamless
 * automatically for mixed-format queues; turning the setting off forces normalized for all queues:
 *  - Lossless: [PlaybackRenderersFactory] leaves the decoder's native sample rate, channel count
 *    and bit depth untouched. High-resolution FLAC (24/32-bit) is decoded as float PCM on
 *    Android 10+; MP3/AAC/Opus and 16-bit FLAC stay on Media3's 16-bit path so channel mapping
 *    and encoder-delay/padding trimming stay active. There is no resampling processor, stereo
 *    fold-down or edge-silence trimming. Consecutive tracks with the same output format reuse the
 *    live AudioTrack and stay gapless; a format/sample-rate change at a queue boundary
 *    reconfigures the sink briefly, as Android's AudioTrack requires. Android 8/9 platform FLAC
 *    decoders only produce 16-bit PCM, so 24-bit FLAC is limited to 16-bit there (no libFLAC
 *    extension is bundled in the offline build).
 *  - Normalized seamless (automatic for mixed-format queues, or when the setting is off):
 *    every track is normalized to
 *    48 kHz / stereo / 16-bit PCM through [SeamlessAudioProcessorChain] so one AudioTrack stays
 *    alive sample-continuously across format changes.
 *
 * In both modes `skipSilence` stays OFF (Media3's generic skip-silence would shorten quiet
 * passages inside songs) and `pauseAtEndOfMediaItems` stays OFF so ExoPlayer preloads the next
 * queue item. Media3's built-in TrimmingAudioProcessor still removes LAME/Xing/Opus encoder
 * delay/padding metadata on the 16-bit PCM path; FLAC/WAV/OGG are natively gapless. For battery
 * life the player uses dynamic scheduling (no 10 ms playback-thread wakeups), a deep streaming
 * buffer (long radio-idle periods) and, in lossless mode only, gapless audio offload to the DSP.
 * Note that AudioFlinger/HAL (and the output device) may still resample to the system
 * mix rate: this removes app-imposed conversion, not hardware conversion.
 */
@UnstableApi
class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private var currentMode: PlaybackAudioMode? = null
    private lateinit var audioAttributes: AudioAttributes
    private lateinit var streamDataSourceFactory: CloudStreamDataSourceFactory
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()

        audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        // Cloud streaming: local files keep the stock local data sources (uncached), while
        // http(s) cloud tracks stream through the authenticated, write-through SimpleCache data
        // source. The token is resolved lazily from the current cloud state on every load.
        val container = (application as MuifyApplication).container
        streamDataSourceFactory = CloudStreamDataSourceFactory(
            context = applicationContext,
            tokenProvider = { container.repository.data.value.cloud.token },
            cacheProvider = { CloudStreamCache.get(applicationContext) },
            httpClient = container.streamHttpClient,
        )
        val initialMode = container.playback.audioMode.value
        val player = buildPlayer(initialMode)
        currentMode = initialMode

        val language = AppLanguage.normalize(container.repository.data.value.settings.language)
        val notificationContext = localizedContext(language)
        val notificationProvider = DefaultMediaNotificationProvider.Builder(notificationContext)
            .setChannelId(PLAYBACK_CHANNEL_ID)
            .setChannelName(R.string.playback_channel)
            .setNotificationId(PLAYBACK_NOTIFICATION_ID)
            .build()
        setMediaNotificationProvider(notificationProvider)
        // Pre-create/update the playback channel with the stored-language name (covers devices
        // where the channel already existed from an earlier English build).
        val channelName = stringsFor(language)["service.playback.channel_name"]
        runCatching {
            val manager = getSystemService(android.app.NotificationManager::class.java)
            manager?.createNotificationChannel(
                android.app.NotificationChannel(
                    PLAYBACK_CHANNEL_ID,
                    channelName,
                    android.app.NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }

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

        serviceScope.launch {
            container.playback.audioMode.collect { mode -> applyAudioMode(mode) }
        }
    }

    /** Context whose resources resolve `R.string.playback_channel` in the stored UI language. */
    private fun localizedContext(language: String): Context {
        val locale = Locale.forLanguageTag(AppLanguage.normalize(language))
        val config = Configuration(resources.configuration)
        config.setLocale(locale)
        return createConfigurationContext(config)
    }

    private fun buildPlayer(mode: PlaybackAudioMode): ExoPlayer =
        ExoPlayer.Builder(this, PlaybackRenderersFactory(this, mode))
            .setMediaSourceFactory(DefaultMediaSourceFactory(streamDataSourceFactory))
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setSkipSilenceEnabled(false)
            .setPauseAtEndOfMediaItems(false)
            // Audio-only power saving: instead of waking the playback thread every 10 ms, the
            // player sleeps until the audio renderer actually needs more data (Media3 1.4+).
            .experimentalSetDynamicSchedulingEnabled(true)
            // Each ExoPlayer owns its playback thread; Media3 requires a distinct LoadControl
            // per player, so the buffer settings are rebuilt whenever the pipeline is swapped.
            // A deep buffer lets streamed tracks download in long bursts so the cellular/Wi-Fi
            // radio can drop back to idle between loads instead of waking every ~40 s.
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(
                        MIN_BUFFER_MS,
                        MAX_BUFFER_MS,
                        BUFFER_FOR_PLAYBACK_MS,
                        BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
                    )
                    .setTargetBufferBytes(TARGET_BUFFER_BYTES)
                    .setPrioritizeTimeOverSizeThresholds(true)
                    .build(),
            )
            .build()
            .also { player -> applyOffloadPreferences(player, mode) }

    /**
     * Lossless mode has no active audio processors at normal speed, so compressed audio can be
     * handed to the device's audio DSP ("offload"): decoding then happens on the low-power
     * audio hardware and the CPU can stay asleep for seconds at a time while the screen is off.
     * Gapless support is required so queues keep their seamless transitions; devices/formats
     * without gapless offload transparently fall back to the normal decode path.
     *
     * Normalized mode must never offload: offloaded (encoded) audio bypasses the processor
     * chain that provides 48 kHz/stereo normalization and edge-silence trimming.
     */
    private fun applyOffloadPreferences(player: ExoPlayer, mode: PlaybackAudioMode) {
        val offloadMode = if (mode.usesSeamlessProcessorChain) {
            TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED
        } else {
            TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
        }
        val preferences = TrackSelectionParameters.AudioOffloadPreferences.Builder()
            .setAudioOffloadMode(offloadMode)
            .setIsGaplessSupportRequired(true)
            .build()
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setAudioOffloadPreferences(preferences)
            .build()
    }

    /**
     * Rebuilds the ExoPlayer with the renderer factory for [mode] and swaps it into the live
     * MediaSession, preserving queue, current index, position, shuffle/repeat and play state.
     * [MediaSession.setPlayer] keeps connected MediaControllers attached, so the service is not
     * restarted and the UI never loses its session.
     */
    private fun applyAudioMode(mode: PlaybackAudioMode) {
        if (mode == currentMode) return
        val session = mediaSession ?: return
        val oldPlayer = session.player
        val items = List(oldPlayer.mediaItemCount) { index -> oldPlayer.getMediaItemAt(index) }
        val startIndex = oldPlayer.currentMediaItemIndex
        val positionMs = oldPlayer.currentPosition.coerceAtLeast(0L)
        val playWhenReady = oldPlayer.playWhenReady &&
            oldPlayer.playbackState != Player.STATE_ENDED
        val repeatMode = oldPlayer.repeatMode
        val shuffleModeEnabled = oldPlayer.shuffleModeEnabled
        val volume = oldPlayer.volume
        val playbackParameters = oldPlayer.playbackParameters

        // Pause first so audio from the old sink never overlaps the new one.
        oldPlayer.pause()
        val newPlayer = buildPlayer(mode)
        currentMode = mode
        newPlayer.volume = volume
        newPlayer.setPlaybackParameters(playbackParameters)
        newPlayer.repeatMode = repeatMode
        newPlayer.setShuffleModeEnabled(shuffleModeEnabled)
        if (items.isNotEmpty()) {
            newPlayer.setMediaItems(items, startIndex.coerceIn(items.indices), positionMs)
            newPlayer.prepare()
        }
        session.setPlayer(newPlayer)
        if (items.isNotEmpty()) {
            newPlayer.playWhenReady = playWhenReady
        }
        oldPlayer.release()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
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

        private const val MIN_BUFFER_MS = 30_000
        private const val MAX_BUFFER_MS = 150_000
        private const val BUFFER_FOR_PLAYBACK_MS = 2_000
        private const val BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS = 4_000

        /** ~150 s of 16-bit/44.1 kHz FLAC; lossy streams reach the time limit well before this. */
        private const val TARGET_BUFFER_BYTES = 32 * 1024 * 1024
    }
}

/**
 * Renderers factory driven by [PlaybackAudioMode].
 *
 * In [PlaybackAudioMode.LOSSLESS] it uses Media3's stock sink pipeline with float output enabled:
 * sample rate and channel count are never changed. High-resolution FLAC (24/32-bit) is requested
 * as float on Android 10+; 16-bit FLAC and lossy codecs stay 16-bit so Media3's standard channel
 * mapping and encoder-delay/padding trimming remain active. The default processor chain adds no
 * audible processing at speed 1 with skip-silence off. Same-format consecutive tracks produce
 * identical AudioTrack configurations and stay gapless; mixed formats briefly reconfigure
 * AudioTrack (no gap-injection, no forced 48 kHz resampling).
 *
 * In [PlaybackAudioMode.NORMALIZED_SEAMLESS] it keeps the original fixed chain:
 *  1. ChannelMixingAudioProcessor downmixes all input layouts 1..16 channels to stereo using
 *     [SeamlessAudio.stereoDownmixCoefficients].
 *  2. EdgeSilenceAudioProcessor removes leading/trailing near-silence at each track boundary
 *     (keeping a short tail) so dead air baked into files cannot create a gap between tracks.
 *  3. SonicAudioProcessor resamples every sample rate to [SeamlessAudio.TARGET_SAMPLE_RATE_HZ].
 * Together with the 16-bit processing path this keeps one AudioTrack alive across every queue
 * boundary, including mixed-format queues. A deeper AudioTrack buffer absorbs the boundary
 * reconfigure (configure + processor flush + next decoder output) without audible underrun.
 */
@UnstableApi
private class PlaybackRenderersFactory(
    context: Context,
    private val mode: PlaybackAudioMode,
) : DefaultRenderersFactory(context) {
    init {
        setEnableDecoderFallback(true)
        setEnableAudioFloatOutput(mode.enableFloatOutput)
    }

    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>,
    ) {
        // No Media3 decoder extensions are packaged in this app; build the audio renderer directly
        // so float PCM can be requested only for lossless containers (see PlaybackAudioRenderer).
        out.add(
            PlaybackAudioRenderer(
                context = context,
                codecAdapterFactory = getCodecAdapterFactory(),
                mediaCodecSelector = mediaCodecSelector,
                enableDecoderFallback = enableDecoderFallback,
                eventHandler = eventHandler,
                eventListener = eventListener,
                audioSink = audioSink,
                mode = mode,
            ),
        )
    }

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink {
        if (!mode.usesSeamlessProcessorChain) {
            return DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .build()
        }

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
            setOutputSampleRateHz(mode.forcedSampleRateHz ?: SeamlessAudio.TARGET_SAMPLE_RATE_HZ)
        }
        val chain = SeamlessAudioProcessorChain(
            channelMixer = channelMixing,
            trimmer = trimmer,
            sonic = sonic,
        )
        return DefaultAudioSink.Builder(context)
            // Force the int16 processing path in normalized mode; float output would bypass the
            // chain for high-resolution PCM and recreate the AudioTrack between tracks.
            .setEnableFloatOutput(false)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .setAudioProcessorChain(chain)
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

/**
 * Media3 [MediaCodecAudioRenderer] that narrows float PCM requests to high-resolution FLAC
 * (24/32-bit on Android 10+). 16-bit FLAC and lossy codecs are pinned to 16-bit PCM so channel
 * mapping and encoder-delay/padding trimming stay active; other codecs (e.g. ALAC) keep Media3's
 * default negotiation so decoders that emit high-resolution PCM still take the sink float path.
 */
@UnstableApi
private class PlaybackAudioRenderer(
    context: Context,
    codecAdapterFactory: MediaCodecAdapter.Factory,
    mediaCodecSelector: MediaCodecSelector,
    enableDecoderFallback: Boolean,
    eventHandler: Handler,
    eventListener: AudioRendererEventListener,
    audioSink: AudioSink,
    private val mode: PlaybackAudioMode,
) : MediaCodecAudioRenderer(
    context,
    codecAdapterFactory,
    mediaCodecSelector,
    enableDecoderFallback,
    eventHandler,
    eventListener,
    audioSink,
) {
    override fun getMediaFormat(
        format: Format,
        codecMimeType: String,
        codecMaxInputSize: Int,
        codecOperatingRate: Float,
    ): MediaFormat {
        val mediaFormat = super.getMediaFormat(format, codecMimeType, codecMaxInputSize, codecOperatingRate)
        // Android 8/9 platform FLAC decoders only produce 16-bit; requesting float there adds a
        // conversion without recovering precision. Android 10+ decoders support float output.
        val canRequestHighResFloat = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val mime = format.sampleMimeType ?: codecMimeType
        val highResFloat =
            canRequestHighResFloat && mode.requestsFloatOutputFor(mime, format.pcmEncoding)
        if (mode.switchesToSixteenBitPcmFor(mime) && !highResFloat) {
            mediaFormat.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
        }
        return mediaFormat
    }
}
