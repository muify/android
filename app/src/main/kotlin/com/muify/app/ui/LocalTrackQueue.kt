package com.muify.app.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.muify.app.model.Track
import kotlin.math.abs

/**
 * App-wide "add to queue" action for track rows. Provided once by the root alongside
 * [LocalOverlays] so every [com.muify.app.ui.components.MuifyTrackRow] can append its track
 * to the end of the queue without threading a callback through each list screen.
 */
val LocalTrackQueue = staticCompositionLocalOf<(Track) -> Unit> { {} }

/**
 * Policy for the swipe-right add-to-queue gesture on track rows.
 *
 * Gesture detection lives in `TrackRow.kt`; axis locking, offset clamping and the release
 * decision are pure functions so they can be unit tested without a Compose runtime.
 */
object TrackQueueSwipe {
    /** Farthest the row travels right; also the width of the revealed queue affordance. */
    val MaxRevealWidth: Dp = 112.dp

    /** Rightward travel required before releasing appends the track to the queue. */
    val CommitDistance: Dp = 72.dp

    /** Which axis owns a drag once it leaves the touch-slop dead zone. */
    enum class Axis { None, Horizontal, Vertical }

    /**
     * Clamps a raw horizontal drag offset to the allowed range. Right swipes stop at
     * [maxOffsetPx]; left swipes rest at zero and therefore never reveal anything.
     * Degenerate bounds or NaN inputs fall back to rest.
     */
    fun clampOffset(rawOffsetPx: Float, maxOffsetPx: Float): Float {
        if (rawOffsetPx.isNaN() || !maxOffsetPx.isFinite() || maxOffsetPx <= 0f) return 0f
        return rawOffsetPx.coerceIn(0f, maxOffsetPx)
    }

    /**
     * Locks the gesture to one axis after [touchSlop] is exceeded. Horizontal wins only when
     * it clearly dominates; vertical movement and exact ties stay with the list so scrolling
     * can never queue a track.
     */
    fun decideAxis(totalX: Float, totalY: Float, touchSlop: Float): Axis {
        if (!totalX.isFinite() || !totalY.isFinite() || !touchSlop.isFinite() || touchSlop <= 0f) {
            return Axis.None
        }
        val absX = abs(totalX)
        val absY = abs(totalY)
        if (absX <= touchSlop && absY <= touchSlop) return Axis.None
        return if (absX > absY) Axis.Horizontal else Axis.Vertical
    }

    /**
     * Whether releasing at [offsetPx] (already clamped) commits the queue action. The row
     * must be at least [commitThresholdPx] to the right; leftward offsets, non-positive
     * thresholds and non-finite values never commit.
     */
    fun shouldCommit(offsetPx: Float, commitThresholdPx: Float): Boolean {
        if (offsetPx.isNaN() || !commitThresholdPx.isFinite() || commitThresholdPx <= 0f) return false
        return offsetPx >= commitThresholdPx
    }
}
