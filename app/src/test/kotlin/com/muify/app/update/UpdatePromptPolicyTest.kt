package com.muify.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatePromptPolicyTest {
    private val distance = 56f
    private val fling = 600f

    // ---------------------------------------------------------------------------------------
    // shouldShowPrompt
    // ---------------------------------------------------------------------------------------

    @Test
    fun `missing or blank version never prompts`() {
        assertFalse(UpdatePromptPolicy.shouldShowPrompt(null, null))
        assertFalse(UpdatePromptPolicy.shouldShowPrompt(null, "1.2.0"))
        assertFalse(UpdatePromptPolicy.shouldShowPrompt("", null))
        assertFalse(UpdatePromptPolicy.shouldShowPrompt("   ", "1.2.0"))
    }

    @Test
    fun `new available version prompts when nothing was dismissed`() {
        assertTrue(UpdatePromptPolicy.shouldShowPrompt("1.2.1", null))
        assertTrue(UpdatePromptPolicy.shouldShowPrompt("1.2.1", ""))
        assertTrue(UpdatePromptPolicy.shouldShowPrompt("1.2.1", "   "))
    }

    @Test
    fun `dismissing the current version keeps it hidden`() {
        assertFalse(UpdatePromptPolicy.shouldShowPrompt("1.2.1", "1.2.1"))
        assertFalse(UpdatePromptPolicy.shouldShowPrompt(" 1.2.1 ", "1.2.1"))
    }

    @Test
    fun `a newer version prompts again after an older one was dismissed`() {
        assertTrue(UpdatePromptPolicy.shouldShowPrompt("1.2.2", "1.2.1"))
        assertTrue(UpdatePromptPolicy.shouldShowPrompt("1.2.1", "1.2.0"))
        assertTrue(UpdatePromptPolicy.shouldShowPrompt("2.0.0", "1.9.9"))
    }

    // ---------------------------------------------------------------------------------------
    // shouldDismissSwipe — distance
    // ---------------------------------------------------------------------------------------

    @Test
    fun `downward drag past the distance threshold dismisses`() {
        assertTrue(UpdatePromptPolicy.shouldDismissSwipe(0f, distance, 0f, 0f, distance, fling))
        assertTrue(UpdatePromptPolicy.shouldDismissSwipe(0f, distance + 30f, 0f, 0f, distance, fling))
    }

    @Test
    fun `drag in either horizontal direction past the threshold dismisses`() {
        assertTrue(UpdatePromptPolicy.shouldDismissSwipe(distance, 0f, 0f, 0f, distance, fling))
        assertTrue(UpdatePromptPolicy.shouldDismissSwipe(-distance, 0f, 0f, 0f, distance, fling))
        assertTrue(UpdatePromptPolicy.shouldDismissSwipe(-distance - 20f, 12f, 0f, 0f, distance, fling))
    }

    @Test
    fun `short drags below the distance threshold settle back`() {
        assertFalse(UpdatePromptPolicy.shouldDismissSwipe(0f, 0f, 0f, 0f, distance, fling))
        assertFalse(UpdatePromptPolicy.shouldDismissSwipe(0f, distance - 0.01f, 0f, 0f, distance, fling))
        assertFalse(UpdatePromptPolicy.shouldDismissSwipe(distance - 0.01f, 0f, 0f, 0f, distance, fling))
        assertFalse(UpdatePromptPolicy.shouldDismissSwipe(-distance + 0.01f, 10f, 0f, 0f, distance, fling))
    }

    @Test
    fun `upward drags never dismiss even when they travel far`() {
        assertFalse(UpdatePromptPolicy.shouldDismissSwipe(0f, -distance, 0f, 0f, distance, fling))
        assertFalse(UpdatePromptPolicy.shouldDismissSwipe(0f, -distance * 4f, 0f, 0f, distance, fling))
    }

    // ---------------------------------------------------------------------------------------
    // shouldDismissSwipe — fling
    // ---------------------------------------------------------------------------------------

    @Test
    fun `downward fling dismisses even with a short drag`() {
        assertTrue(UpdatePromptPolicy.shouldDismissSwipe(0f, 8f, 0f, fling, distance, fling))
        assertTrue(UpdatePromptPolicy.shouldDismissSwipe(0f, 0f, 0f, fling * 1.5f, distance, fling))
    }

    @Test
    fun `horizontal fling dismisses in either direction`() {
        assertTrue(UpdatePromptPolicy.shouldDismissSwipe(6f, 0f, fling, 0f, distance, fling))
        assertTrue(UpdatePromptPolicy.shouldDismissSwipe(-6f, 4f, -fling * 1.2f, 0f, distance, fling))
    }

    @Test
    fun `slow releases below both thresholds settle back`() {
        assertFalse(UpdatePromptPolicy.shouldDismissSwipe(0f, distance - 1f, 0f, fling - 1f, distance, fling))
        assertFalse(UpdatePromptPolicy.shouldDismissSwipe(distance - 1f, 0f, fling - 1f, 0f, distance, fling))
        assertFalse(UpdatePromptPolicy.shouldDismissSwipe(-distance + 1f, 2f, -fling + 1f, 100f, distance, fling))
    }

    @Test
    fun `upward fling never dismisses`() {
        assertFalse(UpdatePromptPolicy.shouldDismissSwipe(0f, 0f, 0f, -fling, distance, fling))
        assertFalse(UpdatePromptPolicy.shouldDismissSwipe(0f, -10f, 0f, -fling * 2f, distance, fling))
        assertFalse(UpdatePromptPolicy.shouldDismissSwipe(0f, -120f, 0f, -fling * 3f, distance, fling))
    }

    @Test
    fun `thresholds are inclusive`() {
        assertTrue(UpdatePromptPolicy.shouldDismissSwipe(0f, distance, 0f, 0f, distance, fling))
        assertTrue(UpdatePromptPolicy.shouldDismissSwipe(0f, 0f, 0f, fling, distance, fling))
        assertTrue(UpdatePromptPolicy.shouldDismissSwipe(-distance, 0f, 0f, 0f, distance, fling))
        assertTrue(UpdatePromptPolicy.shouldDismissSwipe(0f, 0f, -fling, 0f, distance, fling))
    }

    @Test
    fun `NaN inputs and invalid thresholds never dismiss`() {
        assertFalse(UpdatePromptPolicy.shouldDismissSwipe(Float.NaN, 80f, 0f, 0f, distance, fling))
        assertFalse(UpdatePromptPolicy.shouldDismissSwipe(0f, Float.NaN, 0f, 0f, distance, fling))
        assertFalse(UpdatePromptPolicy.shouldDismissSwipe(0f, 80f, Float.NaN, 0f, distance, fling))
        assertFalse(UpdatePromptPolicy.shouldDismissSwipe(0f, 80f, 0f, Float.NaN, distance, fling))
        assertFalse(UpdatePromptPolicy.shouldDismissSwipe(0f, 80f, 0f, 0f, Float.NaN, fling))
        assertFalse(UpdatePromptPolicy.shouldDismissSwipe(0f, 80f, 0f, 0f, distance, Float.POSITIVE_INFINITY))
        assertFalse(UpdatePromptPolicy.shouldDismissSwipe(80f, 80f, 900f, 900f, 0f, 0f))
        assertFalse(UpdatePromptPolicy.shouldDismissSwipe(80f, 80f, 900f, 900f, -1f, fling))
        assertFalse(UpdatePromptPolicy.shouldDismissSwipe(80f, 80f, 900f, 900f, distance, -1f))
    }

    @Test
    fun `infinite inward motion counts but infinite upward motion does not`() {
        assertTrue(UpdatePromptPolicy.shouldDismissSwipe(0f, 80f, 0f, Float.POSITIVE_INFINITY, distance, fling))
        assertTrue(UpdatePromptPolicy.shouldDismissSwipe(0f, Float.POSITIVE_INFINITY, 0f, 0f, distance, fling))
        assertTrue(UpdatePromptPolicy.shouldDismissSwipe(Float.POSITIVE_INFINITY, 0f, 0f, 0f, distance, fling))
        assertTrue(UpdatePromptPolicy.shouldDismissSwipe(Float.NEGATIVE_INFINITY, 0f, 0f, 0f, distance, fling))
        assertFalse(
            UpdatePromptPolicy.shouldDismissSwipe(
                0f,
                Float.NEGATIVE_INFINITY,
                0f,
                Float.NEGATIVE_INFINITY,
                distance,
                fling,
            ),
        )
    }

    // ---------------------------------------------------------------------------------------
    // Drag clamping
    // ---------------------------------------------------------------------------------------

    @Test
    fun `vertical drag is clamped so upward movement cannot lift the card`() {
        assertEquals(0f, UpdatePromptPolicy.clampDragY(-1f), 0f)
        assertEquals(0f, UpdatePromptPolicy.clampDragY(-80f), 0f)
        assertEquals(0f, UpdatePromptPolicy.clampDragY(Float.NEGATIVE_INFINITY), 0f)
        assertEquals(24f, UpdatePromptPolicy.clampDragY(24f), 0f)
        assertEquals(80f, UpdatePromptPolicy.clampDragY(80f), 0f)
    }

    @Test
    fun `horizontal drag follows either direction but rejects non-finite input`() {
        assertEquals(-40f, UpdatePromptPolicy.clampDragX(-40f), 0f)
        assertEquals(40f, UpdatePromptPolicy.clampDragX(40f), 0f)
        assertEquals(0f, UpdatePromptPolicy.clampDragX(Float.NaN), 0f)
        assertEquals(0f, UpdatePromptPolicy.clampDragX(Float.POSITIVE_INFINITY), 0f)
        assertEquals(0f, UpdatePromptPolicy.clampDragX(Float.NEGATIVE_INFINITY), 0f)
        assertEquals(0f, UpdatePromptPolicy.clampDragY(Float.NaN), 0f)
        assertEquals(0f, UpdatePromptPolicy.clampDragY(Float.POSITIVE_INFINITY), 0f)
    }
}
