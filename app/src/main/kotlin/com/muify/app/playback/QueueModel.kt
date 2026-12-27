package com.muify.app.playback

import com.muify.app.model.RepeatMode
import kotlinx.serialization.Serializable

@Serializable
enum class QueueOrigin { CONTEXT, PLAY_NEXT, ADD_TO_QUEUE }

@Serializable
data class QueueEntry(
    val uid: String,
    val trackId: String,
    val origin: QueueOrigin = QueueOrigin.CONTEXT,
)

/**
 * The single source of truth for playback order. ExoPlayer's own shuffle is never used;
 * [entries] is always the exact order that plays. [baseOrder] preserves the unshuffled
 * order so toggling shuffle off returns to the context order.
 */
@Serializable
data class QueueSnapshot(
    val entries: List<QueueEntry> = emptyList(),
    val baseOrder: List<String> = emptyList(),
    val currentUid: String? = null,
    val positionMs: Long = 0L,
    val shuffle: Boolean = false,
    val repeatMode: Int = RepeatMode.OFF,
    val contextName: String = "",
    val contextId: String = "",
) {
    val currentIndex: Int get() = entries.indexOfFirst { it.uid == currentUid }
    val currentEntry: QueueEntry? get() = entries.getOrNull(currentIndex)
    val upcoming: List<QueueEntry> get() = if (currentIndex >= 0) entries.drop(currentIndex + 1) else entries
    val hasCurrent: Boolean get() = currentEntry != null

    fun entry(uid: String): QueueEntry? = entries.firstOrNull { it.uid == uid }
}

/** Pure queue operations, kept free of Android/Media3 so they are easy to test. */
object QueueLogic {
    fun playContext(
        trackIds: List<String>,
        startTrackId: String,
        contextName: String,
        contextId: String,
        shuffle: Boolean = false,
        repeatMode: Int = RepeatMode.OFF,
        uidFactory: () -> String,
        shuffler: (List<QueueEntry>) -> List<QueueEntry> = { it.shuffled() },
    ): QueueSnapshot {
        if (trackIds.isEmpty()) {
            return QueueSnapshot(contextName = contextName, contextId = contextId, repeatMode = repeatMode, shuffle = shuffle)
        }
        val entries = trackIds.map { QueueEntry(uidFactory(), it, QueueOrigin.CONTEXT) }
        val baseOrder = entries.map { it.uid }
        val start = entries.firstOrNull { it.trackId == startTrackId } ?: entries.first()
        val active = if (shuffle) {
            listOf(start) + shuffler(entries.filter { it.uid != start.uid })
        } else {
            entries
        }
        return QueueSnapshot(
            entries = active,
            baseOrder = baseOrder,
            currentUid = start.uid,
            positionMs = 0L,
            shuffle = shuffle,
            repeatMode = repeatMode,
            contextName = contextName,
            contextId = contextId,
        )
    }

    fun toggleShuffle(
        snapshot: QueueSnapshot,
        shuffler: (List<QueueEntry>) -> List<QueueEntry> = { it.shuffled() },
    ): QueueSnapshot {
        if (snapshot.entries.isEmpty()) return snapshot.copy(shuffle = !snapshot.shuffle)
        val current = snapshot.currentEntry ?: snapshot.entries.first()
        return if (!snapshot.shuffle) {
            val currentIndex = snapshot.entries.indexOf(current)
            val before = snapshot.entries.take(currentIndex)
            val after = snapshot.entries.drop(currentIndex + 1)
            val (manual, context) = after.partition { it.origin != QueueOrigin.CONTEXT }
            snapshot.copy(
                entries = before + current + manual + shuffler(context),
                baseOrder = snapshot.baseOrder.ifEmpty { snapshot.entries.map { it.uid } },
                currentUid = current.uid,
                shuffle = true,
            )
        } else {
            val byUid = snapshot.entries.associateBy { it.uid }
            val rebuilt = ArrayList<QueueEntry>()
            for (uid in snapshot.baseOrder) byUid[uid]?.let { rebuilt += it }
            val rebuiltUids = rebuilt.map { it.uid }.toSet()
            rebuilt += snapshot.entries.filter { it.uid !in rebuiltUids }
            if (rebuilt.none { it.uid == current.uid }) rebuilt.add(0, current)
            snapshot.copy(
                entries = rebuilt,
                baseOrder = rebuilt.map { it.uid },
                currentUid = current.uid,
                shuffle = false,
            )
        }
    }

    fun setShuffle(
        snapshot: QueueSnapshot,
        enabled: Boolean,
        shuffler: (List<QueueEntry>) -> List<QueueEntry> = { it.shuffled() },
    ): QueueSnapshot = if (snapshot.shuffle == enabled) snapshot else toggleShuffle(snapshot, shuffler)

    fun playNext(snapshot: QueueSnapshot, trackId: String, newUid: String): QueueSnapshot {
        val entry = QueueEntry(newUid, trackId, QueueOrigin.PLAY_NEXT)
        if (snapshot.entries.isEmpty()) {
            return snapshot.copy(entries = listOf(entry), baseOrder = listOf(newUid), currentUid = newUid, positionMs = 0L)
        }
        val current = snapshot.currentEntry
        if (current == null) {
            return snapshot.copy(
                entries = snapshot.entries + entry,
                baseOrder = (snapshot.baseOrder + newUid).distinct(),
                currentUid = snapshot.entries.first().uid,
            )
        }
        val index = snapshot.entries.indexOf(current)
        val entries = snapshot.entries.toMutableList().also { it.add(index + 1, entry) }
        val base = snapshot.baseOrder.toMutableList()
        val baseIndex = base.indexOf(current.uid)
        if (baseIndex >= 0) base.add(baseIndex + 1, newUid) else base.add(newUid)
        return snapshot.copy(entries = entries, baseOrder = base)
    }

