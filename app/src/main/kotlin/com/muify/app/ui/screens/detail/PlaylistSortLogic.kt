package com.muify.app.ui.screens.detail

import kotlin.math.roundToInt

/**
 * Pure reorder math for playlist sort mode. Kept free of Compose/Android types so the target
 * index rules and list move can be unit-tested on the JVM.
 *
 * A drag records the vertical distance [dragOffsetY] the pointer travelled from the row's
 * original slot; one row height equals one slot. The target is always clamped to the current
 * list, so dragging past either edge parks the row at the first/last slot.
 */

/** A resolved move from [fromIndex] to [toIndex], both valid indices of the current list. */
internal data class PlaylistReorder(val fromIndex: Int, val toIndex: Int)

/**
 * Resolves a finished drag on [trackId] against the current [trackIds] order.
 *
 * The source index is looked up from the live list instead of reusing the drag-start index,
 * so a playlist edit during the drag either targets the right slot or is dropped when the
 * row no longer exists. Returns `null` when nothing should move (removed track, invalid
 * gesture, or a target that equals the current index).
 */
internal fun planPlaylistReorder(
    trackIds: List<String>,
    trackId: String,
    dragOffsetY: Float,
    rowHeightPx: Float,
): PlaylistReorder? {
    val fromIndex = trackIds.indexOf(trackId)
    if (fromIndex < 0) return null
    val toIndex = reorderTargetIndex(fromIndex, dragOffsetY, rowHeightPx, trackIds.size) ?: return null
    if (toIndex == fromIndex) return null
    return PlaylistReorder(fromIndex, toIndex)
}

/**
 * Target slot for a row picked up at [fromIndex] and dragged [dragOffsetY] pixels in a list
 * of [itemCount] rows, each [rowHeightPx] tall.
 *
 * Ties round away from zero symmetrically, so half a row up or down advances one slot.
 * Returns `null` when the inputs cannot describe a move: empty list, out-of-range
 * [fromIndex], non-positive or non-finite [rowHeightPx], or a non-finite offset.
 * Otherwise the result is guaranteed to lie in `0 until itemCount`.
 */
internal fun reorderTargetIndex(
    fromIndex: Int,
    dragOffsetY: Float,
    rowHeightPx: Float,
    itemCount: Int,
): Int? {
    if (itemCount <= 0 || fromIndex !in 0 until itemCount) return null
    if (!rowHeightPx.isFinite() || rowHeightPx <= 0f || !dragOffsetY.isFinite()) return null
    // Clamp the delta before rounding so an extreme drag cannot overflow Int arithmetic.
    val maxDelta = (itemCount - 1).toFloat()
    val rowsDragged = (dragOffsetY / rowHeightPx).coerceIn(-maxDelta, maxDelta)
    val delta = if (rowsDragged < 0f) -(-rowsDragged).roundToInt() else rowsDragged.roundToInt()
    return (fromIndex + delta).coerceIn(0, itemCount - 1)
}

/**
 * Returns a copy of this list with the item at [fromIndex] moved to [toIndex], mirroring
 * `LibraryRepository.moveTrackInPlaylist`: remove first, then insert at the clamped target.
 * Invalid source indices, same-index moves, and empty lists return the receiver unchanged;
 * the original list is never mutated.
 */
internal fun <T> List<T>.moveItem(fromIndex: Int, toIndex: Int): List<T> {
    if (fromIndex !in indices) return this
    val target = toIndex.coerceIn(0, lastIndex)
    if (target == fromIndex) return this
    return toMutableList().apply {
        val item = removeAt(fromIndex)
        add(target, item)
    }
}
