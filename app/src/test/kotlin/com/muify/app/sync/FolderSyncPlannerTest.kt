package com.muify.app.sync

import com.muify.app.model.SyncedFileRecord
import com.muify.app.model.SyncedFolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderSyncPlannerTest {
    private val folder = SyncedFolder(id = "sf-1", uri = "content://tree/music", name = "Music")

    private fun file(name: String, size: Long = 1000, modified: Long = 10) = ScannedAudioFile(
        documentUri = "content://tree/music/doc/$name",
        relativePath = "Artist/$name",
        displayName = name,
        sizeBytes = size,
        lastModified = modified,
    )

    @Test
    fun audioDetectionUsesExtensionOrMimeButSkipsHidden() {
        assertTrue(FolderSyncPlanner.isAudioFile("song.mp3", "audio/mpeg"))
        assertTrue(FolderSyncPlanner.isAudioFile("track.FLAC", null))
        assertTrue(FolderSyncPlanner.isAudioFile("mystery", "audio/ogg"))
        assertFalse(FolderSyncPlanner.isAudioFile("cover.jpg", "image/jpeg"))
        assertFalse(FolderSyncPlanner.isAudioFile("playlist.m3u", "audio/x-mpegurl"))
        assertFalse(FolderSyncPlanner.isAudioFile(".song.mp3", "audio/mpeg"))
        assertFalse(FolderSyncPlanner.isAudioFile("._song.mp3", "audio/mpeg"))
    }

    @Test
    fun trackIdIsDeterministicPerFolderAndRelativePath() {
        val first = FolderSyncPlanner.trackIdFor("sf-1", "Album/01 - Song.mp3")
        val second = FolderSyncPlanner.trackIdFor("sf-1", "Album/01 - Song.mp3")
        val otherFolder = FolderSyncPlanner.trackIdFor("sf-2", "Album/01 - Song.mp3")
        val otherPath = FolderSyncPlanner.trackIdFor("sf-1", "Album/01 - Song.flac")
        assertEquals(first, second)
        assertTrue(first.startsWith("sync-"))
        assertTrue(first != otherFolder)
        assertTrue(first != otherPath)
    }

    @Test
    fun unchangedFileWithLocalAudioIsKept() {
        val scanned = listOf(file("a.mp3"))
        val record = SyncedFileRecord(
            documentUri = scanned[0].documentUri,
            relativePath = scanned[0].relativePath,
            trackId = "sync-a",
            sizeBytes = scanned[0].sizeBytes,
            lastModified = scanned[0].lastModified,
        )
        val plan = FolderSyncPlanner.plan(folder.copy(files = listOf(record)), scanned, setOf("sync-a"))
        assertEquals(listOf(FolderSyncAction.Keep(record)), plan.actions)
        assertTrue(plan.removals.isEmpty())
    }

    @Test
    fun modifiedOrMissingLocalAudioReimportsWithSameTrackId() {
        val scanned = listOf(file("a.mp3", size = 2000, modified = 20))
        val old = SyncedFileRecord(
            documentUri = scanned[0].documentUri,
            relativePath = scanned[0].relativePath,
            trackId = "sync-stable",
            sizeBytes = 1000,
            lastModified = 10,
        )
        val modified = FolderSyncPlanner.plan(folder.copy(files = listOf(old)), scanned, setOf("sync-stable"))
        val importModified = modified.actions.single() as FolderSyncAction.Import
        assertEquals("sync-stable", importModified.trackId)
        assertEquals(old, importModified.previous)

        val sameMetadata = file("a.mp3", size = old.sizeBytes, modified = old.lastModified)
        val missingLocal = FolderSyncPlanner.plan(folder.copy(files = listOf(old)), listOf(sameMetadata), emptySet())
        val importMissing = missingLocal.actions.single() as FolderSyncAction.Import
        assertEquals("sync-stable", importMissing.trackId)
    }

    @Test
    fun newFilesGetIdsAndVanishedFilesAreRemoved() {
        val keep = file("keep.mp3")
        val added = file("new.flac")
        val removedRecord = SyncedFileRecord(
            documentUri = "content://tree/music/doc/gone.mp3",
            relativePath = "Artist/gone.mp3",
            trackId = "sync-gone",
            sizeBytes = 500,
            lastModified = 5,
        )
        val keepRecord = SyncedFileRecord(
            documentUri = keep.documentUri,
            relativePath = keep.relativePath,
            trackId = "sync-keep",
            sizeBytes = keep.sizeBytes,
            lastModified = keep.lastModified,
        )
        val plan = FolderSyncPlanner.plan(folder.copy(files = listOf(keepRecord, removedRecord)), listOf(keep, added), setOf("sync-keep", "sync-gone"))
        val imports = plan.actions.filterIsInstance<FolderSyncAction.Import>()
        assertEquals(1, imports.size)
        assertEquals(FolderSyncPlanner.trackIdFor(folder.id, added.relativePath), imports[0].trackId)
        assertEquals(listOf(removedRecord), plan.removals)
        assertTrue(plan.actions.contains(FolderSyncAction.Keep(keepRecord)))
    }

    @Test
    fun scanFingerprintIsOrderIndependentAndStableForEmptyManifest() {
        val a = file("a.mp3")
        val b = file("b.flac", size = 2048, modified = 20)
        assertEquals(
            FolderSyncPlanner.scanFingerprint(listOf(a, b)),
            FolderSyncPlanner.scanFingerprint(listOf(b, a)),
        )
        val empty = FolderSyncPlanner.scanFingerprint(emptyList())
        assertTrue(empty.isNotBlank())
        assertEquals(64, empty.length)
        assertEquals(empty, FolderSyncPlanner.scanFingerprint(emptyList()))
        assertEquals(64, FolderSyncPlanner.scanFingerprint(listOf(a)).length)
    }

    @Test
    fun scanFingerprintChangesForAddRemoveRenameResizeOrModifiedTime() {
        val base = file("a.mp3")
        val baseFingerprint = FolderSyncPlanner.scanFingerprint(listOf(base))
        val added = file("b.mp3")

        assertTrue(FolderSyncPlanner.scanFingerprint(listOf(base, added)) != baseFingerprint)
        assertTrue(FolderSyncPlanner.scanFingerprint(listOf(added)) != baseFingerprint)
        assertTrue(FolderSyncPlanner.scanFingerprint(listOf(base.copy(displayName = "renamed.mp3"))) != baseFingerprint)
        assertTrue(FolderSyncPlanner.scanFingerprint(listOf(base.copy(relativePath = "Other/a.mp3"))) != baseFingerprint)
        assertTrue(FolderSyncPlanner.scanFingerprint(listOf(base.copy(sizeBytes = base.sizeBytes + 1))) != baseFingerprint)
        assertTrue(FolderSyncPlanner.scanFingerprint(listOf(base.copy(lastModified = base.lastModified + 1))) != baseFingerprint)
        assertTrue(
            FolderSyncPlanner.scanFingerprint(listOf(base.copy(documentUri = "content://tree/music/doc/other"))) != baseFingerprint,
        )
        assertEquals(baseFingerprint, FolderSyncPlanner.scanFingerprint(listOf(base.copy())))
    }

    private fun recordFor(
        scanned: ScannedAudioFile,
        contentHash: String? = null,
        trackId: String = "sync-a",
    ) = SyncedFileRecord(
        documentUri = scanned.documentUri,
        relativePath = scanned.relativePath,
        trackId = trackId,
        sizeBytes = scanned.sizeBytes,
        lastModified = scanned.lastModified,
        contentHash = contentHash,
    )

    @Test
    fun matchingContentHashKeepsRecord() {
        val scanned = file("a.mp3")
        val record = recordFor(scanned, contentHash = "a".repeat(64))
        val plan = FolderSyncPlanner.plan(
            folder.copy(files = listOf(record)),
            listOf(scanned),
            setOf("sync-a"),
            contentHashes = mapOf(scanned.documentUri to "A".repeat(64)),
        )
        assertEquals(listOf(FolderSyncAction.Keep(record)), plan.actions)
    }

    @Test
    fun differingContentHashForcesReimportWithSameTrackId() {
        val scanned = file("a.mp3")
        val record = recordFor(scanned, contentHash = "old")
        val plan = FolderSyncPlanner.plan(
            folder.copy(files = listOf(record)),
            listOf(scanned),
            setOf("sync-a"),
            contentHashes = mapOf(scanned.documentUri to "new"),
        )
        val importAction = plan.actions.single() as FolderSyncAction.Import
        assertEquals("sync-a", importAction.trackId)
        assertEquals(record, importAction.previous)
        assertEquals(scanned, importAction.file)
    }

    @Test
    fun missingStoredContentHashIsFilledInOnKeep() {
        val scanned = file("a.mp3")
        val record = recordFor(scanned, contentHash = null)
        val computed = "b".repeat(64)
        val plan = FolderSyncPlanner.plan(
            folder.copy(files = listOf(record)),
            listOf(scanned),
            setOf("sync-a"),
            contentHashes = mapOf(scanned.documentUri to computed),
        )
        assertEquals(listOf(FolderSyncAction.Keep(record.copy(contentHash = computed))), plan.actions)
    }

    @Test
    fun missingComputedHashOrNullMapFallsBackToMetadataEquality() {
        val scanned = file("a.mp3")
        val record = recordFor(scanned, contentHash = "stale")
        val withoutHash = FolderSyncPlanner.plan(
            folder.copy(files = listOf(record)),
            listOf(scanned),
            setOf("sync-a"),
            contentHashes = emptyMap(),
        )
        assertEquals(listOf(FolderSyncAction.Keep(record)), withoutHash.actions)
        val withoutMap = FolderSyncPlanner.plan(
            folder.copy(files = listOf(record)),
            listOf(scanned),
            setOf("sync-a"),
        )
        assertEquals(listOf(FolderSyncAction.Keep(record)), withoutMap.actions)
    }

    @Test
    fun metadataChangeStillReimportsEvenWhenContentHashMatches() {
        val scanned = file("a.mp3", size = 2000, modified = 20)
        val record = recordFor(scanned, contentHash = "same").copy(sizeBytes = 1000, lastModified = 10)
        val plan = FolderSyncPlanner.plan(
            folder.copy(files = listOf(record)),
            listOf(scanned),
            setOf("sync-a"),
            contentHashes = mapOf(scanned.documentUri to "same"),
        )
        assertTrue(plan.actions.single() is FolderSyncAction.Import)
    }
}