    /**
     * "Add to queue" joins the bottom of the manual queue, which sits between the current
     * track and the remaining context (matching Spotify's Next in queue / Next from behavior).
     */
    fun addToQueue(snapshot: QueueSnapshot, trackId: String, newUid: String): QueueSnapshot {
        val entry = QueueEntry(newUid, trackId, QueueOrigin.ADD_TO_QUEUE)
        if (snapshot.entries.isEmpty()) {
            return snapshot.copy(entries = listOf(entry), baseOrder = listOf(newUid), currentUid = newUid, positionMs = 0L)
        }
        val current = snapshot.currentEntry ?: return snapshot.copy(
            entries = snapshot.entries + entry,
            baseOrder = (snapshot.baseOrder + newUid).distinct(),
        )
        val currentIndex = snapshot.entries.indexOf(current)
        var insertAt = currentIndex + 1
        while (insertAt < snapshot.entries.size && snapshot.entries[insertAt].origin != QueueOrigin.CONTEXT) {
            insertAt++
        }
        val entries = snapshot.entries.toMutableList().also { it.add(insertAt, entry) }
        val base = snapshot.baseOrder.toMutableList()
        val baseCurrent = base.indexOf(current.uid)
        if (snapshot.shuffle && baseCurrent >= 0) {
            var baseInsert = baseCurrent + 1
            val byUid = snapshot.entries.associateBy { it.uid }
            while (baseInsert < base.size && byUid[base[baseInsert]]?.origin != QueueOrigin.CONTEXT) baseInsert++
            base.add(baseInsert, newUid)
        } else if (snapshot.shuffle) {
            base.add(newUid)
        } else {
            base.clear()
            base.addAll(entries.map { it.uid })
        }
        return snapshot.copy(entries = entries, baseOrder = base)
    }

    fun removeEntry(snapshot: QueueSnapshot, uid: String): QueueSnapshot {
        val index = snapshot.entries.indexOfFirst { it.uid == uid }
        if (index < 0) return snapshot
        val entries = snapshot.entries.toMutableList().also { it.removeAt(index) }
        val baseOrder = snapshot.baseOrder.filterNot { it == uid }
        if (snapshot.currentUid != uid) {
            return snapshot.copy(entries = entries, baseOrder = baseOrder)
        }
        val nextCurrent = entries.getOrNull(index) ?: entries.getOrNull(index - 1)
        return snapshot.copy(
            entries = entries,
            baseOrder = baseOrder,
            currentUid = nextCurrent?.uid,
            positionMs = 0L,
        )
    }

    /** Reorders only upcoming entries, so the currently playing item never jumps. */
    fun moveUpcoming(snapshot: QueueSnapshot, fromIndex: Int, toIndex: Int): QueueSnapshot {
        val currentIndex = snapshot.currentIndex
        if (fromIndex !in snapshot.entries.indices || toIndex !in snapshot.entries.indices) return snapshot
        if (fromIndex == toIndex) return snapshot
        if (fromIndex <= currentIndex || toIndex <= currentIndex) return snapshot
        val entries = snapshot.entries.toMutableList()
        val item = entries.removeAt(fromIndex)
        entries.add(toIndex, item)
        return snapshot.copy(
            entries = entries,
            baseOrder = if (snapshot.shuffle) snapshot.baseOrder else entries.map { it.uid },
        )
    }

    fun clearUpcoming(snapshot: QueueSnapshot): QueueSnapshot {
        val currentIndex = snapshot.currentIndex
        if (currentIndex < 0) return snapshot.copy(entries = emptyList(), baseOrder = emptyList(), currentUid = null, positionMs = 0L)
        val kept = snapshot.entries.take(currentIndex + 1)
        val keptUids = kept.map { it.uid }.toSet()
        return snapshot.copy(
            entries = kept,
            baseOrder = snapshot.baseOrder.filter { it in keptUids },
        )
    }

    /** Removes only manual (Play next / Add to queue) entries, keeping the context remainder. */
    fun clearManualQueue(snapshot: QueueSnapshot): QueueSnapshot {
        val currentIndex = snapshot.currentIndex
        if (currentIndex < 0) return snapshot
        val kept = snapshot.entries.filterIndexed { index, entry ->
            index <= currentIndex || entry.origin == QueueOrigin.CONTEXT
        }
        if (kept.size == snapshot.entries.size) return snapshot
        val keptUids = kept.map { it.uid }.toSet()
        return snapshot.copy(
            entries = kept,
            baseOrder = snapshot.baseOrder.filter { it in keptUids },
        )
    }

    fun cycleRepeat(mode: Int): Int = when (mode) {
        RepeatMode.OFF -> RepeatMode.ALL
        RepeatMode.ALL -> RepeatMode.ONE
        else -> RepeatMode.OFF
    }

    fun restore(
        saved: QueueSnapshot,
        isPlayable: (String) -> Boolean,
    ): QueueSnapshot {
        val entries = saved.entries.filter { isPlayable(it.trackId) }
        if (entries.isEmpty()) return QueueSnapshot()
        val byUid = entries.associateBy { it.uid }
        val base = saved.baseOrder.filter { byUid.containsKey(it) }.toMutableList()
        entries.forEach { if (it.uid !in base) base.add(it.uid) }
        val currentUid = saved.currentUid?.takeIf { byUid.containsKey(it) } ?: entries.first().uid
        return saved.copy(
            entries = entries,
            baseOrder = base,
            currentUid = currentUid,
            positionMs = if (currentUid == saved.currentUid) saved.positionMs.coerceAtLeast(0L) else 0L,
        )
    }
}
