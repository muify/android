package com.muify.app.update

import kotlin.math.abs

/**
 * Decision rules for the compact bottom update prompt.
 *
 * The gesture detector in `UpdatePrompt.kt` reads pixels and velocities; visibility and
 * swipe-to-dismiss decisions are pure functions so they can be unit tested without Compose.
 */
object UpdatePromptPolicy {
    /**
     * True when [availableVersion] should be announced. A missing/blank version never prompts,
     * and the version the user already dismissed stays hidden. A newer version (any different
     * value) prompts again.
     */
    fun shouldShowPrompt(availableVersion: String?, dismissedVersion: String?): Boolean {
        val available = availableVersion?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val dismissed = dismissedVersion?.trim()?.takeIf { it.isNotEmpty() }
        return available != dismissed
    }

    /**
     * True when releasing a drag at ([offsetX], [offsetY]) with ([velocityX], [velocityY]) should
     * dismiss the prompt.
     *
     * Horizontal travel or velocity counts in either direction. Vertical travel or velocity only
     * counts downward (`offsetY > 0` / `velocityY > 0`), so an upward drag or fling never
     * dismisses. A release dismisses when it passes either [distanceThresholdPx] or
     * [flingThresholdPx] (velocity is in pixels per second). NaN inputs, non-finite thresholds
     * and non-positive thresholds never dismiss.
     */
    fun shouldDismissSwipe(
        offsetX: Float,
        offsetY: Float,
        velocityX: Float,
        velocityY: Float,
        distanceThresholdPx: Float,
        flingThresholdPx: Float,
    ): Boolean {
        if (offsetX.isNaN() || offsetY.isNaN()) return false
        if (velocityX.isNaN() || velocityY.isNaN()) return false
        if (!distanceThresholdPx.isFinite() || !flingThresholdPx.isFinite()) return false
        if (distanceThresholdPx <= 0f || flingThresholdPx <= 0f) return false
        val draggedAway = abs(offsetX) >= distanceThresholdPx || offsetY >= distanceThresholdPx
        val flungAway = abs(velocityX) >= flingThresholdPx || velocityY >= flingThresholdPx
        return draggedAway || flungAway
    }

    /** Horizontal drag offset; non-finite input rests at the original position. */
    fun clampDragX(rawOffsetX: Float): Float = if (rawOffsetX.isFinite()) rawOffsetX else 0f

    /** Vertical drag offset; upward drags are clamped to rest so the card never lifts upward. */
    fun clampDragY(rawOffsetY: Float): Float =
        if (rawOffsetY.isFinite()) rawOffsetY.coerceAtLeast(0f) else 0f
}
