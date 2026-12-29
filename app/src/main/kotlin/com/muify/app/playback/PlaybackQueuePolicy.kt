package com.muify.app.playback

import com.muify.app.model.Track
import java.util.Locale

/**
 * Chooses the output pipeline for the current queue.
 *
 * Lossless output is used only when the user kept "Lossless audio quality" on and every queued
 * track has the same canonical format (for example all FLAC). A mixed-format queue automatically
 * switches to the normalized 48 kHz / 16-bit seamless medley chain, preserving zero-pre-roll edge
 * trimming and sample-continuous transitions across format boundaries. Turning the setting off
 * forces the normalized chain for every queue.
 */
object PlaybackQueuePolicy {
    fun effectiveMode(losslessAudio: Boolean, formatSignatures: Collection<String>): PlaybackAudioMode {
        if (!losslessAudio) return PlaybackAudioMode.NORMALIZED_SEAMLESS
        if (formatSignatures.isEmpty()) return PlaybackAudioMode.LOSSLESS
        val first = formatSignatures.first()
        return if (formatSignatures.all { it == first }) {
            PlaybackAudioMode.LOSSLESS
        } else {
            PlaybackAudioMode.NORMALIZED_SEAMLESS
        }
    }

    fun formatSignature(track: Track): String = formatSignature(track.audioPath, track.cloudContentType)

    fun formatSignature(audioPath: String?, contentType: String?): String {
        val extension = normalizedExtension(audioPath)
        if (extension.isNotEmpty()) return extension
        val fromMime = normalizedMime(contentType)
        if (fromMime.isNotEmpty()) return fromMime
        return "unknown"
    }

    private fun normalizedExtension(audioPath: String?): String {
        if (audioPath.isNullOrBlank()) return ""
        val name = audioPath.substringBefore('?').substringAfterLast('/')
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot >= name.lastIndex) return ""
        val extension = name.substring(dot + 1).lowercase(Locale.US)
        return when (extension) {
            "m4b" -> "m4a"
            "oga" -> "ogg"
            "aif" -> "aiff"
            else -> extension
        }
    }

    private fun normalizedMime(contentType: String?): String {
        val mime = contentType?.substringBefore(';')?.trim()?.lowercase(Locale.US).orEmpty()
        if (mime.isEmpty()) return ""
        return when (mime) {
            "audio/flac", "audio/x-flac" -> "flac"
            "audio/mpeg", "audio/mp3", "audio/mpeg3" -> "mp3"
            "audio/mp4", "audio/x-m4a", "audio/m4a" -> "m4a"
            "audio/aac", "audio/mp4a-latm" -> "aac"
            "audio/ogg", "application/ogg", "audio/vorbis" -> "ogg"
            "audio/opus" -> "opus"
            "audio/wav", "audio/x-wav", "audio/wave" -> "wav"
            "audio/webm" -> "webm"
            "audio/aiff", "audio/x-aiff" -> "aiff"
            else -> {
                if (mime.startsWith("audio/")) {
                    mime.substringAfter('/').replace(';', ' ').trim().takeIf { it.isNotEmpty() } ?: ""
                } else {
                    ""
                }
            }
        }
    }
}
