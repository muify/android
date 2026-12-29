package com.muify.app.ui

import com.muify.app.cloud.CloudOfflineDownloadState
import com.muify.app.cloud.CloudOfflinePhase
import com.muify.app.model.ArtistRef
import com.muify.app.model.CloudArchiveState
import com.muify.app.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackCloudUiStateTest {
    private fun track(
        id: String = "loc-1",
        cloudTrackId: String? = "tr-1",
        cloudAudioAvailable: Boolean = false,
        cloudAudioStatus: String = "",
        albumId: String? = "al-1",
        albumTitle: String = "Alternative 4",
        artistName: String = "Anathema",
    ) = Track(
        id = id,
        title = "Track $id",
        artists = listOf(ArtistRef("ar-1", artistName)),
        albumId = albumId,
        albumTitle = albumTitle,
        cloudTrackId = cloudTrackId,
        cloudAudioAvailable = cloudAudioAvailable,
        cloudAudioStatus = cloudAudioStatus,
    )

    private fun offline(phase: CloudOfflinePhase, progress: Float? = null) =
        CloudOfflineDownloadState(trackId = "loc-1", phase = phase, progress = progress)

    // ---------------------------------------------------------------------------------------------
    // resolveTrackCloudUiState: every state and precedence
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `local file wins over every other state`() {
        val cloudReady = track(cloudAudioAvailable = true, cloudAudioStatus = "available")
        assertEquals(
            TrackCloudUiState.LOCAL_DOWNLOADED,
            resolveTrackCloudUiState(
                hasLocalFile = true,
                cloudEnabled = true,
                track = cloudReady,
                offline = offline(CloudOfflinePhase.DOWNLOADING, 0.5f),
            ),
        )
        assertEquals(
            TrackCloudUiState.LOCAL_DOWNLOADED,
            resolveTrackCloudUiState(
                hasLocalFile = true,
                cloudEnabled = false,
                track = track(cloudTrackId = null),
                offline = null,
            ),
        )
    }

    @Test
    fun `offline downloading and queued take precedence over cloud states`() {
        val cloudReady = track(cloudAudioAvailable = true, cloudAudioStatus = "available")
        assertEquals(
            TrackCloudUiState.OFFLINE_DOWNLOADING,
            resolveTrackCloudUiState(false, true, cloudReady, offline(CloudOfflinePhase.DOWNLOADING, 0.25f)),
        )
        assertEquals(
            TrackCloudUiState.OFFLINE_QUEUED,
            resolveTrackCloudUiState(false, true, cloudReady, offline(CloudOfflinePhase.QUEUED)),
        )
        assertEquals(
            TrackCloudUiState.OFFLINE_QUEUED,
            resolveTrackCloudUiState(
                false,
                true,
                track(cloudAudioStatus = "downloading"),
                offline(CloudOfflinePhase.QUEUED),
            ),
        )
        assertEquals(
            TrackCloudUiState.OFFLINE_DOWNLOADING,
            resolveTrackCloudUiState(
                false,
                false,
                track(),
                offline(CloudOfflinePhase.DOWNLOADING),
            ),
        )
    }

    @Test
    fun `offline failed falls through to the cloud state`() {
        val failed = offline(CloudOfflinePhase.FAILED)
        assertEquals(
            TrackCloudUiState.CLOUD_FAILED,
            resolveTrackCloudUiState(false, true, track(cloudAudioStatus = "needs_source"), failed),
        )
        assertEquals(
            TrackCloudUiState.CLOUD_READY,
            resolveTrackCloudUiState(false, true, track(cloudAudioAvailable = true), failed),
        )
        assertEquals(
            TrackCloudUiState.UNAVAILABLE,
            resolveTrackCloudUiState(false, true, track(cloudAudioStatus = "none"), failed),
        )
    }

    @Test
    fun `cloud ready requires a linked track and an enabled cloud`() {
        val ready = track(cloudAudioAvailable = true, cloudAudioStatus = "available")
        assertEquals(
            TrackCloudUiState.CLOUD_READY,
            resolveTrackCloudUiState(false, true, ready, null),
        )
        assertEquals(
            TrackCloudUiState.UNAVAILABLE,
            resolveTrackCloudUiState(false, false, ready, null),
        )
        assertEquals(
            TrackCloudUiState.UNAVAILABLE,
            resolveTrackCloudUiState(false, true, ready.copy(cloudTrackId = "  "), null),
        )
    }

    @Test
    fun `cloud acquiring and queued map from audio status`() {
        assertEquals(
            TrackCloudUiState.CLOUD_ACQUIRING,
            resolveTrackCloudUiState(false, true, track(cloudAudioStatus = "downloading"), null),
        )
        assertEquals(
            TrackCloudUiState.CLOUD_ACQUIRING,
            resolveTrackCloudUiState(false, true, track(cloudAudioStatus = " DOWNLOADING "), null),
        )
        assertEquals(
            TrackCloudUiState.CLOUD_QUEUED,
            resolveTrackCloudUiState(false, true, track(cloudAudioStatus = "queued"), null),
        )
        assertEquals(
            TrackCloudUiState.UNAVAILABLE,
            resolveTrackCloudUiState(false, true, track(cloudAudioStatus = "none"), null),
        )
        assertEquals(
            TrackCloudUiState.UNAVAILABLE,
            resolveTrackCloudUiState(false, true, track(cloudAudioStatus = ""), null),
        )
    }

    @Test
    fun `terminal cloud failures map to cloud failed`() {
        assertEquals(
            TrackCloudUiState.CLOUD_FAILED,
            resolveTrackCloudUiState(false, true, track(cloudAudioStatus = "failed"), null),
        )
        assertEquals(
            TrackCloudUiState.CLOUD_FAILED,
            resolveTrackCloudUiState(false, true, track(cloudAudioStatus = "needs_source"), null),
        )
    }

    @Test
    fun `non-cloud tracks are unavailable when not local`() {
        assertEquals(
            TrackCloudUiState.UNAVAILABLE,
            resolveTrackCloudUiState(false, true, track(cloudTrackId = null), null),
        )
        assertEquals(
            TrackCloudUiState.UNAVAILABLE,
            resolveTrackCloudUiState(false, true, track(cloudTrackId = null, cloudAudioStatus = "queued"), null),
        )
    }

    // ---------------------------------------------------------------------------------------------
    // Cloud Request indicator helpers (empty cloud beside download buttons)
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `track has cloud audio only when linked and available`() {
        assertTrue(trackHasCloudAudio(track(cloudAudioAvailable = true, cloudAudioStatus = "available")))
        assertTrue(trackHasCloudAudio(track(cloudAudioAvailable = false, cloudAudioStatus = " AVAILABLE ")))
        assertEquals(false, trackHasCloudAudio(track(cloudTrackId = null, cloudAudioAvailable = true)))
        assertEquals(false, trackHasCloudAudio(track(cloudAudioStatus = "queued")))
        assertEquals(false, trackHasCloudAudio(track(cloudAudioStatus = "none")))
    }

    @Test
    fun `song needs Cloud Request only when cloud is connected and lacks audio`() {
        assertTrue(trackNeedsCloudRequest(track(), cloudEnabled = true))
        assertTrue(trackNeedsCloudRequest(track(cloudAudioStatus = "queued"), cloudEnabled = true))
        assertEquals(false, trackNeedsCloudRequest(track(cloudAudioAvailable = true), cloudEnabled = true))
        assertEquals(false, trackNeedsCloudRequest(track(), cloudEnabled = false))
    }

    @Test
    fun `album needs Cloud Request until every track is in the cloud`() {
        val ready = track(id = "a", cloudAudioAvailable = true, cloudAudioStatus = "available")
        val missing = track(id = "b")
        assertEquals(false, albumNeedsCloudRequest(listOf(ready, ready.copy(id = "c")), cloudEnabled = true))
        assertTrue(albumNeedsCloudRequest(listOf(ready, missing), cloudEnabled = true))
        assertEquals(false, albumNeedsCloudRequest(listOf(missing), cloudEnabled = false))
        assertEquals(false, albumNeedsCloudRequest(emptyList(), cloudEnabled = true))
    }

    // ---------------------------------------------------------------------------------------------
    // resolveTrackActivation: tap rules (play, queue in cloud, nothing)
    // ---------------------------------------------------------------------------------------------

    private val cloud = CloudArchiveState(
        baseUrl = "https://cloud.example",
        token = "secret-token",
        enabled = true,
    )

    @Test
    fun `activation plays local files and cloud-ready tracks`() {
        assertEquals(
            TrackActivationAction.PLAY,
            resolveTrackActivation(hasLocalFile = true, track = track(cloudTrackId = null), cloud = cloud),
        )
        assertEquals(
            TrackActivationAction.PLAY,
            resolveTrackActivation(
                hasLocalFile = false,
                track = track(cloudAudioAvailable = true),
                cloud = cloud,
            ),
        )
    }

    @Test
    fun `activation queues missing tracks while cloud is configured`() {
        assertEquals(
            TrackActivationAction.QUEUE_CLOUD,
            resolveTrackActivation(hasLocalFile = false, track = track(), cloud = cloud),
        )
        assertEquals(
            TrackActivationAction.QUEUE_CLOUD,
            resolveTrackActivation(
                hasLocalFile = false,
                track = track(cloudAudioStatus = "failed"),
                cloud = cloud,
            ),
        )
        assertEquals(
            TrackActivationAction.QUEUE_CLOUD,
            resolveTrackActivation(
                hasLocalFile = false,
                track = track(cloudTrackId = null),
                cloud = cloud,
            ),
        )
    }

    @Test
    fun `activation never queues when cloud is disabled or token missing and does not download`() {
        val noToken = cloud.copy(token = "")
        val disabled = cloud.copy(enabled = false)
        assertEquals(
            TrackActivationAction.QUEUE_CLOUD,
            resolveTrackActivation(false, track(), cloud),
        )
        assertEquals(
            TrackActivationAction.NONE,
            resolveTrackActivation(false, track(), noToken),
        )
        assertEquals(
            TrackActivationAction.NONE,
            resolveTrackActivation(false, track(), disabled),
        )
        assertEquals(
            TrackActivationAction.NONE,
            resolveTrackActivation(false, track(cloudTrackId = null), noToken),
        )
        assertEquals(
            TrackActivationAction.NONE,
            resolveTrackActivation(false, track(cloudTrackId = null), disabled),
        )
    }

    // ---------------------------------------------------------------------------------------------
    // planCloudOfflineDownloads: grouping of explicit downloads
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `download plan ignores empty input and requests unlinked tracks individually`() {
        assertTrue(planCloudOfflineDownloads(emptyList()).isEmpty())
        val unlinked = track(id = "a", cloudTrackId = null)
        val plan = planCloudOfflineDownloads(listOf(unlinked))
        assertEquals(1, plan.size)
        assertEquals("track", plan.single().kind)
        assertEquals(listOf(unlinked), plan.single().tracks)
    }

    @Test
    fun `single cloud track requests kind track`() {
        val only = track(id = "a")
        val plan = planCloudOfflineDownloads(listOf(only))
        assertEquals(1, plan.size)
        assertEquals("track", plan.single().kind)
        assertEquals(listOf(only), plan.single().tracks)
    }

    @Test
    fun `tracks on the same album are grouped as an album request`() {
        val a = track(id = "a", albumId = "al-1")
        val b = track(id = "b", albumId = "al-1")
        val plan = planCloudOfflineDownloads(listOf(a, b))
        assertEquals(1, plan.size)
        val group = plan.single()
        assertEquals("album", group.kind)
        assertEquals(listOf(a, b), group.tracks)
        assertEquals("Anathema", group.artistName)
        assertEquals("Alternative 4", group.albumTitle)
    }

    @Test
    fun `tracks by the same artist on different albums are grouped as an artist request`() {
        val a = track(id = "a", albumId = "al-1", albumTitle = "Alternative 4")
        val b = track(id = "b", albumId = "al-2", albumTitle = "Judgement")
        val plan = planCloudOfflineDownloads(listOf(a, b))
        assertEquals(1, plan.size)
        val group = plan.single()
        assertEquals("artist", group.kind)
        assertEquals(listOf(a, b), group.tracks)
        assertEquals("Anathema", group.artistName)
    }

    @Test
    fun `mixed artists fall back to per-track requests in one track group`() {
        val a = track(id = "a", albumId = "al-1", artistName = "Anathema")
        val b = track(id = "b", albumId = "al-2", artistName = "Katatonia")
        val plan = planCloudOfflineDownloads(listOf(a, b))
        assertEquals(1, plan.size)
        assertEquals("track", plan.single().kind)
        assertEquals(listOf(a, b), plan.single().tracks)
    }

    @Test
    fun `tracks without album ids still group by a single artist`() {
        val a = track(id = "a", albumId = null)
        val b = track(id = "b", albumId = null)
        val plan = planCloudOfflineDownloads(listOf(a, b))
        assertEquals("artist", plan.single().kind)
        assertEquals(listOf(a, b), plan.single().tracks)
    }

    // ---------------------------------------------------------------------------------------------
    // planExplicitOfflineDownloads: routing between cloud archive and smart downloader
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `explicit download plan routes all missing tracks to the cloud when configured`() {
        val a = track(id = "a", albumId = "al-1")
        val b = track(id = "b", albumId = "al-1")
        val unlinked = track(id = "c", albumId = "al-1", cloudTrackId = null)
        val plan = planExplicitOfflineDownloads(listOf(a, b, unlinked), cloud)
        assertEquals(2, plan.cloudGroups.size)
        val albumGroup = plan.cloudGroups[0]
        assertEquals("album", albumGroup.kind)
        assertEquals(listOf(a, b), albumGroup.tracks)
        val trackGroup = plan.cloudGroups[1]
        assertEquals("track", trackGroup.kind)
        assertEquals(listOf(unlinked), trackGroup.tracks)
        assertTrue(plan.smartTrackIds.isEmpty())
    }

    @Test
    fun `cloud download plan splits unlinked tracks from linked album grouping`() {
        val a = track(id = "a", albumId = "al-1")
        val b = track(id = "b", albumId = "al-1")
        val unlinked = track(id = "c", albumId = "al-1", cloudTrackId = null)
        val plan = planCloudOfflineDownloads(listOf(a, b, unlinked))
        assertEquals(2, plan.size)
        assertEquals("album", plan[0].kind)
        assertEquals(listOf(a, b), plan[0].tracks)
        assertEquals("track", plan[1].kind)
        assertEquals(listOf(unlinked), plan[1].tracks)
    }

    @Test
    fun `explicit download plan falls back to smart downloads when cloud is unavailable`() {
        val a = track(id = "a", albumId = "al-1")
        val b = track(id = "b", albumId = "al-1")
        val unlinked = track(id = "c", cloudTrackId = null)
        for (unavailable in listOf(
            cloud.copy(enabled = false),
            cloud.copy(token = ""),
            cloud.copy(token = "   "),
            cloud.copy(baseUrl = ""),
            cloud.copy(baseUrl = "not a url"),
        )) {
            val plan = planExplicitOfflineDownloads(listOf(a, b, unlinked), unavailable)
            assertTrue(plan.cloudGroups.isEmpty())
            assertEquals(listOf("a", "b", "c"), plan.smartTrackIds)
        }
    }

    @Test
    fun `explicit download plan ignores duplicate ids and empty input`() {
        val a = track(id = "a", albumId = "al-1")
        val duplicate = a.copy(title = "Same id duplicate")
        val empty = planExplicitOfflineDownloads(emptyList(), cloud)
        assertTrue(empty.cloudGroups.isEmpty())
        assertTrue(empty.smartTrackIds.isEmpty())

        val plan = planExplicitOfflineDownloads(listOf(a, duplicate), cloud)
        assertEquals(1, plan.cloudGroups.size)
        assertEquals(listOf(a), plan.cloudGroups.single().tracks)
        assertTrue(plan.smartTrackIds.isEmpty())
    }
}
