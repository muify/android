package com.muify.app.cloud

import com.muify.app.model.AppData
import com.muify.app.model.ArtistRef
import com.muify.app.model.CloudArchiveState
import com.muify.app.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudStatusApplyTest {
    private class CountingList<T>(private val items: List<T>) : AbstractList<T>() {
        var iteratorCalls = 0
        var getCalls = 0
        override val size: Int get() = items.size
        override fun get(index: Int): T {
            getCalls++
            return items[index]
        }
        override fun iterator(): Iterator<T> {
            iteratorCalls++
            return items.iterator()
        }
    }

    private fun track(
        id: String,
        cloudTrackId: String? = null,
        cloudAudioStatus: String = "",
        cloudAudioAvailable: Boolean = false,
        cloudUpdatedAt: Long = 0L,
    ) = Track(
        id = id,
        title = "Track $id",
        artists = listOf(ArtistRef("ar-$id", "Artist")),
        cloudTrackId = cloudTrackId,
        cloudAudioStatus = cloudAudioStatus,
        cloudAudioAvailable = cloudAudioAvailable,
        cloudUpdatedAt = cloudUpdatedAt,
        audioPath = null,
    )

    private fun cloudData(
        tracks: List<Track>,
        token: String = "secret-token",
        enabled: Boolean = true,
    ) = AppData(tracks = tracks, cloud = CloudArchiveState(token = token, enabled = enabled))

    private fun status(
        id: String,
        audioStatus: String = "available",
        audioAvailable: Boolean = audioStatus == "available",
        found: Boolean = true,
        updatedAt: Long = 500L,
    ) = CloudTrackStatusDto(
        id = id,
        found = found,
        audioStatus = audioStatus,
        audioAvailable = audioAvailable,
        audioSha256 = if (audioStatus == "available") "sha-$id" else null,
        audioSizeBytes = if (audioStatus == "available") 100L else 0L,
        audioContentType = if (audioStatus == "available") "audio/flac" else null,
        audioDownloadedAt = if (audioStatus == "available") 123L else null,
        updatedAt = updatedAt,
    )

    @Test
    fun `applyCloudStatuses updates linked tracks and classifies available and terminal cloud ids`() {
        val data = cloudData(
            listOf(
                track("loc-avail", cloudTrackId = "tr-a", cloudAudioStatus = "queued"),
                track("loc-failed", cloudTrackId = "tr-f", cloudAudioStatus = "queued"),
                track("loc-needs", cloudTrackId = "tr-n", cloudAudioStatus = "downloading"),
                track("loc-queued", cloudTrackId = "tr-q", cloudAudioStatus = "none"),
                track("loc-unlinked"),
            ),
        )
        val statuses = listOf(
            status("tr-a", "available"),
            status("tr-f", "failed"),
            status("tr-n", "needs_source"),
            status("tr-q", "queued"),
            status("tr-unknown", "available"),
            status("tr-gone", found = false, audioStatus = "none", audioAvailable = false),
        )
        val outcome = CloudMerge.applyCloudStatuses(data, statuses, cloudEnabled = true)
        val tracks = outcome.data.tracks.associateBy { it.id }

        val avail = tracks.getValue("loc-avail")
        assertTrue(avail.cloudAudioAvailable)
        assertEquals("available", avail.cloudAudioStatus)
        assertEquals("sha-tr-a", avail.cloudSha256)
        assertEquals(100L, avail.cloudSizeBytes)
        assertEquals("audio/flac", avail.cloudContentType)
        assertEquals(123L, avail.cloudDownloadedAt)
        assertEquals(500L, avail.cloudUpdatedAt)

        val failed = tracks.getValue("loc-failed")
        assertFalse(failed.cloudAudioAvailable)
        assertEquals("failed", failed.cloudAudioStatus)
        val needs = tracks.getValue("loc-needs")
        assertFalse(needs.cloudAudioAvailable)
        assertEquals("needs_source", needs.cloudAudioStatus)
        val queued = tracks.getValue("loc-queued")
        assertFalse(queued.cloudAudioAvailable)
        assertEquals("queued", queued.cloudAudioStatus)

        val unlinked = tracks.getValue("loc-unlinked")
        assertNull(unlinked.cloudTrackId)
        assertEquals("", unlinked.cloudAudioStatus)
        assertFalse(unlinked.cloudAudioAvailable)
        assertEquals(0L, unlinked.cloudUpdatedAt)

        assertEquals(
            listOf("loc-avail", "loc-failed", "loc-needs", "loc-queued"),
            outcome.result.updatedLocalTrackIds,
        )
        // found=false is a terminal outcome (stale cloud id / unknown track) rather than ignored.
        assertEquals(listOf("tr-a", "tr-unknown"), outcome.result.availableCloudIds)
        assertEquals(listOf("tr-f", "tr-n", "tr-gone"), outcome.result.terminalCloudIds)
    }

    @Test
    fun `applyCloudStatuses treats found false and none as terminal failures for linked tracks`() {
        val data = cloudData(
            listOf(
                track(
                    "loc-gone",
                    cloudTrackId = "tr-gone",
                    cloudAudioStatus = "queued",
                    cloudAudioAvailable = false,
                ).copy(
                    cloudSha256 = "oldsha",
                    cloudSizeBytes = 99L,
                    cloudContentType = "audio/flac",
                    cloudDownloadedAt = 42L,
                ),
                track(
                    "loc-none",
                    cloudTrackId = "tr-none",
                    cloudAudioStatus = "queued",
                    cloudAudioAvailable = false,
                ),
            ),
        )
        val statuses = listOf(
            status("tr-gone", audioStatus = "none", audioAvailable = false, found = false),
            status("tr-none", audioStatus = "none", audioAvailable = false, found = true),
        )
        val outcome = CloudMerge.applyCloudStatuses(data, statuses, cloudEnabled = true)
        val tracks = outcome.data.tracks.associateBy { it.id }

        assertEquals(emptyList<String>(), outcome.result.availableCloudIds)
        assertEquals(listOf("tr-gone", "tr-none"), outcome.result.terminalCloudIds)
        assertEquals(listOf("loc-gone", "loc-none"), outcome.result.updatedLocalTrackIds)

        val gone = tracks.getValue("loc-gone")
        assertFalse(gone.cloudAudioAvailable)
        assertEquals("failed", gone.cloudAudioStatus)
        assertNull(gone.cloudSha256)
        assertEquals(0L, gone.cloudSizeBytes)
        assertEquals(0L, gone.cloudDownloadedAt)
        assertNull(gone.cloudContentType)

        val none = tracks.getValue("loc-none")
        assertFalse(none.cloudAudioAvailable)
        assertEquals("failed", none.cloudAudioStatus)
    }

    @Test
    fun `applyCloudStatuses ignores statuses when cloud token is missing or disabled`() {
        val tracks = listOf(track("loc-1", cloudTrackId = "tr-1", cloudAudioStatus = "queued"))
        val statuses = listOf(status("tr-1", "available"))
        val empty = CloudStatusApplyResult(emptyList(), emptyList(), emptyList())

        val noToken = cloudData(tracks, token = "")
        val noTokenOutcome = CloudMerge.applyCloudStatuses(noToken, statuses, cloudEnabled = true)
        assertSame(noToken, noTokenOutcome.data)
        assertEquals(empty, noTokenOutcome.result)

        val disabled = cloudData(tracks, enabled = false)
        val disabledOutcome = CloudMerge.applyCloudStatuses(disabled, statuses, cloudEnabled = false)
        assertSame(disabled, disabledOutcome.data)
        assertEquals(empty, disabledOutcome.result)
    }

    @Test
    fun `applyCloudStatuses does not copy the track list when no track changes`() {
        val tracks = CountingList(
            listOf(
                track(
                    "loc-1",
                    cloudTrackId = "tr-1",
                    cloudAudioStatus = "queued",
                    cloudAudioAvailable = false,
                ),
            ),
        )
        val data = cloudData(tracks)
        val outcome = CloudMerge.applyCloudStatuses(
            data,
            listOf(status("tr-1", "queued", updatedAt = 0L)),
            cloudEnabled = true,
        )
        assertSame(data, outcome.data)
        assertEquals("unchanged statuses must not copy the track list", 0, tracks.iteratorCalls)
        assertTrue(outcome.result.updatedLocalTrackIds.isEmpty())
        assertTrue(outcome.result.availableCloudIds.isEmpty())
        assertTrue(outcome.result.terminalCloudIds.isEmpty())
    }

    @Test
    fun `applyCloudStatuses is a no-op when nothing changed or statuses are empty`() {
        val data = cloudData(
            listOf(
                track(
                    "loc-1",
                    cloudTrackId = "tr-1",
                    cloudAudioStatus = "available",
                    cloudAudioAvailable = true,
                    cloudUpdatedAt = 900L,
                ),
            ),
        )
        val sameStatus = CloudTrackStatusDto(
            id = "tr-1",
            found = true,
            audioStatus = "available",
            audioAvailable = true,
            audioSha256 = null,
            audioSizeBytes = 0L,
            audioContentType = null,
            audioDownloadedAt = null,
            updatedAt = 400L,
        )
        val first = CloudMerge.applyCloudStatuses(data, listOf(sameStatus), cloudEnabled = true)
        assertSame(data, first.data)
        assertEquals(
            CloudStatusApplyResult(
                updatedLocalTrackIds = emptyList(),
                availableCloudIds = listOf("tr-1"),
                terminalCloudIds = emptyList(),
            ),
            first.result,
        )

        val empty = CloudMerge.applyCloudStatuses(data, emptyList(), cloudEnabled = true)
        assertSame(data, empty.data)
        assertEquals(CloudStatusApplyResult(emptyList(), emptyList(), emptyList()), empty.result)
    }
}
