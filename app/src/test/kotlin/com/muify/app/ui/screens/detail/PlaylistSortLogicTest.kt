package com.muify.app.ui.screens.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PlaylistSortLogicTest {
    private val rowHeight = 140f

    // ---------------------------------------------------------------------------------------
    // reorderTargetIndex
    // ---------------------------------------------------------------------------------------

    @Test
    fun `zero offset keeps the row in place`() {
        assertEquals(2, reorderTargetIndex(fromIndex = 2, dragOffsetY = 0f, rowHeightPx = rowHeight, itemCount = 5))
    }

    @Test
    fun `sub half row drift stays in place in both directions`() {
        assertEquals(2, reorderTargetIndex(2, 0.49f * rowHeight, rowHeight, 5))
        assertEquals(2, reorderTargetIndex(2, -0.49f * rowHeight, rowHeight, 5))
    }

    @Test
    fun `half row drift advances one slot symmetrically`() {
        assertEquals(3, reorderTargetIndex(2, 0.5f * rowHeight, rowHeight, 5))
        assertEquals(1, reorderTargetIndex(2, -0.5f * rowHeight, rowHeight, 5))
    }

    @Test
    fun `whole row offsets map to the matching slot`() {
        assertEquals(3, reorderTargetIndex(1, 2.4f * rowHeight, rowHeight, 5))
        assertEquals(4, reorderTargetIndex(1, 2.6f * rowHeight, rowHeight, 5))
        assertEquals(0, reorderTargetIndex(3, -2.6f * rowHeight, rowHeight, 5))
        assertEquals(1, reorderTargetIndex(4, -2.6f * rowHeight, rowHeight, 5))
    }

    @Test
    fun `drag down clamps to the last index`() {
        assertEquals(4, reorderTargetIndex(2, 10f * rowHeight, rowHeight, 5))
        assertEquals(4, reorderTargetIndex(4, rowHeight, rowHeight, 5))
    }

    @Test
    fun `drag up clamps to the first index`() {
        assertEquals(0, reorderTargetIndex(2, -10f * rowHeight, rowHeight, 5))
        assertEquals(0, reorderTargetIndex(0, -rowHeight, rowHeight, 5))
    }

    @Test
    fun `extreme offsets clamp without overflowing`() {
        assertEquals(4, reorderTargetIndex(2, Float.MAX_VALUE, rowHeight, 5))
        assertEquals(0, reorderTargetIndex(2, -Float.MAX_VALUE, rowHeight, 5))
    }

    @Test
    fun `single track playlist always targets itself`() {
        assertEquals(0, reorderTargetIndex(0, 5f * rowHeight, rowHeight, 1))
        assertEquals(0, reorderTargetIndex(0, -5f * rowHeight, rowHeight, 1))
    }

    @Test
    fun `invalid inputs return null`() {
        assertNull(reorderTargetIndex(0, rowHeight, rowHeight, 0))
        assertNull(reorderTargetIndex(0, rowHeight, rowHeight, -3))
        assertNull(reorderTargetIndex(-1, rowHeight, rowHeight, 5))
        assertNull(reorderTargetIndex(5, rowHeight, rowHeight, 5))
        assertNull(reorderTargetIndex(2, rowHeight, 0f, 5))
        assertNull(reorderTargetIndex(2, rowHeight, -rowHeight, 5))
        assertNull(reorderTargetIndex(2, rowHeight, Float.NaN, 5))
        assertNull(reorderTargetIndex(2, rowHeight, Float.POSITIVE_INFINITY, 5))
        assertNull(reorderTargetIndex(2, Float.NaN, rowHeight, 5))
        assertNull(reorderTargetIndex(2, Float.POSITIVE_INFINITY, rowHeight, 5))
        assertNull(reorderTargetIndex(2, Float.NEGATIVE_INFINITY, rowHeight, 5))
    }

    // ---------------------------------------------------------------------------------------
    // planPlaylistReorder
    // ---------------------------------------------------------------------------------------

    @Test
    fun `plan resolves the current index from the live playlist`() {
        val ids = listOf("a", "b", "c", "d")
        // Row "c" sits at index 2 now, regardless of where it was when the drag started.
        assertEquals(PlaylistReorder(2, 0), planPlaylistReorder(ids, "c", -3f * rowHeight, rowHeight))
        assertEquals(PlaylistReorder(2, 3), planPlaylistReorder(ids, "c", 3f * rowHeight, rowHeight))
    }

    @Test
    fun `plan clamps the target to playlist bounds`() {
        val ids = listOf("a", "b", "c")
        assertEquals(PlaylistReorder(0, 2), planPlaylistReorder(ids, "a", 10f * rowHeight, rowHeight))
        assertEquals(PlaylistReorder(2, 0), planPlaylistReorder(ids, "c", -10f * rowHeight, rowHeight))
    }

    @Test
    fun `plan drops a drag whose track is no longer in the playlist`() {
        assertNull(planPlaylistReorder(listOf("a", "b", "c"), "gone", rowHeight, rowHeight))
        assertNull(planPlaylistReorder(emptyList(), "a", rowHeight, rowHeight))
    }

    @Test
    fun `plan returns null for a same-index no-op`() {
        assertNull(planPlaylistReorder(listOf("a", "b", "c"), "b", 0f, rowHeight))
        assertNull(planPlaylistReorder(listOf("a", "b", "c"), "b", 0.49f * rowHeight, rowHeight))
        assertNull(planPlaylistReorder(listOf("a", "b", "c"), "b", -0.49f * rowHeight, rowHeight))
    }

    // ---------------------------------------------------------------------------------------
    // moveItem
    // ---------------------------------------------------------------------------------------

    @Test
    fun `moveItem moves an item forward`() {
        assertEquals(listOf("b", "c", "a", "d"), listOf("a", "b", "c", "d").moveItem(0, 2))
    }

    @Test
    fun `moveItem moves an item backward`() {
        assertEquals(listOf("a", "d", "b", "c"), listOf("a", "b", "c", "d").moveItem(3, 1))
    }

    @Test
    fun `moveItem clamps the target to the list bounds`() {
        assertEquals(listOf("b", "c", "d", "a"), listOf("a", "b", "c", "d").moveItem(0, 99))
        assertEquals(listOf("c", "a", "b", "d"), listOf("a", "b", "c", "d").moveItem(2, -5))
        assertEquals(listOf("d", "a", "b", "c"), listOf("a", "b", "c", "d").moveItem(3, 0))
    }

    @Test
    fun `moveItem no-ops on same or invalid source index and returns the receiver`() {
        val items = listOf("a", "b", "c")
        assertSame(items, items.moveItem(1, 1))
        assertSame(items, items.moveItem(-1, 2))
        assertSame(items, items.moveItem(3, 0))
        val empty = emptyList<String>()
        assertSame(empty, empty.moveItem(0, 0))
    }

    @Test
    fun `moveItem never mutates the source list`() {
        val source = mutableListOf("a", "b", "c", "d")
        val moved = source.moveItem(1, 3)
        assertEquals(listOf("a", "b", "c", "d"), source)
        assertEquals(listOf("a", "c", "d", "b"), moved)
    }

    @Test
    fun `plan and moveItem compose into the final playlist order`() {
        val ids = listOf("a", "b", "c", "d", "e")
        val plan = planPlaylistReorder(ids, "b", 2.6f * rowHeight, rowHeight)
        assertEquals(PlaylistReorder(1, 4), plan)
        val resolved = plan!!
        assertEquals(listOf("a", "c", "d", "e", "b"), ids.moveItem(resolved.fromIndex, resolved.toIndex))
    }
}
