package com.muify.app.playback

import com.muify.app.model.RepeatMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueLogicTest {
    private var counter = 0
    private fun uid(): String = "u${++counter}"
    private val reverseShuffle: (List<QueueEntry>) -> List<QueueEntry> = { it.reversed() }

    private fun contextSnapshot(
        tracks: List<String> = listOf("a", "b", "c", "d"),
        start: String = "b",
        shuffle: Boolean = false,
    ) = QueueLogic.playContext(
        trackIds = tracks,
        startTrackId = start,
        contextName = "Test Playlist",
        contextId = "playlist:test",
        shuffle = shuffle,
        uidFactory = ::uid,
        shuffler = reverseShuffle,
    )

    @Test
    fun `play context starts at selected track and keeps order`() {
        val snapshot = contextSnapshot()
        assertEquals(listOf("a", "b", "c", "d"), snapshot.entries.map { it.trackId })
        assertEquals("b", snapshot.currentEntry?.trackId)
        assertEquals(1, snapshot.currentIndex)
        assertEquals(snapshot.entries.map { it.uid }, snapshot.baseOrder)
        assertFalse(snapshot.shuffle)
        assertEquals(QueueOrigin.CONTEXT, snapshot.entries.first().origin)
    }

    @Test
    fun `play context falls back to first track when start missing`() {
        val snapshot = contextSnapshot(start = "zzz")
        assertEquals("a", snapshot.currentEntry?.trackId)
    }

    @Test
    fun `shuffled context keeps start first and preserves base order`() {
        val snapshot = contextSnapshot(shuffle = true)
        assertEquals("b", snapshot.currentEntry?.trackId)
        assertEquals(listOf("b", "d", "c", "a"), snapshot.entries.map { it.trackId })
        assertEquals(listOf("a", "b", "c", "d"), snapshot.baseOrder.map { uid -> snapshot.entries.first { it.uid == uid }.trackId })
        assertTrue(snapshot.shuffle)
    }

    @Test
    fun `toggle shuffle on keeps current first and manual queue next`() {
        var snapshot = contextSnapshot(start = "c")
        snapshot = QueueLogic.playNext(snapshot, "x", uid())
        snapshot = QueueLogic.addToQueue(snapshot, "y", uid())
        val current = snapshot.currentEntry!!
        assertEquals("c", current.trackId)
        assertEquals(listOf("a", "b", "c", "x", "y", "d"), snapshot.entries.map { it.trackId })

        // Current is the last context item, so there is no upcoming context to shuffle.
        val shuffled = QueueLogic.toggleShuffle(snapshot, reverseShuffle)
        assertTrue(shuffled.shuffle)
        assertEquals("c", shuffled.currentEntry?.trackId)
        assertEquals(listOf("a", "b", "c", "x", "y", "d"), shuffled.entries.map { it.trackId })

        val unshuffled = QueueLogic.toggleShuffle(shuffled, reverseShuffle)
        assertFalse(unshuffled.shuffle)
        assertEquals("c", unshuffled.currentEntry?.trackId)
        assertEquals(listOf("a", "b", "c", "x", "y", "d"), unshuffled.entries.map { it.trackId })
    }

    @Test
    fun `toggle shuffle shuffles only upcoming context and keeps history`() {
        var snapshot = contextSnapshot(tracks = listOf("a", "b", "c", "d"), start = "b")
        snapshot = QueueLogic.playNext(snapshot, "x", uid())
        assertEquals(listOf("a", "b", "x", "c", "d"), snapshot.entries.map { it.trackId })

        val shuffled = QueueLogic.toggleShuffle(snapshot, reverseShuffle)
        assertTrue(shuffled.shuffle)
        assertEquals("b", shuffled.currentEntry?.trackId)
        // History "a" stays before current; manual "x" stays next; upcoming context is shuffled.
        assertEquals(listOf("a", "b", "x", "d", "c"), shuffled.entries.map { it.trackId })
        assertEquals(listOf("a", "b", "x", "c", "d"), shuffled.baseOrder.map { uid -> shuffled.entries.first { it.uid == uid }.trackId })

        val unshuffled = QueueLogic.toggleShuffle(shuffled, reverseShuffle)
        assertFalse(unshuffled.shuffle)
        assertEquals("b", unshuffled.currentEntry?.trackId)
        assertEquals(listOf("a", "b", "x", "c", "d"), unshuffled.entries.map { it.trackId })
    }

    @Test
    fun `play next is LIFO and add to queue is FIFO before context remainder`() {
        var snapshot = contextSnapshot(tracks = listOf("a", "b", "c", "d"), start = "b")
        snapshot = QueueLogic.playNext(snapshot, "p1", uid())
        snapshot = QueueLogic.playNext(snapshot, "p2", uid())
        snapshot = QueueLogic.addToQueue(snapshot, "q1", uid())
        snapshot = QueueLogic.addToQueue(snapshot, "q2", uid())
        assertEquals(listOf("a", "b", "p2", "p1", "q1", "q2", "c", "d"), snapshot.entries.map { it.trackId })
        assertEquals(QueueOrigin.PLAY_NEXT, snapshot.entries[2].origin)
        assertEquals(QueueOrigin.ADD_TO_QUEUE, snapshot.entries[4].origin)
    }

    @Test
    fun `queue on empty context starts playing the added track`() {
        val empty = QueueSnapshot()
        val next = QueueLogic.playNext(empty, "a", "u1")
        assertEquals(listOf("a"), next.entries.map { it.trackId })
        assertEquals("a", next.currentEntry?.trackId)

        val add = QueueLogic.addToQueue(QueueSnapshot(), "b", "u2")
        assertEquals("b", add.currentEntry?.trackId)
        assertEquals(listOf("u2"), add.baseOrder)
    }

    @Test
    fun `add to queue while shuffled inserts into manual block`() {
        var snapshot = contextSnapshot(tracks = listOf("a", "b", "c", "d"), start = "a", shuffle = true)
        assertEquals(listOf("a", "d", "c", "b"), snapshot.entries.map { it.trackId })
        snapshot = QueueLogic.addToQueue(snapshot, "q", uid())
        assertEquals(listOf("a", "q", "d", "c", "b"), snapshot.entries.map { it.trackId })
        assertEquals(QueueOrigin.ADD_TO_QUEUE, snapshot.entry(snapshot.entries[1].uid)?.origin)
        // Base order places the queued item right after current so shuffle-off preserves it.
        val restored = QueueLogic.toggleShuffle(snapshot, reverseShuffle)
        assertEquals(listOf("a", "q", "b", "c", "d"), restored.entries.map { it.trackId })
    }

    @Test
    fun `remove upcoming entry keeps current and order`() {
        var snapshot = contextSnapshot()
        val target = snapshot.entries[2].uid
        snapshot = QueueLogic.removeEntry(snapshot, target)
        assertEquals(listOf("a", "b", "d"), snapshot.entries.map { it.trackId })
        assertEquals("b", snapshot.currentEntry?.trackId)
        assertEquals(3, snapshot.baseOrder.size)
    }

    @Test
    fun `remove current advances to next or previous`() {
        var snapshot = contextSnapshot()
        snapshot = QueueLogic.removeEntry(snapshot, snapshot.currentUid!!)
        assertEquals("c", snapshot.currentEntry?.trackId)
        snapshot = QueueLogic.removeEntry(snapshot, snapshot.currentUid!!)
        assertEquals("d", snapshot.currentEntry?.trackId)
        snapshot = QueueLogic.removeEntry(snapshot, snapshot.currentUid!!)
        assertEquals("a", snapshot.currentEntry?.trackId)
        snapshot = QueueLogic.removeEntry(snapshot, snapshot.currentUid!!)
        assertNull(snapshot.currentUid)
        assertTrue(snapshot.entries.isEmpty())
    }

    @Test
    fun `move upcoming refuses to move current or history`() {
        val snapshot = contextSnapshot() // current index 1
        val moved = QueueLogic.moveUpcoming(snapshot, 2, 3)
        assertEquals(listOf("a", "b", "d", "c"), moved.entries.map { it.trackId })
        // Moving the current or a past entry is refused.
        assertEquals(snapshot.entries, QueueLogic.moveUpcoming(snapshot, 1, 3).entries)
        assertEquals(snapshot.entries, QueueLogic.moveUpcoming(snapshot, 0, 3).entries)
        assertEquals(snapshot.entries, QueueLogic.moveUpcoming(snapshot, 3, 1).entries)
        // Shuffle-off keeps baseOrder aligned with manual active order.
        assertEquals(moved.entries.map { it.uid }, moved.baseOrder)
    }

    @Test
    fun `clear manual queue keeps context remainder`() {
        var snapshot = contextSnapshot()
        snapshot = QueueLogic.playNext(snapshot, "x", uid())
        snapshot = QueueLogic.addToQueue(snapshot, "y", uid())
        val cleared = QueueLogic.clearManualQueue(snapshot)
        assertEquals(listOf("a", "b", "c", "d"), cleared.entries.map { it.trackId })
        assertEquals("b", cleared.currentEntry?.trackId)
        assertEquals(snapshot.entries.map { it.uid }.filter { it != snapshot.entries[2].uid && it != snapshot.entries[3].uid }, cleared.baseOrder)
    }

    @Test
    fun `clear upcoming keeps current and history`() {
        val snapshot = contextSnapshot() // current b (index 1)
        val cleared = QueueLogic.clearUpcoming(snapshot)
        assertEquals(listOf("a", "b"), cleared.entries.map { it.trackId })
        assertEquals("b", cleared.currentEntry?.trackId)
        assertEquals(snapshot.entries.take(2).map { it.uid }, cleared.baseOrder)
    }

    @Test
    fun `repeat cycles off all one`() {
        assertEquals(RepeatMode.ALL, QueueLogic.cycleRepeat(RepeatMode.OFF))
        assertEquals(RepeatMode.ONE, QueueLogic.cycleRepeat(RepeatMode.ALL))
        assertEquals(RepeatMode.OFF, QueueLogic.cycleRepeat(RepeatMode.ONE))
    }

    @Test
    fun `restore drops missing tracks and repairs current and base order`() {
        var snapshot = contextSnapshot(tracks = listOf("a", "b", "c", "d"), start = "b")
        snapshot = snapshot.copy(positionMs = 12_345L)
        val restored = QueueLogic.restore(snapshot) { it != "b" && it != "d" }
        assertEquals(listOf("a", "c"), restored.entries.map { it.trackId })
        assertEquals("a", restored.currentEntry?.trackId)
        assertEquals(0L, restored.positionMs)
        assertEquals(restored.entries.map { it.uid }, restored.baseOrder)

        val allMissing = QueueLogic.restore(snapshot) { false }
        assertTrue(allMissing.entries.isEmpty())
        assertNull(allMissing.currentUid)
    }

    @Test
    fun `restore keeps current position when current track survives`() {
        val snapshot = contextSnapshot().copy(positionMs = 42_000L)
        val restored = QueueLogic.restore(snapshot) { true }
        assertEquals(42_000L, restored.positionMs)
        assertEquals(snapshot.currentUid, restored.currentUid)
    }
}
