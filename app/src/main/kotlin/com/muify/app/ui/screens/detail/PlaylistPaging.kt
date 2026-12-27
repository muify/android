package com.muify.app.ui.screens.detail

import com.muify.app.model.Track

/** Number of playlist rows loaded per page as the user scrolls to the bottom. */
internal const val PLAYLIST_PAGE_SIZE = 100

/** Resolved slice of a playlist, used by [com.muify.app.ui.MuifyViewModel.loadPlaylistPage]. */
data class PlaylistPage(
    val tracks: List<Track> = emptyList(),
    val offset: Int = 0,
    val nextOffset: Int = 0,
    val hasMore: Boolean = false,
    val totalCount: Int = 0,
    /** Number of rows on this page recovered from the Muify Cloud archive instead of local data. */
    val cloudResolved: Int = 0,
)

/** Bounds of one playlist page in [trackIds] order. Pure Kotlin so paging edge cases are testable. */
internal data class PlaylistPageSlice(
    val ids: List<String>,
    val offset: Int,
    val nextOffset: Int,
    val hasMore: Boolean,
    val totalCount: Int,
)

/**
 * Slices [trackIds] into pages of at most [pageSize] ids. Offsets past the end return an empty
 * final page; [nextOffset] never moves backwards and never exceeds [trackIds] size.
 */
internal fun playlistPageSlice(
    trackIds: List<String>,
    offset: Int,
    pageSize: Int = PLAYLIST_PAGE_SIZE,
): PlaylistPageSlice {
    val total = trackIds.size
    val size = pageSize.coerceAtLeast(1)
    val start = offset.coerceIn(0, total)
    val end = minOf(start + size, total)
    val ids = if (start == end) emptyList() else trackIds.subList(start, end).toList()
    return PlaylistPageSlice(
        ids = ids,
        offset = start,
        nextOffset = end,
        hasMore = end < total,
        totalCount = total,
    )
}
