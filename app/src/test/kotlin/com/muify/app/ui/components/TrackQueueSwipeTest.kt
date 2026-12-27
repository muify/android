package com.muify.app.ui.components

import com.muify.app.ui.TrackQueueSwipe
import com.muify.app.ui.TrackQueueSwipe.Axis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackQueueSwipeTest {
    private val maxReveal = 112f
    private val commit = 72f
    private val slop = 8f

    // ---------------------------------------------------------------------------------------
    // clampOffset
    // ---------------------------------------------------------------------------------------

    @Test
    fun `right drag within bounds keeps its offset`() {
        assertEquals(40f, TrackQueueSwipe.clampOffset(40f, maxReveal), 0f)
        assertEquals(111.5f, TrackQueueSwipe.clampOffset(111.5f, maxReveal), 0f)
    }

    @Test
    fun `right drag past the reveal limit is clamped`() {
        assertEquals(maxReveal, TrackQueueSwipe.clampOffset(150f, maxReveal), 0f)
        assertEquals(maxReveal, TrackQueueSwipe.clampOffset(Float.MAX_VALUE, maxReveal), 0f)
    }

    @Test
    fun `left drag is clamped to rest so opposite direction does nothing`() {
        assertEquals(0f, TrackQueueSwipe.clampOffset(-10f, maxReveal), 0f)
        assertEquals(0f, TrackQueueSwipe.clampOffset(-maxReveal, maxReveal), 0f)
        assertEquals(0f, TrackQueueSwipe.clampOffset(-Float.MAX_VALUE, maxReveal), 0f)
    }

    @Test
    fun `clampOffset boundary values`() {
        assertEquals(0f, TrackQueueSwipe.clampOffset(0f, maxReveal), 0f)
        assertEquals(maxReveal, TrackQueueSwipe.clampOffset(maxReveal, maxReveal), 0f)
        assertEquals(maxReveal, TrackQueueSwipe.clampOffset(maxReveal + 0.1f, maxReveal), 0f)
        assertEquals(9.9f, TrackQueueSwipe.clampOffset(9.9f, 9.9f), 0f)
    }

    @Test
    fun `clampOffset handles degenerate and non-finite inputs`() {
        assertEquals(0f, TrackQueueSwipe.clampOffset(40f, 0f), 0f)
        assertEquals(0f, TrackQueueSwipe.clampOffset(40f, -10f), 0f)
        assertEquals(0f, TrackQueueSwipe.clampOffset(40f, Float.NaN), 0f)
        assertEquals(0f, TrackQueueSwipe.clampOffset(40f, Float.POSITIVE_INFINITY), 0f)
        assertEquals(0f, TrackQueueSwipe.clampOffset(Float.NaN, maxReveal), 0f)
        assertEquals(maxReveal, TrackQueueSwipe.clampOffset(Float.POSITIVE_INFINITY, maxReveal), 0f)
        assertEquals(0f, TrackQueueSwipe.clampOffset(Float.NEGATIVE_INFINITY, maxReveal), 0f)
    }

    // ---------------------------------------------------------------------------------------
    // shouldCommit
    // ---------------------------------------------------------------------------------------

    @Test
    fun `release past the threshold on the right commits`() {
        assertTrue(TrackQueueSwipe.shouldCommit(commit, commit))
        assertTrue(TrackQueueSwipe.shouldCommit(80f, commit))
        assertTrue(TrackQueueSwipe.shouldCommit(maxReveal, commit))
    }

    @Test
    fun `release before the threshold does not commit`() {
        assertFalse(TrackQueueSwipe.shouldCommit(20f, commit))
        assertFalse(TrackQueueSwipe.shouldCommit(commit - 0.01f, commit))
        assertFalse(TrackQueueSwipe.shouldCommit(0f, commit))
    }

    @Test
    fun `leftward release never commits`() {
        assertFalse(TrackQueueSwipe.shouldCommit(-commit, commit))
        assertFalse(TrackQueueSwipe.shouldCommit(-200f, commit))
        assertFalse(TrackQueueSwipe.shouldCommit(Float.NEGATIVE_INFINITY, commit))
    }

    @Test
    fun `threshold boundary is inclusive within float resolution`() {
        assertTrue(TrackQueueSwipe.shouldCommit(72f, 72f))
        assertFalse(TrackQueueSwipe.shouldCommit(71.999f, 72f))
        assertTrue(TrackQueueSwipe.shouldCommit(72.001f, 72f))
    }

    @Test
    fun `shouldCommit handles degenerate and non-finite inputs`() {
        assertFalse(TrackQueueSwipe.shouldCommit(100f, 0f))
        assertFalse(TrackQueueSwipe.shouldCommit(100f, -5f))
        assertFalse(TrackQueueSwipe.shouldCommit(100f, Float.NaN))
        assertFalse(TrackQueueSwipe.shouldCommit(100f, Float.POSITIVE_INFINITY))
        assertFalse(TrackQueueSwipe.shouldCommit(Float.NaN, commit))
        assertFalse(TrackQueueSwipe.shouldCommit(Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY))
        assertTrue(TrackQueueSwipe.shouldCommit(Float.POSITIVE_INFINITY, commit))
    }

    // ---------------------------------------------------------------------------------------
    // decideAxis
    // ---------------------------------------------------------------------------------------

    @Test
    fun `horizontal movement locks horizontal in either direction`() {
        assertEquals(Axis.Horizontal, TrackQueueSwipe.decideAxis(20f, 3f, slop))
        assertEquals(Axis.Horizontal, TrackQueueSwipe.decideAxis(9f, 0f, slop))
        assertEquals(Axis.Horizontal, TrackQueueSwipe.decideAxis(-20f, -3f, slop))
    }

    @Test
    fun `vertical movement and ties defer to list scrolling`() {
        assertEquals(Axis.Vertical, TrackQueueSwipe.decideAxis(2f, -20f, slop))
        assertEquals(Axis.Vertical, TrackQueueSwipe.decideAxis(0f, 9f, slop))
        assertEquals(Axis.Vertical, TrackQueueSwipe.decideAxis(20f, 20f, slop))
        assertEquals(Axis.Vertical, TrackQueueSwipe.decideAxis(-20f, 20f, slop))
        assertEquals(Axis.Vertical, TrackQueueSwipe.decideAxis(30f, -31f, slop))
    }

    @Test
    fun `diagonal horizontal dominant locks horizontal`() {
        assertEquals(Axis.Horizontal, TrackQueueSwipe.decideAxis(30f, 20f, slop))
        assertEquals(Axis.Horizontal, TrackQueueSwipe.decideAxis(-30f, -20f, slop))
        assertEquals(Axis.Horizontal, TrackQueueSwipe.decideAxis(9f, 8f, slop))
    }

    @Test
    fun `stay unlocked until movement exceeds touch slop`() {
        assertEquals(Axis.None, TrackQueueSwipe.decideAxis(0f, 0f, slop))
        assertEquals(Axis.None, TrackQueueSwipe.decideAxis(5f, -6f, slop))
        assertEquals(Axis.None, TrackQueueSwipe.decideAxis(slop, 0f, slop))
        assertEquals(Axis.None, TrackQueueSwipe.decideAxis(0f, -slop, slop))
        assertEquals(Axis.None, TrackQueueSwipe.decideAxis(-slop, slop, slop))
    }

    @Test
    fun `axis decision on the slop boundary`() {
        assertEquals(Axis.Horizontal, TrackQueueSwipe.decideAxis(slop + 0.01f, slop, slop))
        assertEquals(Axis.Vertical, TrackQueueSwipe.decideAxis(slop, slop + 0.01f, slop))
        assertEquals(Axis.Vertical, TrackQueueSwipe.decideAxis(-slop - 0.01f, slop + 0.01f, slop))
    }

    @Test
    fun `decideAxis handles degenerate and non-finite inputs`() {
        assertEquals(Axis.None, TrackQueueSwipe.decideAxis(Float.NaN, 20f, slop))
        assertEquals(Axis.None, TrackQueueSwipe.decideAxis(20f, Float.NaN, slop))
        assertEquals(Axis.None, TrackQueueSwipe.decideAxis(Float.POSITIVE_INFINITY, 0f, slop))
        assertEquals(Axis.None, TrackQueueSwipe.decideAxis(0f, Float.NEGATIVE_INFINITY, slop))
        assertEquals(Axis.None, TrackQueueSwipe.decideAxis(20f, 0f, Float.NaN))
        assertEquals(Axis.None, TrackQueueSwipe.decideAxis(20f, 0f, 0f))
        assertEquals(Axis.None, TrackQueueSwipe.decideAxis(20f, 0f, -1f))
    }

    // ---------------------------------------------------------------------------------------
    // End-to-end swipe math
    // ---------------------------------------------------------------------------------------

    @Test
    fun `drag past threshold then release commits and clamps overshoot`() {
        assertEquals(Axis.Horizontal, TrackQueueSwipe.decideAxis(80f, 6f, slop))
        val offset = TrackQueueSwipe.clampOffset(80f, maxReveal)
        assertEquals(80f, offset, 0f)
        assertTrue(TrackQueueSwipe.shouldCommit(offset, commit))

        val overshoot = TrackQueueSwipe.clampOffset(300f, maxReveal)
        assertEquals(maxReveal, overshoot, 0f)
        assertTrue(TrackQueueSwipe.shouldCommit(overshoot, commit))
    }

    @Test
    fun `short right swipe does not commit`() {
        assertEquals(Axis.Horizontal, TrackQueueSwipe.decideAxis(60f, 2f, slop))
        val offset = TrackQueueSwipe.clampOffset(60f, maxReveal)
        assertFalse(TrackQueueSwipe.shouldCommit(offset, commit))
    }

    @Test
    fun `left swipe is captured horizontally but clamped and never commits`() {
        assertEquals(Axis.Horizontal, TrackQueueSwipe.decideAxis(-90f, 2f, slop))
        val offset = TrackQueueSwipe.clampOffset(-90f, maxReveal)
        assertEquals(0f, offset, 0f)
        assertFalse(TrackQueueSwipe.shouldCommit(offset, commit))
    }

    @Test
    fun `vertical scroll gesture never commits`() {
        assertEquals(Axis.Vertical, TrackQueueSwipe.decideAxis(20f, 60f, slop))
        // Vertical gestures never move the row, so the clamped offset stays at rest.
        assertFalse(TrackQueueSwipe.shouldCommit(TrackQueueSwipe.clampOffset(0f, maxReveal), commit))
    }

    @Test
    fun `config is sane`() {
        assertTrue(TrackQueueSwipe.MaxRevealWidth.value > 0f)
        assertTrue(TrackQueueSwipe.CommitDistance.value > 0f)
        assertTrue(TrackQueueSwipe.CommitDistance < TrackQueueSwipe.MaxRevealWidth)
    }
}
