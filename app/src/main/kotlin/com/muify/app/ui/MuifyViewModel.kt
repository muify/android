package com.muify.app.ui

import android.content.Intent
import android.net.Uri
import android.util.Log
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.documentfile.provider.DocumentFile
import com.muify.app.data.ImportException
import com.muify.app.data.ImportSummary
import com.muify.app.cloud.AccountCaptchaDto
import com.muify.app.cloud.AccountConfigDto
import com.muify.app.cloud.AccountState
import com.muify.app.cloud.CloudArchiveProgress
import com.muify.app.cloud.CloudOfflineDownloadState
import com.muify.app.cloud.CloudPlayback
import com.muify.app.cloud.DeviceLinkState
import com.muify.app.di.AppContainer
import com.muify.app.download.LegalSourceMatch
import com.muify.app.download.SmartDownloadPhase
import com.muify.app.download.SmartDownloadState
import com.muify.app.download.SourceSearchState
import com.muify.app.enrich.EnrichmentProgress
import com.muify.app.i18n.AppLanguage
import com.muify.app.i18n.AppStrings
import com.muify.app.i18n.stringsFor
import com.muify.app.model.AppData
import com.muify.app.model.ArtistRef
import com.muify.app.model.DiscographyRelease
import com.muify.app.model.DownloadStatus
import com.muify.app.model.DownloadTask
import com.muify.app.model.MuifyIds
import com.muify.app.model.Playlist
import com.muify.app.model.SourceKind
import com.muify.app.model.Track
import com.muify.app.model.UNKNOWN_ARTIST
import com.muify.app.model.stableId
import com.muify.app.playback.CloudStreamCache
import com.muify.app.playback.PlaybackPosition
import com.muify.app.playback.PlayerState
import com.muify.app.provider.CatalogAlbum
import com.muify.app.provider.CatalogArtist
import com.muify.app.provider.CatalogSearchResult
import com.muify.app.provider.CatalogTrackHit
import com.muify.app.provider.ProviderDescriptor
import com.muify.app.source.ArchiveException
import com.muify.app.source.ArchiveItem
import com.muify.app.source.ArchiveSearchItem
import com.muify.app.search.TrackMatchResult
import com.muify.app.sync.FolderSyncProgress
import com.muify.app.telegram.TelegramSyncProgress
import com.muify.app.torrent.TorrentPreview
import com.muify.app.torrent.TorrentSearchHit
import com.muify.app.torrent.TorrentSearchState
import com.muify.app.torrent.TorrentSourceKind
import com.muify.app.torrent.TorrentTask
import com.muify.app.torrent.TorrentTaskStatus
import com.muify.app.torrent.TorrentUtils
import com.muify.app.torrent.localizedLabel
import com.muify.app.update.UpdateState
import com.muify.app.ui.screens.detail.PLAYLIST_PAGE_SIZE
import com.muify.app.ui.screens.detail.PlaylistPage
import com.muify.app.ui.screens.detail.playlistPageSlice
import com.muify.app.ui.util.playlistDisplayName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt

sealed interface UiEvent {
    data class Snackbar(
        val message: String,
        val actionLabel: String? = null,
        val action: (() -> Unit)? = null,
    ) : UiEvent
}

data class StorageSummary(
    val audioBytes: Long = 0L,
    val coverBytes: Long = 0L,
    val downloadedTracks: Int = 0,
    val totalTracks: Int = 0,
) {
    val totalBytes: Long get() = audioBytes + coverBytes
}

data class TorrentPreviewState(
    val loading: Boolean = false,
    val preview: TorrentPreview? = null,
    val fileName: String? = null,
    val error: String? = null,
)

class MuifyViewModel(private val container: AppContainer) : ViewModel() {
    private val strings: AppStrings
        get() = stringsFor(container.repository.data.value.settings.language)

    val library: StateFlow<AppData> = container.repository.data
    val ready: StateFlow<Boolean> = container.repository.ready
    val player: StateFlow<PlayerState> = container.playback.state

