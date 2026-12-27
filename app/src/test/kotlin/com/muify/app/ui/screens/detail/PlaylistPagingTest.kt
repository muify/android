package com.muify.app.ui.screens.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistPagingTest {
    private fun ids(count: Int): List<String> = List(count) { "t$it" }

    @Test
    fun `pages of 100 walk a large playlist to the end`() {
        val all = ids(250)

        val first = playlistPageSlice(all, 0)
        assertEquals(100, first.ids.size)
        assertEquals("t0", first.ids.first())
        assertEquals("t99", first.ids.last())
        assertEquals(100, first.nextOffset)
        assertTrue(first.hasMore)
        assertEquals(250, first.totalCount)

        val second = playlistPageSlice(all, first.nextOffset)
        assertEquals("t100", second.ids.first())
        assertEquals("t199", second.ids.last())
        assertEquals(200, second.nextOffset)
        assertTrue(second.hasMore)

        val third = playlistPageSlice(all, second.nextOffset)
        assertEquals(50, third.ids.size)
        assertEquals("t200", third.ids.first())
        assertEquals("t249", third.ids.last())
        assertEquals(250, third.nextOffset)
        assertFalse(third.hasMore)
    }

    @Test
    fun `exactly one page does not report more`() {
        val page = playlistPageSlice(ids(100), 0)
        assertEquals(100, page.ids.size)
        assertEquals(100, page.nextOffset)
        assertFalse(page.hasMore)
    }

    @Test
    fun `empty, negative and past-the-end offsets stay bounded`() {
        val empty = playlistPageSlice(emptyList(), 0)
        assertTrue(empty.ids.isEmpty())
        assertEquals(0, empty.nextOffset)
        assertFalse(empty.hasMore)

        val clamped = playlistPageSlice(ids(5), -20)
        assertEquals(0, clamped.offset)
        assertEquals(5, clamped.ids.size)

        val pastEnd = playlistPageSlice(ids(5), 99)
        assertEquals(5, pastEnd.offset)
        assertTrue(pastEnd.ids.isEmpty())
        assertEquals(5, pastEnd.nextOffset)
        assertFalse(pastEnd.hasMore)
    }

    @Test
    fun `custom page size and non-positive sizes are handled safely`() {
        val small = playlistPageSlice(ids(5), 2, pageSize = 2)
        assertEquals(listOf("t2", "t3"), small.ids)
        assertEquals(4, small.nextOffset)
        assertTrue(small.hasMore)

        val zero = playlistPageSlice(ids(3), 0, pageSize = 0)
        assertEquals(1, zero.ids.size)
        assertTrue(zero.hasMore)
    }
}