    /**
     * Narrow projections for the root app shell. Collecting the whole [library] at the root made
     * every library write (recording a play, cloud polls, enrichment) recompose the entire shell.
     */
    val language: StateFlow<String> = container.repository.data
        .map { AppLanguage.normalize(it.settings.language) }
        .distinctUntilChanged()
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            AppLanguage.normalize(container.repository.data.value.settings.language),
        )
    val torrentsEnabled: StateFlow<Boolean> = container.repository.data
        .map { it.settings.torrentsEnabled }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, container.repository.data.value.settings.torrentsEnabled)
    val currentTrack: StateFlow<Track?> = combine(
        container.repository.data,
        container.playback.state.map { it.currentTrackId }.distinctUntilChanged(),
    ) { data, trackId -> trackId?.let { data.track(it) } }
        .distinctUntilChanged()
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            container.playback.state.value.currentTrackId?.let { container.repository.data.value.track(it) },
        )
    val playbackPosition: StateFlow<PlaybackPosition> = container.playback.position
    val downloads: StateFlow<List<DownloadTask>> = container.downloads.tasks
    /**
     * Boolean view of download/torrent activity for app-shell consumers: progress updates every
     * second never recompose the root navigation shell unless active/idle actually changes.
     */
    val activeTransfers: StateFlow<Boolean> = combine(
        container.downloads.tasks,
        container.torrents.tasks,
    ) { downloadTasks, torrentTasks ->
        downloadTasks.any { it.isActive } || torrentTasks.any { it.isActive }
    }.distinctUntilChanged().stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val enrichmentProgress: StateFlow<EnrichmentProgress> = container.enricher.progress
    val providerDescriptors: List<ProviderDescriptor> get() = container.providerRegistry.descriptors
    val torrents: StateFlow<List<TorrentTask>> = container.torrents.tasks
    val smartDownloadStates: StateFlow<Map<String, SmartDownloadState>> = container.smartDownloads.states
    val folderSyncProgress: StateFlow<FolderSyncProgress> = container.folderSync.progress
    val telegramProgress: StateFlow<TelegramSyncProgress> = container.telegramSync.progress
    val cloudProgress: StateFlow<CloudArchiveProgress> = container.cloudArchive.progress
    val cloudOfflineStates: StateFlow<Map<String, CloudOfflineDownloadState>> =
        container.cloudArchive.offlineDownloadStates
    val accountState: StateFlow<AccountState> = container.accountManager.state
    val accountConfig: StateFlow<AccountConfigDto> = container.accountManager.config
    val accountCaptcha: StateFlow<AccountCaptchaDto?> = container.accountManager.captcha
    val accountNotice: StateFlow<String?> = container.accountManager.notice
    val deviceLinkState: StateFlow<DeviceLinkState> = container.accountManager.deviceLink
    val updateState: StateFlow<UpdateState> = container.updates.state

    /** Foreground-only periodic update check; cancelled whenever the app leaves the foreground. */
    private var updateRefreshJob: Job? = null

    private val _cloudConnecting = MutableStateFlow(false)
    val cloudConnecting: StateFlow<Boolean> = _cloudConnecting.asStateFlow()

    /** Increments after a cloud token is accepted so the UI can clear its input without exposing it. */
    private val _cloudTokenAccepted = MutableStateFlow(0)
    val cloudTokenAccepted: StateFlow<Int> = _cloudTokenAccepted.asStateFlow()

    private val _telegramConnecting = MutableStateFlow(false)
    val telegramConnecting: StateFlow<Boolean> = _telegramConnecting.asStateFlow()

    /** Increments after a token is accepted so the UI can clear its input without exposing it. */
    private val _telegramTokenAccepted = MutableStateFlow(0)
    val telegramTokenAccepted: StateFlow<Int> = _telegramTokenAccepted.asStateFlow()

    private val _torrentPreview = MutableStateFlow(TorrentPreviewState())
    val torrentPreview: StateFlow<TorrentPreviewState> = _torrentPreview.asStateFlow()
    private val _torrentSearch = MutableStateFlow(TorrentSearchState())
    val torrentSearch: StateFlow<TorrentSearchState> = _torrentSearch.asStateFlow()
    private var torrentSearchJob: Job? = null
    private var torrentSearchToken = 0L
    private var torrentPreviewJob: Job? = null
    private var torrentPreviewToken = 0L
    private var pendingTorrentBytes: ByteArray? = null
    private var pendingTorrentPreview: TorrentPreview? = null
    private val torrentResultAnnounced = HashSet<String>()
    private val torrentSessionStart = System.currentTimeMillis()

    private val _importing = MutableStateFlow(false)
    val importing: StateFlow<Boolean> = _importing.asStateFlow()

    private val _nowPlayingOpen = MutableStateFlow(false)
    val nowPlayingOpen: StateFlow<Boolean> = _nowPlayingOpen.asStateFlow()
    private val _queueOpen = MutableStateFlow(false)
    val queueOpen: StateFlow<Boolean> = _queueOpen.asStateFlow()
    private val _lyricsOpen = MutableStateFlow(false)
    val lyricsOpen: StateFlow<Boolean> = _lyricsOpen.asStateFlow()

    private val _sourceSearch = MutableStateFlow(SourceSearchState())
    val sourceSearch: StateFlow<SourceSearchState> = _sourceSearch.asStateFlow()
    private var sourceSearchJob: Job? = null
    private var sourceSearchToken = 0L

    private val _events = Channel<UiEvent>(capacity = Channel.BUFFERED)
    val events: Flow<UiEvent> = _events.receiveAsFlow()

    init {
        viewModelScope.launch {
            container.smartDownloads.messages.collect { message -> showMessage(message) }
        }
        viewModelScope.launch {
            container.folderSync.messages.collect { message -> showMessage(message) }
        }
        viewModelScope.launch {
            container.telegramSync.messages.collect { message -> showMessage(message) }
        }
        viewModelScope.launch {
            container.cloudArchive.messages.collect { message -> showMessage(message) }
        }
        viewModelScope.launch {
            container.updates.messages.collect { message -> showMessage(message) }
        }
        viewModelScope.launch {
            // Record play history once per newly playing track; drives "Jump back in" + Recently played.
            var lastRecordedTrackId: String? = null
            container.playback.state.collect { state ->
                val id = state.currentTrackId
                if (state.isPlaying && id != null && id != lastRecordedTrackId) {
                    lastRecordedTrackId = id
                    container.repository.recordPlay(id)
                }
            }
        }
        viewModelScope.launch {
            container.torrents.tasks.collect { tasks ->
                for (task in tasks) {
                    if (task.status != TorrentTaskStatus.COMPLETED) continue
                    if (task.completedAt < torrentSessionStart) continue
                    if (!torrentResultAnnounced.add(task.id)) continue
                    val managedBySmartDownload = task.isSmartTarget && container.smartDownloads.handlesTorrent(task.id)
                    if (managedBySmartDownload) {
                        autoEnrichTracks(task.importedTrackIds)
                        continue
                    }
                    val selectedCount = task.selectedAudioFiles.size
                    val message = when {
                        task.importedCount > 0 && task.failedFiles.isNotEmpty() ->
                            strings.format("vm.torrent.import.partial", task.importedCount, selectedCount)
                        task.importedCount > 0 ->
                            strings.plural(
                                task.importedCount,
                                "vm.torrent.import.complete.one",
                                "vm.torrent.import.complete.many",
                            )
                        task.failedFiles.isNotEmpty() -> strings["vm.torrent.import.failed"]
                        else -> strings["vm.torrent.import.already"]
                    }
                    showMessage(message)
                    autoEnrichTracks(task.importedTrackIds)
                }
            }
        }
        viewModelScope.launch {
            container.playback.error.filterNotNull().collect { message ->
                showMessage(message)
                container.playback.dismissError()
            }
        }
        viewModelScope.launch {
            container.repository.ready.first { it }
            // Register SAF ContentObservers and follow synced-folder changes for automatic sync.
            container.folderSync.startMonitoring()
            // Telegram automatic sync follows the same lifecycle: startup, resume and a
            // foreground poll, quiet when nothing new was posted.
            container.telegramSync.startMonitoring()
            // Cloud archive: a quiet cooldown-gated sync on startup/resume while enabled.
            container.cloudArchive.startMonitoring()
            // Cloud account: restore a saved session (/v1/auth/me) and load auth capabilities.
            container.accountManager.restoreSession()
            container.accountManager.refreshConfig()
            // Check GitHub Releases hourly (silent when offline).
            container.updates.checkIfDue()
            if (library.value.syncedFolders.isNotEmpty()) {
                // Let the first frame settle before scanning folders on startup. Automatic checks
                // are foreground- and cooldown-gated inside the manager.
                kotlinx.coroutines.delay(1_500)
                container.folderSync.autoCheck("startup")
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Synced phone folders
    // ---------------------------------------------------------------------------------------------

    fun addSyncedFolder(uri: Uri) {
        runCatching {
            container.appContext.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }.onFailure { Log.w("MuifyViewModel", "Folder permission wasn't persistable", it) }
        val name = runCatching { DocumentFile.fromTreeUri(container.appContext, uri)?.name }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')?.takeIf { it.isNotBlank() }
            ?: strings["vm.folder.phone_default"]
        val folder = container.repository.addSyncedFolder(uri.toString(), name)
        showMessage(strings.format("vm.folder.syncing", folder.name))
        container.folderSync.syncFolder(folder.id)
    }

    fun syncAllFolders() = container.folderSync.syncAll("manual")

    fun syncFolder(folderId: String) = container.folderSync.syncFolder(folderId)

    /** Deep verify all synced folders by hashing file contents (manual, IO-heavy). */
    fun verifyFolderContents() = container.folderSync.verifyContents()

    fun verifyFolderContents(folderId: String) = container.folderSync.verifyContents(folderId)

    /** Lifecycle hooks: automatic folder, Telegram, cloud, update and playback ticks only run while foreground. */
    fun onAppForeground() {
        container.playback.setAppForeground(true)
        container.folderSync.setAppForeground(true)
        container.telegramSync.setAppForeground(true)
        container.cloudArchive.setAppForeground(true)
        container.torrents.setAppForeground(true)
        container.updates.clearInstallPermissionHint()
        container.updates.checkIfDue()
        startUpdateRefreshLoop()
    }

    fun onAppBackground() {
        container.playback.setAppForeground(false)
        container.folderSync.setAppForeground(false)
        container.telegramSync.setAppForeground(false)
        container.cloudArchive.setAppForeground(false)
        container.torrents.setAppForeground(false)
        container.repository.flushPending()
        updateRefreshJob?.cancel()
        updateRefreshJob = null
    }

    /**
     * Lightweight foreground-only ticker so a release published while the app stays open surfaces
     * without a restart. [UpdateManager.checkIfDue] still throttles network calls to once per hour
     * and stays silent on network errors.
     */
    private fun startUpdateRefreshLoop() {
        if (updateRefreshJob?.isActive == true) return
        updateRefreshJob = viewModelScope.launch {
            while (isActive) {
                delay(UPDATE_REFRESH_INTERVAL_MS)
                container.updates.checkIfDue()
            }
        }
    }

    fun removeSyncedFolder(folderId: String) {
        container.repository.removeSyncedFolder(folderId)
        showMessage(strings["vm.folder.sync_removed"])
    }

    // ---------------------------------------------------------------------------------------------
    // Telegram bot inbox
    // ---------------------------------------------------------------------------------------------

    /** Validates the pasted BotFather token with getMe; the manager surfaces success/errors. */
    fun connectTelegram(rawToken: String) {
        if (_telegramConnecting.value) return
        val input = rawToken.trim()
        if (input.isEmpty()) {
            showMessage(
                strings[
                    if (library.value.telegram.token.isNotBlank()) {
                        "vm.telegram.token_replace"
                    } else {
                        "vm.telegram.token_paste"
                    },
                ],
            )
            return
        }
        _telegramConnecting.value = true
        viewModelScope.launch {
            try {
                if (container.telegramSync.connect(input)) {
                    _telegramTokenAccepted.update { it + 1 }
                    container.telegramSync.syncNow(trigger = "connect")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                showMessage(strings["vm.telegram.connect_failed"])
            } finally {
                _telegramConnecting.value = false
            }
        }
    }

    fun syncTelegram() = container.telegramSync.syncNow(trigger = "manual")

    /** Saves an optional local Bot API server URL (blank = official cloud API). */
    fun setTelegramServer(rawUrl: String) = container.telegramSync.setServerUrl(rawUrl)

    fun disconnectTelegram() = container.telegramSync.disconnect()

    // ---------------------------------------------------------------------------------------------
    // Muify Cloud archive
    // ---------------------------------------------------------------------------------------------

    /** Validates /health + /v1/stats, saves the cloud URL/token/enabled flag, then syncs if enabled. */
    fun saveCloudConfig(rawUrl: String, rawToken: String, enabled: Boolean) {
        if (_cloudConnecting.value) return
        _cloudConnecting.value = true
        viewModelScope.launch {
            try {
                val typedToken = rawToken.trim()
                if (container.cloudArchive.saveConfig(rawUrl, typedToken, enabled)) {
                    if (typedToken.isNotEmpty()) _cloudTokenAccepted.update { it + 1 }
                    if (enabled) container.cloudArchive.syncNow(trigger = "connect")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                showMessage(strings["vm.cloud.connect_failed"])
            } finally {
                _cloudConnecting.value = false
            }
        }
    }

    fun setCloudEnabled(enabled: Boolean) = container.cloudArchive.setEnabled(enabled)

    fun syncCloudArchive() = container.cloudArchive.syncNow(trigger = "manual")

    fun disconnectCloud() = container.cloudArchive.disconnect()

    // ---------------------------------------------------------------------------------------------
    // Muify Cloud account
    // ---------------------------------------------------------------------------------------------

    fun accountLogin(
        identifier: String,
        password: String,
        captchaId: String? = null,
        captchaAnswer: String? = null,
    ) = container.accountManager.login(identifier, password, captchaId, captchaAnswer)

    fun accountRegister(
        username: String,
        password: String,
        captchaId: String,
        captchaAnswer: String,
    ) = container.accountManager.register(username, password, captchaId, captchaAnswer)

    fun refreshAccountCaptcha() = container.accountManager.refreshCaptcha()

    fun clearAccountCaptcha() = container.accountManager.clearCaptcha()

    fun clearAccountNotice() = container.accountManager.clearNotice()

    fun startAccountDeviceFlow() = container.accountManager.startDeviceFlow()

    fun cancelAccountDeviceFlow() = container.accountManager.cancelDeviceFlow()

    fun accountLogout() = container.accountManager.logout()

    fun refreshAccountMe() = container.accountManager.refreshMe()

    fun refreshAccountConfig() = container.accountManager.refreshConfig()

    fun saveAccountServerUrl(rawUrl: String): Boolean = container.accountManager.setBaseUrl(rawUrl)

    // ---------------------------------------------------------------------------------------------
    // In-app updates (GitHub Releases)
    // ---------------------------------------------------------------------------------------------

    fun checkForUpdates() = container.updates.checkForUpdates(manual = true)

    fun downloadUpdate() = container.updates.downloadUpdate()

    fun installUpdate() = container.updates.installDownloaded()

    fun dismissUpdatePrompt(version: String) = container.updates.dismissPrompt(version)

    // ---------------------------------------------------------------------------------------------
    // Small helpers used by the UI
    // ---------------------------------------------------------------------------------------------

    /**
     * True when a playable audio file exists on this device. Use for local-only UI (Downloaded
     * tab, Downloads screen, "already downloaded" checks) and as the local side of [canPlay].
     */
    fun hasLocalAudio(track: Track?): Boolean {
        // Path check only. Audio lives in app-private storage, the repository prunes missing files
        // on startup and clears audioPath when it deletes audio, and PlaybackEngine re-checks the
        // file before playing. The previous exists()+length() pair ran two filesystem syscalls per
        // track on the main thread inside whole-library UI filters (~20k stats per recompute).
        if (track == null) return false
        return !track.audioPath.isNullOrBlank()
    }

    fun hasLocalAudio(trackId: String): Boolean = hasLocalAudio(library.value.track(trackId))

    /**
     * True when [track] can play now: its audio file is on this device or its cloud audio is
     * ready to stream. Use for play gating, playable counts, search filters and queue contexts.
     */
    fun canPlay(track: Track?): Boolean {
        if (track == null) return false
        if (hasLocalAudio(track)) return true
        return CloudPlayback.streamUrl(track, library.value.cloud) != null
    }

    /** O(1) per row using the identity-memoized liked id set on [AppData]. */
    fun isLiked(trackId: String): Boolean = trackId in library.value.likedTrackIds

    fun isPinned(playlistId: String): Boolean = library.value.playlists.firstOrNull { it.id == playlistId }?.pinned == true

    fun playlistName(playlistId: String): String? = library.value.playlists.firstOrNull { it.id == playlistId }?.name

    fun trackDownload(trackId: String): DownloadTask? = downloads.value.firstOrNull { it.trackId == trackId }

    fun showMessage(message: String, actionLabel: String? = null, action: (() -> Unit)? = null) {
        _events.trySend(UiEvent.Snackbar(message, actionLabel, action))
    }

    // Search history helpers used by the Search screen.
    fun addRecentSearch(query: String) = container.repository.addRecentSearch(query)
    fun removeRecentSearch(query: String) = container.repository.removeRecentSearch(query)
    fun clearRecentSearches() = container.repository.clearRecentSearches()

    // ---------------------------------------------------------------------------------------------
    // Overlay state
    // ---------------------------------------------------------------------------------------------

    fun openNowPlaying() {
        _queueOpen.value = false
        _lyricsOpen.value = false
        _nowPlayingOpen.value = true
    }

    fun closeNowPlaying() {
        _queueOpen.value = false
        _lyricsOpen.value = false
        _nowPlayingOpen.value = false
    }

    fun openQueue() {
        _queueOpen.value = true
    }

    fun closeQueue() {
        _queueOpen.value = false
    }

    fun openLyrics() {
        _lyricsOpen.value = true
    }

    fun closeLyrics() {
        _lyricsOpen.value = false
    }

    fun persistPlayback() {
        container.playback.persistNow()
    }

    // ---------------------------------------------------------------------------------------------
    // Playback
    // ---------------------------------------------------------------------------------------------

    fun playContext(
        tracks: List<Track>,
        startTrackId: String,
        contextName: String,
        contextId: String,
        shuffle: Boolean = false,
        randomStart: Boolean = false,
    ) {
        val playable = tracks.filter { canPlay(it) }
        if (playable.isEmpty()) {
            showMessage(strings["vm.play.no_downloads"])
            return
        }
        val start = if (shuffle && randomStart) {
            playable.random().id
        } else {
            startTrackId.takeIf { id -> playable.any { it.id == id } } ?: playable.first().id
        }
        container.playback.playContext(
            tracks = playable,
            startTrackId = start,
            contextName = contextName,
            contextId = contextId,
            shuffle = shuffle,
            randomStart = shuffle && randomStart,
        )
    }

    fun playCollection(tracks: List<Track>, contextName: String, contextId: String, shuffled: Boolean) {
        val playable = tracks.filter { canPlay(it) }
        if (playable.isEmpty()) {
            showMessage(strings["vm.play.no_downloads"])
            return
        }
        val start = if (shuffled) playable.random().id else playable.first().id
        container.playback.playContext(
            tracks = playable,
            startTrackId = start,
            contextName = contextName,
            contextId = contextId,
            shuffle = shuffled,
            randomStart = false,
        )
    }

    fun playPlaylist(playlistId: String, shuffled: Boolean = false) {
        val data = library.value
        val playlist = playlistFor(data, playlistId) ?: return
        val tracks = data.tracksFor(playlist)
        val isLiked = playlist.isLiked || playlist.id == MuifyIds.LIKED_PLAYLIST
        val contextId = if (isLiked) "liked" else "playlist:${playlist.id}"
        playCollection(tracks, if (isLiked) strings["vm.liked_songs"] else playlistDisplayName(playlist, strings), contextId, shuffled)
    }

    /** Plays [trackId] in the context of the whole playlist, even when only its page is visible. */
    fun playPlaylistTrack(playlistId: String, trackId: String) {
        val data = library.value
        val playlist = playlistFor(data, playlistId) ?: return
        val track = data.track(trackId) ?: return
        if (!canPlay(track)) return
        val isLiked = playlist.isLiked || playlist.id == MuifyIds.LIKED_PLAYLIST
        val contextName = if (isLiked) strings["vm.liked_songs"] else playlistDisplayName(playlist, strings)
        val contextId = if (isLiked) "liked" else "playlist:${playlist.id}"
        playTrackInContext(track, data.tracksFor(playlist), contextName, contextId)
    }

    private fun playlistFor(data: AppData, playlistId: String): Playlist? = when (playlistId) {
        "liked", MuifyIds.LIKED_PLAYLIST ->
            data.likedPlaylist ?: data.playlists.firstOrNull { it.id == playlistId }
        else -> data.playlists.firstOrNull { it.id == playlistId }
    }

    /**
     * Loads one playlist page (100 ids by default) for the paged Playlist screen. Local library
     * data wins; ids missing locally that look like cloud tracks are resolved from Muify Cloud
     * and added as metadata-only library tracks. Never blocks the main thread.
     */
    suspend fun loadPlaylistPage(
        playlistId: String,
        offset: Int,
        pageSize: Int = PLAYLIST_PAGE_SIZE,
    ): PlaylistPage {
        val snapshot = library.value
        val playlist = playlistFor(snapshot, playlistId)
            ?: return PlaylistPage(offset = offset.coerceAtLeast(0), nextOffset = offset.coerceAtLeast(0))
        val slice = playlistPageSlice(playlist.trackIds, offset, pageSize)
        if (slice.ids.isEmpty()) {
            return PlaylistPage(
                offset = slice.offset,
                nextOffset = slice.nextOffset,
                hasMore = slice.hasMore,
                totalCount = slice.totalCount,
            )
        }
        return withContext(Dispatchers.IO) {
            val resolved = HashMap<String, Track>(slice.ids.size)
            val missing = ArrayList<String>()
            for (id in slice.ids) {
                val local = snapshot.track(id)
                if (local != null) resolved[id] = local else missing += id
            }
            var cloudResolved = 0
            if (missing.isNotEmpty()) {
                val fromCloud = try {
                    container.cloudArchive.resolveTracks(missing)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Throwable) {
                    emptyMap()
                }
                for ((id, track) in fromCloud) {
                    resolved[id] = track
                    cloudResolved++
                }
            }
            PlaylistPage(
                tracks = slice.ids.mapNotNull { resolved[it] },
                offset = slice.offset,
                nextOffset = slice.nextOffset,
                hasMore = slice.hasMore,
                totalCount = slice.totalCount,
                cloudResolved = cloudResolved,
            )
        }
    }

    fun playLiked(shuffled: Boolean = false) {
        val liked = library.value.likedPlaylist ?: return
        playCollection(library.value.tracksFor(liked), strings["vm.liked_songs"], "liked", shuffled)
    }

    fun playAlbum(albumId: String, shuffled: Boolean = false) {
        val data = library.value
        val album = data.albums.firstOrNull { it.id == albumId } ?: return
        val tracks = album.trackIds.mapNotNull { data.track(it) }
        playCollection(tracks, album.title, "album:$albumId", shuffled)
    }

    fun playArtist(artistId: String, shuffled: Boolean = false) {
        val data = library.value
        val artist = data.artists.firstOrNull { it.id == artistId } ?: return
        val tracks = data.tracks.filter { t -> t.artists.any { it.id == artistId } }
            .sortedWith(compareByDescending<Track> { it.addedAt }.thenBy { it.title })
        playCollection(tracks, artist.name, "artist:$artistId", shuffled)
    }

    fun playArchiveItem(item: ArchiveItem, startTrackId: String? = null) {
        val playable = item.tracks.filter { hasLocalAudio(it) }
        if (playable.isEmpty()) {
            showMessage(strings["vm.play.download_first"])
            return
        }
        val start = startTrackId?.takeIf { id -> playable.any { it.id == id } } ?: playable.first().id
        container.playback.playContext(playable, start, item.title, "archive:${item.identifier}", shuffle = false)
    }

    /** Plays [track] inside [contextTracks]. Returns false when the track cannot play yet. */
    fun playTrackInContext(track: Track, contextTracks: List<Track>, contextName: String, contextId: String): Boolean {
        if (!canPlay(track)) return false
        container.playback.playContext(contextTracks, track.id, contextName, contextId, shuffle = false, randomStart = false)
        return true
    }

    fun togglePlayPause() = container.playback.togglePlayPause()
    fun seekTo(positionMs: Long) = container.playback.seekTo(positionMs)
    fun skipNext() = container.playback.skipNext()
    fun skipPrevious() = container.playback.skipPrevious()
    fun toggleShuffle() = container.playback.toggleShuffle()
    fun cycleRepeat() = container.playback.cycleRepeat()

    fun playNext(track: Track) {
        if (!canPlay(track)) {
            showMessage(strings["vm.queue.download_first"])
            return
        }
        if (container.playback.playNext(track)) {
            showMessage(strings["vm.queue.added"])
        } else {
            showMessage(strings["vm.queue.add_failed"])
        }
    }

    fun addToQueue(track: Track) {
        if (!canPlay(track)) {
            showMessage(strings["vm.queue.download_first"])
            return
        }
        if (container.playback.addToQueue(track)) {
            showMessage(strings["vm.queue.added"])
        } else {
            showMessage(strings["vm.queue.add_failed"])
        }
    }

    fun jumpToQueueEntry(uid: String) = container.playback.jumpToQueueEntry(uid)

    fun removeFromQueue(uid: String) {
        container.playback.removeQueueEntry(uid)
        showMessage(strings["vm.queue.removed"])
    }

    fun moveQueueEntry(fromIndex: Int, toIndex: Int) = container.playback.moveQueueEntry(fromIndex, toIndex)

    fun clearManualQueue() {
        val state = player.value
        val manualUpcoming = state.upcoming.any { it.origin != com.muify.app.playback.QueueOrigin.CONTEXT }
        container.playback.clearManualQueue()
        if (manualUpcoming) showMessage(strings["vm.queue.cleared"])
    }

    fun stopAndDismissPlayer() {
        container.playback.stopAndClear()
        closeNowPlaying()
    }

    // ---------------------------------------------------------------------------------------------
    // Likes & playlists
    // ---------------------------------------------------------------------------------------------

    fun toggleLike(trackId: String) {
        val track = library.value.track(trackId) ?: return
        val wasLiked = isLiked(trackId)
        val nowLiked = container.repository.toggleLike(trackId)
        if (nowLiked) container.cloudArchive.queueArtistsForTracks(listOf(track))
        showMessage(
            strings[if (nowLiked) "vm.like.added" else "vm.like.removed"],
            actionLabel = strings["vm.undo"],
        ) { container.repository.setLiked(trackId, wasLiked) }
    }

    fun createPlaylist(name: String, description: String = ""): String =
        container.repository.createPlaylist(name, description)

    fun updatePlaylist(id: String, name: String, description: String) {
        container.repository.updatePlaylist(id, name = name, description = description)
    }

    fun deletePlaylist(id: String) {
        val name = playlistName(id) ?: return
        container.repository.deletePlaylist(id)
        showMessage(strings.format("vm.playlist.deleted", name))
    }

    fun setPinned(id: String, pinned: Boolean) {
        if (pinned) {
            val alreadyPinned = isPinned(id)
            val pinnedCount = library.value.playlists.count { it.pinned && !it.isLiked }
            if (!alreadyPinned && pinnedCount >= MAX_PINS) {
                showMessage(strings.format("vm.playlist.pin_limit", MAX_PINS))
                return
            }
        }
        container.repository.setPlaylistPinned(id, pinned)
    }

    fun addToPlaylist(playlistId: String, trackId: String) {
        val playlist = library.value.playlists.firstOrNull { it.id == playlistId } ?: return
        library.value.track(trackId)?.let { container.cloudArchive.queueArtistsForTracks(listOf(it)) }
        if (playlist.isLiked) {
            if (!isLiked(trackId)) toggleLike(trackId)
            return
        }
        container.repository.addTrackToPlaylist(playlistId, trackId)
        showMessage(strings.format("vm.playlist.added_to", playlistDisplayName(playlist, strings)))
    }

    fun removeFromPlaylist(playlistId: String, index: Int) {
        val playlist = library.value.playlists.firstOrNull { it.id == playlistId } ?: return
        val trackId = playlist.trackIds.getOrNull(index) ?: return
        if (playlist.isLiked) {
            toggleLike(trackId)
            return
        }
        val name = playlistDisplayName(playlist, strings)
        container.repository.removeTrackAt(playlistId, index)
        showMessage(strings.format("vm.playlist.removed_from", name), actionLabel = strings["vm.undo"]) {
            container.repository.addTracksToPlaylist(playlistId, listOf(trackId), position = index)
        }
    }

    fun movePlaylistTrack(playlistId: String, fromIndex: Int, toIndex: Int) {
        container.repository.moveTrackInPlaylist(playlistId, fromIndex, toIndex)
    }

    // ---------------------------------------------------------------------------------------------
    // Downloads & remote acquisition
    // ---------------------------------------------------------------------------------------------

    /**
     * Central tap handler for every track row: local files and cloud-ready tracks play in
     * [contextTracks]; missing tracks (linked or unlinked) are queued in the cloud archive when
     * it is configured (inline icons show progress); otherwise no-op. Never downloads audio to the
     * device and never shows a popup. Returns true only when playback started.
     */
    fun activateTrack(
        track: Track,
        contextTracks: List<Track>,
        contextName: String,
        contextId: String,
    ): Boolean {
        val latest = library.value.track(track.id) ?: track
        return when (resolveTrackActivation(hasLocalAudio(latest), latest, library.value.cloud)) {
            TrackActivationAction.PLAY ->
                playTrackInContext(latest, contextTracks, contextName, contextId)
            TrackActivationAction.QUEUE_CLOUD -> {
                container.cloudArchive.requestStreamingQueue(latest)
                false
            }
            TrackActivationAction.NONE -> false
        }
    }

    /**
     * Explicit Download for one track (song row button / 3-dot menu / header buttons): no-op for
     * local files; when cloud downloads are configured the track is queued in the cloud archive
     * (linked or unlinked, matched by metadata) and downloaded to the device once ready; otherwise
     * falls back to the explicit smart downloader so Download is never a silent no-op. No popups —
     * row/download icons show state.
     */
    fun downloadTrackForOffline(track: Track): Boolean {
        val latest = library.value.track(track.id) ?: track
        if (hasLocalAudio(latest)) return false
        val plan = planExplicitOfflineDownloads(listOf(latest), library.value.cloud)
        val group = plan.cloudGroups.firstOrNull()
        if (group != null &&
            container.cloudArchive.requestOfflineDownload(
                kind = group.kind,
                tracks = group.tracks,
                artistName = group.artistName,
                albumTitle = group.albumTitle,
            )
        ) {
            return true
        }
        container.smartDownloads.request(latest.id)
        return true
    }

    /**
     * Explicit bulk Download (album/playlist/artist header buttons): skips local files, routes
     * all missing targets through the cloud archive when cloud downloads are configured, and
     * sends fallback tracks (when cloud is disabled/token missing/invalid URL or the archive
     * rejects them) through the explicit smart downloader.
     */
    fun downloadTracksForOffline(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val data = library.value
        val targets = tracks
            .map { input -> data.track(input.id) ?: input }
            .distinctBy { it.id }
            .filter { !hasLocalAudio(it) }
        if (targets.isEmpty()) return
        val plan = planExplicitOfflineDownloads(targets, data.cloud)
        val smartTrackIds = ArrayList<String>(plan.smartTrackIds)
        for (group in plan.cloudGroups) {
            val accepted = container.cloudArchive.requestOfflineDownload(
                kind = group.kind,
                tracks = group.tracks,
                artistName = group.artistName,
                albumTitle = group.albumTitle,
            )
            if (!accepted) smartTrackIds += group.tracks.map { it.id }
        }
        if (smartTrackIds.isNotEmpty()) {
            container.smartDownloads.requestAll(smartTrackIds.distinct())
        }
    }

    /**
     * Resolves the row status icon for [track] from local file presence, cloud configuration and
     * link/status, and any explicit offline download state. Cheap per row: no library scans.
     */
    fun trackCloudUiState(
        track: Track,
        offline: CloudOfflineDownloadState? = cloudOfflineStates.value[track.id],
    ): TrackCloudUiState {
        val cloud = library.value.cloud
        return resolveTrackCloudUiState(
            hasLocalFile = hasLocalAudio(track),
            cloudEnabled = cloud.enabled && cloud.token.isNotBlank(),
            track = track,
            offline = offline,
        )
    }

    /** True while the connected cloud archive lacks this song's audio (shows Cloud Request). */
    fun trackCloudRequest(track: Track): Boolean {
        val cloud = library.value.cloud
        return trackNeedsCloudRequest(track, cloudEnabled = cloud.enabled && cloud.token.isNotBlank())
    }

    /** True while the connected cloud archive lacks any track of this album (shows Cloud Request). */
    fun albumCloudRequest(tracks: List<Track>): Boolean {
        val cloud = library.value.cloud
        return albumNeedsCloudRequest(tracks, cloudEnabled = cloud.enabled && cloud.token.isNotBlank())
    }

    /** Clears streamed-audio cache entries off the main thread (offline downloads untouched). */
    suspend fun clearStreamCache() {
        withContext(Dispatchers.IO) { CloudStreamCache.clear(container.appContext) }
    }

    /** Current stream cache size in bytes, read off the main thread. */
    suspend fun streamCacheSizeBytes(): Long = withContext(Dispatchers.IO) {
        CloudStreamCache.sizeBytes(container.appContext)
    }

    fun downloadTrack(track: Track): Boolean {
        if (hasLocalAudio(track)) {
            showMessage(strings["vm.download.already_downloaded"])
            return false
        }
        val url = track.downloadUrl ?: track.sourceUrl?.takeIf { track.source == SourceKind.DIRECT }
        if (url.isNullOrBlank()) {
            showMessage(strings["vm.download.no_link"])
            return false
        }
        container.cloudArchive.queueArtistsForTracks(listOf(track))
        container.downloads.enqueue(track, url, sourceLabel(track.source))
        showMessage(strings["vm.download.started"])
        return true
    }

    fun downloadTracks(tracks: List<Track>, sourceLabel: String = "Internet Archive") {
        val entries = tracks.filter { !hasLocalAudio(it) }
            .mapNotNull { track -> track.downloadUrl?.let { track to it } }
        if (entries.isEmpty()) {
            showMessage(strings["vm.download.nothing"])
            return
        }
        container.cloudArchive.queueArtistsForTracks(entries.map { it.first })
        container.downloads.enqueueAll(entries, sourceLabel)
        showMessage(
            if (entries.size == 1) {
                strings["vm.download.started"]
            } else {
                strings.plural(
                    entries.size,
                    "vm.download.downloading_tracks.one",
                    "vm.download.downloading_tracks.many",
                )
            },
        )
    }

    fun enqueueAlbumDownload(item: ArchiveItem) {
        val entries = item.tracks.filter { !hasLocalAudio(it) }.mapNotNull { track -> track.downloadUrl?.let { track to it } }
        if (entries.isEmpty()) {
            showMessage(strings["vm.download.no_mp3"])
            return
        }
        container.cloudArchive.queueArtists(
            buildList {
                if (item.creator.isNotBlank()) add(item.creator)
                item.tracks.forEach { track -> addAll(track.artists.map { it.name }) }
            },
        )
        container.downloads.enqueueAll(entries, sourceLabel(SourceKind.ARCHIVE))
        showMessage(
            strings.plural(
                entries.size,
                "vm.download.downloading_tracks.one",
                "vm.download.downloading_tracks.many",
            ),
        )
    }

    fun cancelDownload(trackId: String) = container.downloads.cancel(trackId)
    fun retryDownload(trackId: String) = container.downloads.retry(trackId)
    fun retryAllFailedDownloads() = container.downloads.retryAllFailed()
    fun resumeDownload(trackId: String) { container.downloads.resume(trackId) }
    fun removeDownloadTask(trackId: String) = container.downloads.removeTask(trackId)
    fun clearFinishedDownloads() = container.downloads.clearFinished()

    /** Pauses all HTTP/official downloads, torrents and smart downloads. */
    fun pauseAllDownloads() {
        viewModelScope.launch {
            val count = runCatching { container.smartDownloads.pauseAll() }.getOrElse { error ->
                showMessage(error.message?.takeIf { it.isNotBlank() } ?: strings["vm.download.pause_failed"])
                return@launch
            }
            showMessage(
                if (count > 0) {
                    strings.plural(count, "vm.download.paused.one", "vm.download.paused.many")
                } else {
                    strings["vm.download.pause_none"]
                },
            )
        }
    }

    /** Resumes all paused HTTP/official downloads, torrents and smart downloads. */
    fun resumeAllDownloads() {
        viewModelScope.launch {
            val count = runCatching { container.smartDownloads.resumeAll() }.getOrElse { error ->
                showMessage(error.message?.takeIf { it.isNotBlank() } ?: strings["vm.download.resume_failed"])
                return@launch
            }
            when {
                count > 0 -> showMessage(
                    strings.plural(count, "vm.download.resumed.one", "vm.download.resumed.many"),
                )
                hasPausedDownloadWork() ->
                    showMessage(strings["vm.download.resume_wifi"])
                else -> showMessage(strings["vm.download.resume_none"])
            }
        }
    }

    /** Stops (cancels) all active and paused HTTP/official downloads, torrents and smart downloads. */
    fun stopAllDownloads() {
        viewModelScope.launch {
            val count = runCatching { container.smartDownloads.stopAll() }.getOrElse { error ->
                showMessage(error.message?.takeIf { it.isNotBlank() } ?: strings["vm.download.stop_failed"])
                return@launch
            }
            showMessage(
                if (count > 0) {
                    strings.plural(count, "vm.download.stopped.one", "vm.download.stopped.many")
                } else {
                    strings["vm.download.stop_none"]
                },
            )
        }
    }

    private fun hasPausedDownloadWork(): Boolean =
        downloads.value.any { it.status == DownloadStatus.PAUSED } ||
            torrents.value.any { it.status == TorrentTaskStatus.PAUSED } ||
            smartDownloadStates.value.values.any { it.phase == SmartDownloadPhase.PAUSED }

    fun removeDownload(trackId: String) {
        val track = library.value.track(trackId) ?: return
        val url = track.downloadUrl
        container.repository.removeDownload(trackId)
        showMessage(
            strings["vm.download.removed"],
            actionLabel = if (url != null) strings["vm.undo"] else null,
            action = if (url != null) {
                { container.downloads.enqueue(track.copy(audioPath = null), url, sourceLabel(track.source)) }
            } else null,
        )
    }

    fun deleteTrack(trackId: String) {
        val track = library.value.track(trackId) ?: return
        container.repository.deleteTrack(trackId)
        showMessage(strings.format("vm.track.deleted", track.title))
    }

    /**
     * Adds a direct audio link. Returns null when accepted, or a user-facing error message.
     * Only HTTPS links to public hosts are accepted. The caller confirms the user has rights.
     */
    fun downloadDirectUrl(
        url: String,
        title: String,
        artist: String,
        album: String,
        attachTrackId: String? = null,
    ): String? {
        val httpUrl = url.trim().toHttpUrlOrNull() ?: return strings["vm.url.invalid"]
        if (!httpUrl.isHttps) return strings["vm.url.https_only"]
        if (isPrivateHost(httpUrl.host)) return strings["vm.url.private_host"]
        if (!httpUrl.username.isEmpty() || !httpUrl.password.isEmpty()) return strings["vm.url.credentials"]
        val cleanUrl = httpUrl.newBuilder().fragment(null).build().toString()

        val existing = attachTrackId?.let { library.value.track(it) }
        val track = if (existing != null) {
            existing.copy(downloadUrl = cleanUrl, source = existing.source)
        } else {
            val normalized = cleanUrl.trimEnd('/')
            val id = stableId("url", normalized)
            val artistName = artist.trim().ifBlank { UNKNOWN_ARTIST }
            val albumName = album.trim().ifBlank { strings["vm.url.fallback_album"] }
            val fallbackTitle = httpUrl.pathSegments.lastOrNull().orEmpty()
                .substringBeforeLast('.')
                .replace('_', ' ')
                .replace('-', ' ')
                .replace(Regex("\\s+"), " ")
                .trim()
                .ifBlank { strings["vm.url.fallback_title"] }
            Track(
                id = id,
                title = title.trim().ifBlank { fallbackTitle },
                artists = listOf(ArtistRef(stableId("ar", artistName.lowercase()), artistName)),
                albumId = stableId("al", "$albumName|$artistName"),
                albumTitle = albumName,
                coverUrl = null,
                audioPath = null,
                source = SourceKind.DIRECT,
                sourceUrl = cleanUrl,
                downloadUrl = cleanUrl,
                addedAt = System.currentTimeMillis(),
            )
        }
        container.downloads.enqueue(track, cleanUrl, sourceLabel(SourceKind.DIRECT))
        showMessage(strings["vm.download.started"])
        return null
    }

    private fun isPrivateHost(rawHost: String): Boolean {
        val host = rawHost.lowercase().trimEnd('.')
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local") || host == "::1" || host == "0.0.0.0") return true
        val parts = host.split('.').mapNotNull { it.toIntOrNull() }
        if (parts.size == 4) {
            val a = parts[0]
            val b = parts[1]
            if (a == 10 || a == 127 || a == 0) return true
            if (a == 169 && b == 254) return true
            if (a == 172 && b in 16..31) return true
            if (a == 192 && b == 168) return true
            if (a == 100 && b in 64..127) return true
        }
        if (host.contains(':')) {
            // IPv6 literal: block loopback, link-local and unique-local ranges.
            if (host == "::1" || host.startsWith("fe80:") || host.startsWith("fc") || host.startsWith("fd")) return true
        }
        return false
    }

    private fun sourceLabel(source: String): String = when (source) {
        SourceKind.ARCHIVE -> strings["vm.source.archive"]
        SourceKind.DIRECT -> strings["vm.source.direct"]
        SourceKind.CATALOG -> strings["vm.source.catalog"]
        SourceKind.CLOUD -> strings["vm.source.cloud"]
        else -> strings["vm.source.download"]
    }

    // ---------------------------------------------------------------------------------------------
    // Smart legal-source matching (exact pinning)
    // ---------------------------------------------------------------------------------------------

    /**
     * Searches Muify's licensed catalogues for a copy of [trackId] that matches its metadata
     * exactly enough to pin. Cancels any previous search and publishes results to [sourceSearch].
     */
    fun findLegalSources(trackId: String) {
        sourceSearchJob?.cancel()
        sourceSearchJob = null
        val token = ++sourceSearchToken
        val track = library.value.track(trackId)
        if (track == null) {
            _sourceSearch.value = SourceSearchState(
                trackId = trackId,
                searching = false,
                error = strings["vm.sources.track_missing"],
                searchedAt = System.currentTimeMillis(),
            )
            return
        }
        _sourceSearch.value = SourceSearchState(trackId = trackId, searching = true)
        sourceSearchJob = viewModelScope.launch {
            try {
                val matches = container.legalSourceResolver.findMatches(track, limit = 6)
                ensureActive()
                if (sourceSearchToken != token) return@launch
                _sourceSearch.value = SourceSearchState(
                    trackId = trackId,
                    searching = false,
                    matches = matches,
                    error = null,
                    searchedAt = System.currentTimeMillis(),
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (sourceSearchToken != token) return@launch
                _sourceSearch.value = SourceSearchState(
                    trackId = trackId,
                    searching = false,
                    matches = emptyList(),
                    error = error.message?.takeIf { it.isNotBlank() }
                        ?: strings["vm.sources.unreachable"],
                    searchedAt = System.currentTimeMillis(),
                )
            } finally {
                if (sourceSearchToken == token) sourceSearchJob = null
            }
        }
    }

    fun clearLegalSourceSearch() {
        sourceSearchToken++
        sourceSearchJob?.cancel()
        sourceSearchJob = null
        _sourceSearch.value = SourceSearchState()
    }

    /**
     * Attaches a pinned legal-source match to the local track and starts its download. Only
     * [LegalSourceMatch.pinAllowed] candidates are accepted; everything else is refused.
     */
    fun downloadLegalMatch(trackId: String, match: LegalSourceMatch) {
        val existing = library.value.track(trackId) ?: return
        if (hasLocalAudio(existing)) {
            showMessage(strings["vm.sources.already_local"])
            return
        }
        if (!match.pinAllowed) {
            showMessage(strings["vm.sources.not_exact"])
            return
        }
        val archiveTrack = match.archiveTrack
        val url = archiveTrack.downloadUrl?.takeIf { it.isNotBlank() } ?: return
        val attached = existing.copy(
            downloadUrl = url,
            source = SourceKind.ARCHIVE,
            sourceUrl = archiveTrack.sourceUrl,
            license = archiveTrack.license,
            attribution = archiveTrack.attribution,
            coverUrl = existing.coverUrl ?: archiveTrack.coverUrl,
            year = existing.year ?: archiveTrack.year,
        )
        container.downloads.enqueue(attached, url, sourceLabel(SourceKind.ARCHIVE))
        showMessage(strings.format("vm.sources.pinned_started", legalMatchPercent(match.match)))
    }

    private fun legalMatchPercent(result: TrackMatchResult): Int {
        val confidence = result.confidence.coerceIn(0f, 1f)
        if (confidence > 0f) return (confidence * 100f).roundToInt().coerceIn(0, 100)
        return result.score.coerceIn(0, 100)
    }

    // ---------------------------------------------------------------------------------------------
    // Internet Archive search
    // ---------------------------------------------------------------------------------------------

    @Throws(ArchiveException::class)
    suspend fun searchArchive(query: String, page: Int = 1): List<ArchiveSearchItem> {
        val permissiveOnly = !library.value.settings.includeRestrictedLicenses
        return container.archive.search(query, permissiveOnly = permissiveOnly, page = page)
    }

    @Throws(ArchiveException::class)
    suspend fun fetchArchiveItem(identifier: String): ArchiveItem = container.archive.item(identifier)

    suspend fun fetchLyrics(track: Track): com.muify.app.data.LyricsResult? = container.lyrics.fetch(track)

    // ---------------------------------------------------------------------------------------------
    // MuEnricher
    // ---------------------------------------------------------------------------------------------

    fun enrichLibraryMissing(force: Boolean = false) = container.enricher.enrichLibraryMissing(force)
    fun enrichArtist(artistId: String, force: Boolean = true) = container.enricher.enrichArtist(artistId, force)
    fun enrichAlbum(albumId: String, force: Boolean = true) = container.enricher.enrichAlbum(albumId, force)
    fun enrichPlaylist(playlistId: String, force: Boolean = true) = container.enricher.enrichPlaylist(playlistId, force)
    fun enrichTrack(trackId: String, force: Boolean = false) {
        container.enricher.enrichTrack(trackId, force)
        showMessage(strings[if (force) "vm.enrich.refreshing" else "vm.enrich.finding"])
    }

    fun cancelEnrichment() = container.enricher.cancel()

    // ---------------------------------------------------------------------------------------------
    // Open catalog: complete album tracklists, artist profiles and remote search
    // ---------------------------------------------------------------------------------------------

    suspend fun searchCatalog(query: String): CatalogSearchResult = container.catalog.search(query)

    suspend fun searchCloudArchive(query: String): com.muify.app.cloud.CloudSearchResponseDto =
        container.cloudArchive.searchCatalog(query)

    suspend fun importCloudArtist(artistId: String, artistName: String? = null): String? =
        container.cloudArchive.importCloudArtist(artistId, artistName)

    suspend fun importCloudAlbum(
        artistId: String,
        albumId: String,
        artistName: String? = null,
    ): String? =
        container.cloudArchive.importCloudAlbum(artistId, albumId, artistName)

    suspend fun importCloudTrack(artistId: String, trackId: String): String? =
        container.cloudArchive.importCloudTrack(artistId, trackId)

    fun queueSearchDiscoveryArtists(names: Collection<String>) =
        container.cloudArchive.queueSearchDiscoveryArtists(names)

    fun albumNeedsTracklist(albumId: String): Boolean = container.catalog.albumNeedsTracklist(albumId)

    suspend fun ensureAlbumTracklist(albumId: String, force: Boolean = false): String? =
        container.catalog.ensureAlbum(albumId, force)

    /** Refreshes album metadata and re-fetches the complete tracklist from open catalogs. */
    fun refreshAlbum(albumId: String) {
        container.enricher.enrichAlbum(albumId, force = true)
        viewModelScope.launch {
            runCatching { container.catalog.ensureAlbum(albumId, force = true) }
        }
    }

    suspend fun ensureCatalogAlbum(album: CatalogAlbum, force: Boolean = false): String? {
        val id = container.catalog.ensureCatalogAlbum(album, force)
        if (id != null) {
            container.cloudArchive.queueArtists(
                buildList {
                    if (album.artistName.isNotBlank()) add(album.artistName)
                    album.tracks.forEach { track -> addAll(track.artists) }
                },
            )
        }
        return id
    }

    suspend fun ensureCatalogAlbumFromRelease(artistName: String, release: DiscographyRelease): String? {
        val mbid = release.mbid?.trim()?.takeIf { it.isNotBlank() }
        val album = CatalogAlbum(
            providerId = if (mbid != null) "musicbrainz" else "",
            providerItemId = mbid,
            title = release.title,
            artistName = artistName,
            year = release.year,
            releaseDate = release.releaseDate,
            albumType = release.albumType,
            coverUrl = release.coverUrl,
            trackCount = release.trackCount,
            mbid = mbid,
            externalIds = mbid?.let { mapOf("musicbrainz" to it) } ?: emptyMap(),
        )
        val id = container.catalog.ensureCatalogAlbum(album)
        if (id != null && artistName.isNotBlank()) container.cloudArchive.queueArtists(listOf(artistName))
        return id
    }

    fun artistNeedsEnrichment(artistId: String): Boolean = container.catalog.artistNeedsEnrichment(artistId)

    suspend fun ensureArtistComplete(
        artistId: String,
        name: String,
        mbidHint: String? = null,
        force: Boolean = false,
    ): String? = container.catalog.ensureArtist(artistId, name, mbidHint, force)

    suspend fun ensureCatalogArtist(artist: CatalogArtist): String? {
        val id = container.catalog.ensureCatalogArtist(artist)
        if (id != null && artist.name.isNotBlank()) container.cloudArchive.queueArtists(listOf(artist.name))
        return id
    }

    fun refreshArtist(artistId: String, name: String) {
        viewModelScope.launch {
            runCatching { container.catalog.ensureArtist(artistId, name, force = true) }
        }
    }

    suspend fun materializeCatalogTrack(hit: CatalogTrackHit): String? {
        val id = container.catalog.materializeCatalogTrack(hit)
        if (id != null) {
            container.cloudArchive.queueArtists(
                buildList {
                    if (hit.albumArtist.isNotBlank()) add(hit.albumArtist)
                    addAll(hit.track.artists)
                },
            )
        }
        return id
    }

    // ---------------------------------------------------------------------------------------------
    // Licensed torrents
    // ---------------------------------------------------------------------------------------------

    /** Torrent features stay installed but are off unless enabled in Music sources settings. */
    private fun requireTorrentsEnabled(): Boolean {
        if (library.value.settings.torrentsEnabled) return true
        showMessage(strings["vm.torrent.enable_hint"])
        return false
    }

    fun clearTorrentPreview() {
        torrentPreviewToken++
        torrentPreviewJob?.cancel()
        torrentPreviewJob = null
        pendingTorrentBytes = null
        pendingTorrentPreview = null
        _torrentPreview.value = TorrentPreviewState()
    }

    private fun beginTorrentPreview(): Long {
        torrentPreviewToken++
        torrentPreviewJob?.cancel()
        torrentPreviewJob = null
        pendingTorrentBytes = null
        pendingTorrentPreview = null
        _torrentPreview.value = TorrentPreviewState(loading = true)
        return torrentPreviewToken
    }

    /** Reads a user-picked .torrent document and parses its metadata for preview. */
    fun previewTorrentUri(uri: Uri) {
        if (!requireTorrentsEnabled()) return
        val token = beginTorrentPreview()
        torrentPreviewJob = viewModelScope.launch {
            try {
                val (bytes, name) = withContext(Dispatchers.IO) { readTorrentDocument(uri) }
                ensureActive()
                val preview = container.torrents.inspect(bytes)
                ensureActive()
                if (torrentPreviewToken != token) return@launch
                pendingTorrentBytes = bytes
                pendingTorrentPreview = preview.copy(suggestedOrigin = name?.takeIf { it.isNotBlank() }?.let { strings["vm.torrent.origin.file"] } ?: preview.suggestedOrigin)
                _torrentPreview.value = TorrentPreviewState(preview = pendingTorrentPreview, fileName = name)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (torrentPreviewToken == token) {
                    _torrentPreview.value = TorrentPreviewState(error = friendlyTorrentPreviewError(error))
                }
            }
        }
    }

    /** Accepts a magnet link or an https:// URL to a .torrent file. */
    fun previewTorrentInput(rawInput: String) {
        if (!requireTorrentsEnabled()) return
        val input = rawInput.trim()
        val token = beginTorrentPreview()
        if (input.isEmpty()) {
            _torrentPreview.value = TorrentPreviewState(error = strings["vm.torrent.preview.empty"])
            return
        }
        if (input.startsWith("magnet:", ignoreCase = true)) {
            val hash = TorrentUtils.extractMagnetInfoHash(input)
            if (hash == null) {
                _torrentPreview.value = TorrentPreviewState(error = strings["vm.torrent.preview.bad_magnet"])
                return
            }
            val preview = TorrentPreview(
                sourceKind = TorrentSourceKind.MAGNET,
                name = TorrentUtils.magnetDisplayName(input),
                infoHash = hash,
                magnetUri = input,
                sourceUri = input,
                suggestedOrigin = strings["vm.torrent.origin.magnet"],
            )
            pendingTorrentPreview = preview
            _torrentPreview.value = TorrentPreviewState(preview = preview)
            return
        }
        if (!TorrentUtils.isTorrentUrl(input)) {
            _torrentPreview.value = TorrentPreviewState(error = strings["vm.torrent.preview.invalid_input"])
            return
        }
        torrentPreviewJob = viewModelScope.launch {
            try {
                val (bytes, cleanUrl, host, suggestedOrigin) = withContext(Dispatchers.IO) { fetchTorrentUrl(input) }
                ensureActive()
                val preview = container.torrents.inspect(bytes).copy(
                    sourceKind = TorrentSourceKind.TORRENT_URL,
                    sourceUri = cleanUrl,
                    suggestedOrigin = suggestedOrigin,
                )
                ensureActive()
                if (torrentPreviewToken != token) return@launch
                pendingTorrentBytes = bytes
                pendingTorrentPreview = preview
                _torrentPreview.value = TorrentPreviewState(preview = preview)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (torrentPreviewToken == token) {
                    _torrentPreview.value = TorrentPreviewState(error = friendlyTorrentPreviewError(error))
                }
            }
        }
    }

    /** Starts the previewed torrent. Only audio file selections are accepted. */
    fun confirmPendingTorrent(selectedFileIndices: Set<Int>) {
        if (!requireTorrentsEnabled()) return
        val preview = pendingTorrentPreview ?: _torrentPreview.value.preview ?: return
        val bytes = pendingTorrentBytes
        if (preview.sourceKind != TorrentSourceKind.MAGNET && bytes == null) {
            _torrentPreview.update { it.copy(error = strings["vm.torrent.missing_data"]) }
            return
        }
        val audioIndices = preview.audioFiles.map { it.index }.toSet()
        val selection = selectedFileIndices.filter { it in audioIndices }.toSet()
        if (preview.metadataAvailable && selection.isEmpty()) {
            _torrentPreview.update { it.copy(error = strings["vm.torrent.select_audio"]) }
            return
        }
        if (preview.sourceKind == TorrentSourceKind.MAGNET && preview.metadataAvailable) {
            // Metadata may have been available only if the preview came from another path; ensure no stale bytes.
        }
        torrentPreviewJob?.cancel()
        torrentPreviewJob = viewModelScope.launch {
            try {
                container.torrents.addTorrent(
                    preview = preview,
                    torrentBytes = bytes,
                    selectedFileIndices = if (preview.metadataAvailable) selection else null,
                    originLabel = preview.suggestedOrigin,
                    licenseLabel = preview.licenseLabel,
                    licenseUrl = preview.licenseUrl,
                    sourcePageUrl = preview.sourcePageUrl,
                    attribution = preview.attribution,
                    attachTrackId = preview.attachTrackId,
                )
                clearTorrentPreview()
                showMessage(strings["vm.torrent.started"])
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                _torrentPreview.update {
                    it.copy(loading = false, error = error.message?.takeIf { msg -> msg.isNotBlank() } ?: strings["vm.torrent.start_failed"])
                }
            }
        }
    }

    /**
     * Downloads a pinned Internet Archive match through its published item torrent. The exact
     * matched audio file is preselected; when it is the only selected file the imported audio
     * attaches directly to the existing library track.
     */
    fun downloadLegalMatchAsTorrent(
        trackId: String,
        match: LegalSourceMatch,
        onStarted: () -> Unit = {},
        onFailed: () -> Unit = {},
    ) {
        if (!requireTorrentsEnabled()) {
            onFailed()
            return
        }
        val existing = library.value.track(trackId)
        if (existing == null) {
            onFailed()
            return
        }
        if (hasLocalAudio(existing)) {
            showMessage(strings["vm.sources.already_local"])
            onFailed()
            return
        }
        if (!match.pinAllowed) {
            showMessage(strings["vm.sources.not_exact"])
            onFailed()
            return
        }
        val identifier = match.itemIdentifier.ifBlank { match.itemPageUrl.trimEnd('/').substringAfterLast('/') }
        if (identifier.isBlank()) {
            showMessage(strings["vm.torrent.no_item_id"])
            onFailed()
            return
        }
        val torrentUrl = TorrentUtils.archiveTorrentUrl(identifier)
        val preferredFileName = match.archiveTrack.downloadUrl?.substringAfterLast('/')
        viewModelScope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) { fetchTorrentUrl(torrentUrl).bytes }
                val inspected = container.torrents.inspect(bytes)
                val preferred = TorrentUtils.preferredSelection(inspected.files, preferredFileName)
                val audioIndices = inspected.files.filter { it.audio }.map { it.index }.toSet()
                val selection = preferred.filter { it in audioIndices }.toSet().ifEmpty { TorrentUtils.defaultSelection(inspected.files) }
                if (selection.isEmpty()) {
                    showMessage(strings["vm.torrent.archive_no_audio"])
                    onFailed()
                    return@launch
                }
                val attachId = trackId.takeIf { selection.size == 1 }
                val preview = inspected.copy(
                    sourceKind = TorrentSourceKind.TORRENT_URL,
                    sourceUri = torrentUrl,
                    suggestedOrigin = sourceLabel(SourceKind.ARCHIVE),
                    licenseLabel = match.itemLicenseLabel,
                    licenseUrl = match.itemLicenseUrl,
                    sourcePageUrl = match.itemPageUrl,
                    attribution = match.itemCreator,
                    attachTrackId = attachId,
                )
                container.torrents.addTorrent(
                    preview = preview,
                    torrentBytes = bytes,
                    selectedFileIndices = selection,
                    originLabel = sourceLabel(SourceKind.ARCHIVE),
                    licenseLabel = preview.licenseLabel,
                    licenseUrl = preview.licenseUrl,
                    sourcePageUrl = preview.sourcePageUrl,
                    attribution = preview.attribution,
                    attachTrackId = attachId,
                    sourceKindOverride = TorrentSourceKind.TORRENT_URL,
                )
                showMessage(strings["vm.torrent.started_pinned"])
                onStarted()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                showMessage(error.message?.takeIf { it.isNotBlank() } ?: strings["vm.torrent.archive_start_failed"])
                onFailed()
            }
        }
    }

    /** Searches public music torrent indexes (Torrents-CSV, BT4G) and ranks lossless first. */
    fun searchTorrents(rawQuery: String) {
        if (!requireTorrentsEnabled()) return
        val query = rawQuery.trim()
        if (query.isEmpty()) {
            showMessage(strings["vm.torrent.search.empty_query"])
            return
        }
        torrentSearchJob?.cancel()
        val token = ++torrentSearchToken
        _torrentSearch.value = TorrentSearchState(query = query, searching = true)
        torrentSearchJob = viewModelScope.launch {
            try {
                val result = container.torrentSearch.search(query)
                ensureActive()
                if (torrentSearchToken != token) return@launch
                _torrentSearch.value = TorrentSearchState(
                    query = query,
                    searching = false,
                    hits = result.hits,
                    errors = result.errors,
                    searchedAt = System.currentTimeMillis(),
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (torrentSearchToken != token) return@launch
                _torrentSearch.value = TorrentSearchState(
                    query = query,
                    searching = false,
                    errors = listOf(error.message?.takeIf { it.isNotBlank() } ?: strings["vm.torrent.search.failed"]),
                    searchedAt = System.currentTimeMillis(),
                )
            } finally {
                if (torrentSearchToken == token) torrentSearchJob = null
            }
        }
    }

    fun clearTorrentSearch() {
        torrentSearchToken++
        torrentSearchJob?.cancel()
        torrentSearchJob = null
        _torrentSearch.value = TorrentSearchState()
    }

    /** Starts downloading a chosen search result. Magnet results start immediately. */
    fun downloadTorrentSearchHit(hit: TorrentSearchHit) {
        if (!requireTorrentsEnabled()) return
        val existing = torrents.value.firstOrNull { it.infoHash.equals(hit.infoHash, ignoreCase = true) }
        if (existing != null && (existing.isActive || existing.status == TorrentTaskStatus.PAUSED || existing.status == TorrentTaskStatus.COMPLETED)) {
            showMessage(
                when {
                    existing.status == TorrentTaskStatus.COMPLETED -> strings["vm.torrent.search.in_library"]
                    existing.isActive -> strings["vm.torrent.search.downloading"]
                    else -> strings["vm.torrent.search.paused"]
                },
            )
            return
        }
        val magnet = hit.magnetUri?.takeIf { TorrentUtils.isValidMagnet(it) }
        if (magnet == null && hit.torrentUrl.isNullOrBlank()) {
            showMessage(strings["vm.torrent.search.no_link"])
            return
        }
        viewModelScope.launch {
            try {
                if (magnet != null) {
                    val preview = TorrentPreview(
                        sourceKind = TorrentSourceKind.MAGNET,
                        name = hit.title.take(160),
                        infoHash = hit.infoHash.lowercase(),
                        magnetUri = magnet,
                        sourceUri = magnet,
                        suggestedOrigin = hit.providerName,
                        sourcePageUrl = hit.sourceUrl,
                    )
                    container.torrents.addTorrent(
                        preview = preview,
                        originLabel = hit.providerName,
                        sourcePageUrl = hit.sourceUrl,
                    )
                    showMessage(strings.format("vm.torrent.search.started_quality", hit.quality.localizedLabel(strings)))
                } else {
                    val torrentUrl = hit.torrentUrl.orEmpty()
                    val bytes = withContext(Dispatchers.IO) { fetchTorrentUrl(torrentUrl).bytes }
                    val inspected = container.torrents.inspect(bytes).copy(
                        sourceKind = TorrentSourceKind.TORRENT_URL,
                        sourceUri = torrentUrl,
                        suggestedOrigin = hit.providerName,
                        sourcePageUrl = hit.sourceUrl,
                    )
                    val selection = TorrentUtils.defaultSelection(inspected.files)
                    if (selection.isEmpty()) {
                        showMessage(strings["vm.torrent.search.no_audio"])
                        return@launch
                    }
                    container.torrents.addTorrent(
                        preview = inspected,
                        torrentBytes = bytes,
                        selectedFileIndices = selection,
                        originLabel = hit.providerName,
                        sourcePageUrl = hit.sourceUrl,
                        sourceKindOverride = TorrentSourceKind.TORRENT_URL,
                    )
                    showMessage(strings.format("vm.torrent.search.started_quality", hit.quality.localizedLabel(strings)))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                showMessage(error.message?.takeIf { it.isNotBlank() } ?: strings["vm.torrent.start_failed"])
            }
        }
    }

    fun pauseTorrentTask(taskId: String) {
        viewModelScope.launch {
            runCatching { container.torrents.pauseTask(taskId) }
                .onFailure { showMessage(it.message?.takeIf { msg -> msg.isNotBlank() } ?: strings["vm.torrent.pause_failed"]) }
        }
    }

    fun resumeTorrentTask(taskId: String) {
        viewModelScope.launch {
            runCatching { container.torrents.resumeTask(taskId) }
                .onFailure { showMessage(it.message?.takeIf { msg -> msg.isNotBlank() } ?: strings["vm.torrent.resume_failed"]) }
        }
    }

    fun retryTorrentTask(taskId: String) {
        viewModelScope.launch {
            runCatching { container.torrents.retryTask(taskId) }
                .onFailure { showMessage(it.message?.takeIf { msg -> msg.isNotBlank() } ?: strings["vm.torrent.retry_failed"]) }
        }
    }

    fun cancelTorrentTask(taskId: String) = container.torrents.cancelTask(taskId)
    fun removeTorrentTask(taskId: String) = container.torrents.removeTask(taskId)
    fun clearFinishedTorrentTasks() = container.torrents.clearFinishedTasks()

    /** Torrent-only bulk controls used by the Torrent downloads sheet. */
    fun pauseAllTorrents() {
        viewModelScope.launch {
            val count = runCatching { container.torrents.pauseAllActive() }.getOrElse { error ->
                showMessage(error.message?.takeIf { it.isNotBlank() } ?: strings["vm.torrent.pause_all_failed"])
                return@launch
            }
            showMessage(
                if (count > 0) {
                    strings.plural(count, "vm.torrent.paused.one", "vm.torrent.paused.many")
                } else {
                    strings["vm.torrent.pause_none"]
                },
            )
        }
    }

    fun resumeAllTorrents() {
        viewModelScope.launch {
            val count = runCatching { container.torrents.resumeAllPaused() }.getOrElse { error ->
                showMessage(error.message?.takeIf { it.isNotBlank() } ?: strings["vm.torrent.resume_all_failed"])
                return@launch
            }
            when {
                count > 0 -> showMessage(
                    strings.plural(count, "vm.torrent.resumed.one", "vm.torrent.resumed.many"),
                )
                torrents.value.any { it.status == TorrentTaskStatus.PAUSED } ->
                    showMessage(strings["vm.torrent.resume_wifi"])
                else -> showMessage(strings["vm.torrent.resume_none"])
            }
        }
    }

    fun stopAllTorrents() {
        viewModelScope.launch {
            val count = runCatching { container.torrents.stopAllActive(includePaused = true) }.getOrElse { error ->
                showMessage(error.message?.takeIf { it.isNotBlank() } ?: strings["vm.torrent.stop_all_failed"])
                return@launch
            }
            showMessage(
                if (count > 0) {
                    strings.plural(count, "vm.torrent.stopped.one", "vm.torrent.stopped.many")
                } else {
                    strings["vm.torrent.stop_none"]
                },
            )
        }
    }

    fun setTorrentFiles(taskId: String, selectedFileIndices: Set<Int>) {
        viewModelScope.launch {
            runCatching { container.torrents.setSelectedFiles(taskId, selectedFileIndices) }
                .onFailure { showMessage(it.message?.takeIf { msg -> msg.isNotBlank() } ?: strings["vm.torrent.files_failed"]) }
        }
    }

    private fun readTorrentDocument(uri: Uri): Pair<ByteArray, String?> {
        val resolver = container.appContext.contentResolver
        val name = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
        val stream = resolver.openInputStream(uri) ?: throw IOException(strings["vm.torrent.file_open_failed"])
        val bytes = stream.use { readLimitedBytes(it, MAX_TORRENT_BYTES) }
        return bytes to name
    }

    private fun fetchTorrentUrl(rawUrl: String): TorrentDownloadData {
        val httpUrl = rawUrl.trim().toHttpUrlOrNull()
            ?: throw IllegalArgumentException(strings["vm.torrent.url_invalid"])
        if (!httpUrl.isHttps) throw IllegalArgumentException(strings["vm.torrent.url_https_only"])
        if (isPrivateHost(httpUrl.host)) throw IllegalArgumentException(strings["vm.url.private_host"])
        if (!httpUrl.username.isEmpty() || !httpUrl.password.isEmpty()) {
            throw IllegalArgumentException(strings["vm.url.credentials"])
        }
        val cleanUrl = httpUrl.newBuilder().fragment(null).build().toString()
        val request = Request.Builder()
            .url(cleanUrl)
            .header("User-Agent", "Muify/0.1 (Android; local music player)")
            .header("Accept", "application/x-bittorrent,application/octet-stream,*/*")
            .build()
        container.httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException(strings.format("vm.torrent.fetch_http", response.code))
            }
            val type = response.header("Content-Type").orEmpty().lowercase()
            if (type.contains("text/html")) {
                throw IOException(strings["vm.torrent.fetch_html"])
            }
            val body = response.body ?: throw IOException(strings["vm.torrent.fetch_empty"])
            if (body.contentLength() > MAX_TORRENT_BYTES) {
                throw IllegalArgumentException(strings.format("vm.torrent.too_large", MAX_TORRENT_BYTES / (1024 * 1024)))
            }
            val bytes = body.byteStream().use { readLimitedBytes(it, MAX_TORRENT_BYTES) }
            val host = httpUrl.host.lowercase()
            val origin = if (host == "archive.org" || host.endsWith(".archive.org")) {
                strings["vm.source.archive"]
            } else {
                strings["vm.torrent.origin.link"]
            }
            return TorrentDownloadData(bytes, cleanUrl, host, origin)
        }
    }

    private fun readLimitedBytes(input: java.io.InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) {
                throw IllegalArgumentException(strings.format("vm.torrent.too_large", MAX_TORRENT_BYTES / (1024 * 1024)))
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun friendlyTorrentPreviewError(error: Throwable): String = when (error) {
        is IllegalArgumentException, is IOException ->
            error.message?.takeIf { it.isNotBlank() } ?: strings["vm.torrent.unreadable"]
        else ->
            error.message?.takeIf { it.isNotBlank() } ?: strings["vm.torrent.unreadable_retry"]
    }

    private data class TorrentDownloadData(
        val bytes: ByteArray,
        val cleanUrl: String,
        val host: String,
        val suggestedOrigin: String,
    )

    // ---------------------------------------------------------------------------------------------
    // Imports
    // ---------------------------------------------------------------------------------------------

    fun importBackupDocuments(uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (_importing.value) {
            showMessage(strings["vm.import.running"])
            return
        }
        viewModelScope.launch {
            _importing.value = true
            val idsBefore = library.value.tracks.mapTo(HashSet()) { it.id }
            val tracksBefore = library.value.tracks.associateBy { it.id }
            runCatching { container.repository.importDocuments(uris) }
                .onSuccess { summary ->
                    showMessage(importSummaryText(summary))
                    val newTracks = library.value.tracks.filter { it.id !in idsBefore }
                    val restoredTracks = if (summary.tracksUpdated > 0) {
                        library.value.tracks.filter { track -> tracksBefore[track.id] != track }
                    } else {
                        newTracks
                    }
                    autoEnrichTracks(newTracks.map { it.id })
                    val addedArtists = restoredTracks
                        .flatMap { it.artists }
                        .map { it.name }
                        .distinct()
                    if (addedArtists.isNotEmpty()) container.cloudArchive.queueArtists(addedArtists)
                    if (summary.totalTracks > 0) container.cloudArchive.requestSyncAfterImport()
                }
                .onFailure { error ->
                    val message = when (error) {
                        is ImportException -> error.message
                        else -> strings["vm.import.unsupported"]
                    }
                    showMessage(message ?: strings["vm.import.failed"])
                }
            _importing.value = false
        }
    }

    fun importAudioFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (_importing.value) {
            showMessage(strings["vm.import.running"])
            return
        }
        viewModelScope.launch {
            _importing.value = true
            runCatching { container.localImporter.importUris(uris) }
                .onSuccess { result ->
                    autoEnrichTracks(result.tracks.map { it.id })
                    if (result.importedCount > 0) {
                        val addedArtists = result.tracks
                            .flatMap { it.artists }
                            .map { it.name }
                            .distinct()
                        if (addedArtists.isNotEmpty()) container.cloudArchive.queueArtists(addedArtists)
                    }
                    when {
                        result.importedCount > 0 && result.failedCount == 0 ->
                            showMessage(
                                strings.plural(
                                    result.importedCount,
                                    "vm.import.added.one",
                                    "vm.import.added.many",
                                ),
                            )
                        result.importedCount > 0 && result.failedCount > 0 ->
                            showMessage(
                                strings.format(
                                    if (result.failedCount == 1) "vm.import.partial.one" else "vm.import.partial.many",
                                    result.importedCount,
                                    result.failedCount,
                                ),
                            )
                        else -> showMessage(strings["vm.import.audio_failed"])
                    }
                }
                .onFailure { error ->
                    showMessage(error.message ?: strings["vm.import.files_failed"])
                }
            _importing.value = false
        }
    }

    /**
     * Automatic metadata enrichment is scoped to the tracks actually imported, respects the
     * auto-enrich setting, and is capped so a large CSV/backup import cannot launch thousands
     * of paced provider requests in the background. "Enrich missing metadata" in Settings
     * remains the explicit full-library path.
     */
    private fun autoEnrichTracks(trackIds: Collection<String>) {
        if (!library.value.settings.autoEnrichOnImport) return
        val unique = trackIds.filter { it.isNotBlank() }.distinct()
        if (unique.isEmpty()) return
        val batch = unique.take(MAX_AUTO_ENRICH_TRACKS)
        // Track-only (like the former Request.Missing auto path): avoid also fanning out to every
        // related album/artist provider for a small import.
        container.enricher.enrichTracks(batch, includeRelated = false)
        if (unique.size > batch.size) {
            Log.i(
                "MuifyViewModel",
                "Auto-enrichment limited to ${batch.size}/${unique.size} imported tracks; " +
                    "use Enrich missing metadata to continue",
            )
        }
    }

    private fun importSummaryText(summary: ImportSummary): String {
        if (summary.tracksAdded == 0 && summary.tracksUpdated == 0 && summary.playlistsAdded == 0 && summary.playlistsUpdated == 0) {
            return strings["vm.import.nothing_new"]
        }
        val parts = buildList {
            val newPlaylists = summary.playlistsAdded
            if (newPlaylists > 0) {
                add(strings.plural(newPlaylists, "common.count.playlist.one", "common.count.playlist.many"))
            }
            val newTracks = summary.tracksAdded
            if (newTracks > 0) {
                add(strings.plural(newTracks, "common.count.track.one", "common.count.track.many"))
            }
            if (summary.playlistsUpdated > 0 && newPlaylists == 0) {
                add(
                    strings.plural(
                        summary.playlistsUpdated,
                        "vm.import.summary.playlists_updated.one",
                        "vm.import.summary.playlists_updated.many",
                    ),
                )
            }
        }
        return if (parts.isEmpty()) {
            strings["vm.import.summary.complete"]
        } else {
            strings.format("vm.import.summary.imported", parts.joinToString(strings["vm.import.summary.join"]))
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Settings & storage
    // ---------------------------------------------------------------------------------------------

    fun updateSettings(transform: (com.muify.app.model.Settings) -> com.muify.app.model.Settings) {
        container.repository.updateSettings(transform)
    }

    suspend fun storageSummary(): StorageSummary = withContext(Dispatchers.IO) {
        val data = library.value
        val audioBytes = container.repository.audioDir().listFiles()?.sumOf { it.length() } ?: 0L
        val coverBytes = container.repository.coversDir().listFiles()?.sumOf { it.length() } ?: 0L
        StorageSummary(
            audioBytes = audioBytes,
            coverBytes = coverBytes,
            downloadedTracks = data.tracks.count { hasLocalAudio(it) },
            totalTracks = data.tracks.size,
        )
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = MuifyViewModel(container) as T
    }

    companion object {
        private const val MAX_PINS = 4
        private const val MAX_TORRENT_BYTES = 5 * 1024 * 1024
        private const val MAX_AUTO_ENRICH_TRACKS = 25
        private const val UPDATE_REFRESH_INTERVAL_MS = 60L * 60L * 1000L
    }
}
