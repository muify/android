package com.muify.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.muify.app.MuifyApplication
import com.muify.app.i18n.LocalAppLanguage
import com.muify.app.i18n.LocalStrings
import com.muify.app.i18n.layoutDirectionFor
import com.muify.app.i18n.stringsFor
import com.muify.app.ui.components.LocalAnimationsEnabled
import com.muify.app.ui.components.MuifyBrandMark
import com.muify.app.ui.components.MuifySnackbarHost
import com.muify.app.ui.components.UpdatePrompt
import com.muify.app.ui.navigation.AccountRoute
import com.muify.app.ui.navigation.AlbumRoute
import com.muify.app.ui.navigation.ArchiveRoute
import com.muify.app.ui.navigation.ArtistCollectionRoute
import com.muify.app.ui.navigation.ArtistRoute
import com.muify.app.ui.navigation.DownloadsRoute
import com.muify.app.ui.navigation.HomeRoute
import com.muify.app.ui.navigation.LibraryRoute
import com.muify.app.ui.navigation.PlaylistRoute
import com.muify.app.ui.navigation.SearchRoute
import com.muify.app.ui.navigation.SETTINGS_SECTION_UPDATES
import com.muify.app.ui.navigation.SettingsRoute
import com.muify.app.ui.navigation.SourcesRoute
import com.muify.app.ui.screens.detail.AlbumScreen
import com.muify.app.ui.screens.detail.ArchiveScreen
import com.muify.app.ui.screens.detail.ArtistCollectionScreen
import com.muify.app.ui.screens.detail.ArtistScreen
import com.muify.app.ui.screens.detail.PlaylistScreen
import com.muify.app.ui.screens.home.HomeScreen
import com.muify.app.ui.screens.library.LibraryScreen
import com.muify.app.ui.screens.player.LyricsOverlay
import com.muify.app.ui.screens.player.MiniPlayer
import com.muify.app.ui.screens.player.NowPlayingScreen
import com.muify.app.ui.screens.player.QueueOverlay
import com.muify.app.ui.screens.search.SearchScreen
import com.muify.app.ui.screens.settings.AccountScreen
import com.muify.app.ui.screens.settings.DownloadsScreen
import com.muify.app.ui.screens.settings.SettingsScreen
import com.muify.app.ui.screens.settings.SourcesScreen
import com.muify.app.ui.sheets.AddMusicSheet
import com.muify.app.ui.sheets.AddToPlaylistSheet
import com.muify.app.ui.sheets.ConfirmDialog
import com.muify.app.ui.sheets.CreatePlaylistSheet
import com.muify.app.ui.sheets.DirectUrlSheet
import com.muify.app.ui.sheets.EditPlaylistSheet
import com.muify.app.ui.sheets.EntityMenuSheet
import com.muify.app.ui.sheets.FolderSyncSheet
import com.muify.app.ui.sheets.LegalSourceSheet
import com.muify.app.ui.sheets.ProfileSheet
import com.muify.app.ui.sheets.TorrentSheet
import com.muify.app.ui.sheets.TrackMenuSheet
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyTheme
import com.muify.app.ui.theme.MuifySpacing
import com.muify.app.ui.theme.MuifyType
import com.muify.app.update.UpdatePromptPolicy
import kotlinx.coroutines.launch

private enum class RootTab(val labelKey: String, val selectedIcon: ImageVector, val icon: ImageVector) {
    Home("nav.home", Icons.Rounded.Home, Icons.Outlined.Home),
    Search("nav.search", Icons.Rounded.Search, Icons.Outlined.Search),
    Library("nav.library", Icons.Rounded.LibraryMusic, Icons.Outlined.LibraryMusic),
}

@Composable
fun MuifyApp() {
    val context = LocalContext.current
    val app = context.applicationContext as MuifyApplication
    val vm: MuifyViewModel = viewModel(factory = MuifyViewModel.Factory(app.container))
    val overlays = remember { OverlayController() }
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val ready by vm.ready.collectAsStateWithLifecycle()
    val player by vm.player.collectAsStateWithLifecycle()
    val currentTrack by vm.currentTrack.collectAsStateWithLifecycle()
    val language by vm.language.collectAsStateWithLifecycle()
    val torrentsEnabled by vm.torrentsEnabled.collectAsStateWithLifecycle()
    val activeTransfers by vm.activeTransfers.collectAsStateWithLifecycle()
    val nowPlayingOpen by vm.nowPlayingOpen.collectAsStateWithLifecycle()
    val queueOpen by vm.queueOpen.collectAsStateWithLifecycle()
    val lyricsOpen by vm.lyricsOpen.collectAsStateWithLifecycle()
    val update by vm.updateState.collectAsStateWithLifecycle()

    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    val isHomeTab = destination?.hasRoute<HomeRoute>() == true
    val isSearchTab = destination?.hasRoute<SearchRoute>() == true
    val isLibraryTab = destination?.hasRoute<LibraryRoute>() == true
    val isRootTab = isHomeTab || isSearchTab || isLibraryTab
    val isDetailTab = destination?.hasRoute<PlaylistRoute>() == true ||
        destination?.hasRoute<AlbumRoute>() == true ||
        destination?.hasRoute<ArtistRoute>() == true ||
        destination?.hasRoute<ArtistCollectionRoute>() == true ||
        destination?.hasRoute<ArchiveRoute>() == true
    val currentTab = when {
        isSearchTab -> RootTab.Search
        isLibraryTab -> RootTab.Library
        else -> RootTab.Home
    }

    val density = LocalDensity.current
    // derivedStateOf: the root only recomposes when the keyboard shows/hides, not on every frame
    // of the IME inset animation.
    val imeInsets = WindowInsets.ime
    val imeVisible by remember(imeInsets, density) { derivedStateOf { imeInsets.getBottom(density) > 0 } }
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // Bottom navigation stays visible on album / playlist / artist / release detail screens.
    val showBottomBar = (isRootTab || isDetailTab) && !imeVisible
    val showMini = player.active && currentTrack != null && !nowPlayingOpen
    val overlayOpen = nowPlayingOpen || queueOpen || lyricsOpen
    val isSettingsDestination = destination?.hasRoute<SettingsRoute>() == true
    val availableUpdate = update.available
    val showUpdatePrompt = ready &&
        !overlayOpen &&
        !imeVisible &&
        !isSettingsDestination &&
        UpdatePromptPolicy.shouldShowPrompt(availableUpdate?.version, update.dismissedVersion)

    // File pickers ---------------------------------------------------------------
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.importAudioFiles(uris)
    }
    val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.importBackupDocuments(uris)
    }
    val torrentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.previewTorrentUri(uri)
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.addSyncedFolder(uri)
    }

    // Notification permission (requested lazily on first playback/download) ------
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var askedNotifications by remember { mutableStateOf(false) }
    LaunchedEffect(player.isPlaying, activeTransfers) {
        if (!askedNotifications && (player.isPlaying || activeTransfers) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            askedNotifications = true
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (!granted) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Persist playback position when the app leaves the foreground, and gate automatic sync,
    // notification polling and playback UI ticks to the foreground lifecycle.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> vm.onAppForeground()
                Lifecycle.Event.ON_STOP -> vm.onAppBackground()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            vm.onAppForeground()
        }
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Snackbar events ------------------------------------------------------------
    LaunchedEffect(Unit) {
        vm.events.collect { event ->
            when (event) {
                is UiEvent.Snackbar -> {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    val result = snackbarHostState.showSnackbar(
                        message = event.message,
                        actionLabel = event.actionLabel,
                        withDismissAction = false,
                        duration = if (event.actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short,
                    )
                    if (result == SnackbarResult.ActionPerformed) event.action?.invoke()
                }
            }
        }
    }

    // Navigation helpers ---------------------------------------------------------
    fun navigateRoot(route: Any) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun openSearchFor(query: String?) {
        if (!query.isNullOrBlank()) overlays.searchPrefill = query
        navigateRoot(SearchRoute)
    }

    fun navigateArchive(identifier: String) {
        navController.navigate(ArchiveRoute(identifier))
    }

    fun openSource(contextId: String) {
        vm.closeNowPlaying()
        when {
            contextId == "liked" -> navController.navigate(PlaylistRoute("liked-songs"))
            contextId.startsWith("playlist:") -> navController.navigate(PlaylistRoute(contextId.removePrefix("playlist:")))
            contextId.startsWith("album:") -> navController.navigate(AlbumRoute(contextId.removePrefix("album:")))
            contextId.startsWith("artist:") -> navController.navigate(ArtistRoute(contextId.removePrefix("artist:")))
            contextId.startsWith("archive:") -> navController.navigate(ArchiveRoute(contextId.removePrefix("archive:")))
            contextId == "search" -> navigateRoot(SearchRoute)
            contextId == "downloaded" -> navigateRoot(LibraryRoute)
            else -> Unit
        }
    }

    BackHandler(enabled = nowPlayingOpen) {
        when {
            lyricsOpen -> vm.closeLyrics()
            queueOpen -> vm.closeQueue()
            else -> vm.closeNowPlaying()
        }
    }
    BackHandler(enabled = isRootTab && !isHomeTab && !imeVisible && !nowPlayingOpen) {
        navigateRoot(HomeRoute)
    }

    val strings = remember(language) { stringsFor(language) }
    val layoutDirection = layoutDirectionFor(language)
    MuifyTheme(language) {
    CompositionLocalProvider(
        LocalStrings provides strings,
        LocalAppLanguage provides language,
        LocalLayoutDirection provides layoutDirection,
        LocalOverlays provides overlays,
        LocalOpenSearch provides { query ->
            vm.closeNowPlaying()
            vm.closeQueue()
            vm.closeLyrics()
            openSearchFor(query)
        },
        LocalTrackQueue provides vm::addToQueue,
    ) {
        Box(Modifier.fillMaxSize().background(MuifyColors.Base)) {
            val nowPlayingVisibility = remember { MutableTransitionState(false) }
                .apply { targetState = nowPlayingOpen }
            val queueVisibility = remember { MutableTransitionState(false) }
                .apply { targetState = queueOpen }
            val lyricsVisibility = remember { MutableTransitionState(false) }
                .apply { targetState = lyricsOpen }
            // HWUI does not cull occluded full-screen layers. Setting alpha = 0 on settled covered
            // layers skips GPU rendering of hidden lists, gradients, and 24dp album-art shadows.
            val mainContentCovered = nowPlayingVisibility.currentState && nowPlayingVisibility.isIdle
            val nowPlayingCovered = (queueVisibility.currentState && queueVisibility.isIdle) ||
                (lyricsVisibility.currentState && lyricsVisibility.isIdle)

            CompositionLocalProvider(LocalAnimationsEnabled provides !mainContentCovered) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .imePadding()
                        .graphicsLayer { alpha = if (mainContentCovered) 0f else 1f },
                ) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (!ready) {
                        SplashScreen()
                    } else {
                        NavHost(
                            navController = navController,
                            startDestination = HomeRoute,
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            composable<HomeRoute> {
                                HomeScreen(
                                    vm = vm,
                                    onOpenPlaylist = { navController.navigate(PlaylistRoute(it)) },
                                    onOpenAlbum = { navController.navigate(AlbumRoute(it)) },
                                    onOpenArtist = { navController.navigate(ArtistRoute(it)) },
                                    onOpenArchive = ::navigateArchive,
                                    onOpenSearch = { openSearchFor(it) },
                                )
                            }
                            composable<SearchRoute> {
                                SearchScreen(
                                    vm = vm,
                                    onOpenPlaylist = { navController.navigate(PlaylistRoute(it)) },
                                    onOpenAlbum = { navController.navigate(AlbumRoute(it)) },
                                    onOpenArtist = { navController.navigate(ArtistRoute(it)) },
                                    onOpenArchive = ::navigateArchive,
                                )
                            }
                            composable<LibraryRoute> {
                                LibraryScreen(
                                    vm = vm,
                                    onOpenPlaylist = { navController.navigate(PlaylistRoute(it)) },
                                    onOpenAlbum = { navController.navigate(AlbumRoute(it)) },
                                    onOpenArtist = { navController.navigate(ArtistRoute(it)) },
                                    onOpenSearch = { openSearchFor(null) },
                                )
                            }
                            composable<PlaylistRoute> { entry ->
                                PlaylistScreen(
                                    vm = vm,
                                    playlistId = entry.toRoute<PlaylistRoute>().playlistId,
                                    onBack = { navController.popBackStack() },
                                    onOpenAlbum = { navController.navigate(AlbumRoute(it)) },
                                    onOpenArtist = { navController.navigate(ArtistRoute(it)) },
                                    onOpenSearch = { openSearchFor(null) },
                                )
                            }
                            composable<AlbumRoute> { entry ->
                                AlbumScreen(
                                    vm = vm,
                                    albumId = entry.toRoute<AlbumRoute>().albumId,
                                    onBack = { navController.popBackStack() },
                                    onOpenArtist = { navController.navigate(ArtistRoute(it)) },
                                    onOpenAlbum = { navController.navigate(AlbumRoute(it)) },
                                )
                            }
                            composable<ArtistRoute> { entry ->
                                val artistId = entry.toRoute<ArtistRoute>().artistId
                                ArtistScreen(
                                    vm = vm,
                                    artistId = artistId,
                                    onBack = { navController.popBackStack() },
                                    onOpenAlbum = { navController.navigate(AlbumRoute(it)) },
                                    onOpenPlaylist = { navController.navigate(PlaylistRoute(it)) },
                                    onOpenSearch = { query -> openSearchFor(query) },
                                    onOpenCollection = { kind ->
                                        navController.navigate(ArtistCollectionRoute(artistId, kind))
                                    },
                                )
                            }
                            composable<ArtistCollectionRoute> { entry ->
                                val route = entry.toRoute<ArtistCollectionRoute>()
                                ArtistCollectionScreen(
                                    vm = vm,
                                    artistId = route.artistId,
                                    kind = route.kind,
                                    onBack = { navController.popBackStack() },
                                )
                            }
                            composable<ArchiveRoute> { entry ->
                                ArchiveScreen(
                                    vm = vm,
                                    identifier = entry.toRoute<ArchiveRoute>().identifier,
                                    onBack = { navController.popBackStack() },
                                )
                            }
                            composable<SettingsRoute> { entry ->
                                SettingsScreen(
                                    vm = vm,
                                    section = entry.toRoute<SettingsRoute>().section,
                                    onBack = { navController.popBackStack() },
                                    onOpenDownloads = { navController.navigate(DownloadsRoute) },
                                    onOpenSources = { navController.navigate(SourcesRoute) },
                                    onOpenAccount = { navController.navigate(AccountRoute) },
                                )
                            }
                            composable<AccountRoute> {
                                AccountScreen(
                                    vm = vm,
                                    onBack = { navController.popBackStack() },
                                )
                            }
                            composable<DownloadsRoute> {
                                DownloadsScreen(
                                    vm = vm,
                                    onBack = { navController.popBackStack() },
                                    onOpenSearch = { openSearchFor(null) },
                                )
                            }
                            composable<SourcesRoute> {
                                SourcesScreen(
                                    vm = vm,
                                    onBack = { navController.popBackStack() },
                                    onOpenDownloads = { navController.navigate(DownloadsRoute) },
                                    onOpenSearch = { openSearchFor(null) },
                                    onOpenAccount = { navController.navigate(AccountRoute) },
                                )
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = showMini,
                    enter = slideInVertically { it } + fadeIn(),
                    exit = slideOutVertically { it } + fadeOut(),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .then(if (!showBottomBar) Modifier.navigationBarsPadding() else Modifier)
                            .padding(horizontal = 8.dp, vertical = if (showBottomBar) 4.dp else 8.dp),
                    ) {
                        MiniPlayer(
                            state = player,
                            currentTrack = currentTrack,
                            positionState = vm.playbackPosition,
                            onTogglePlay = vm::togglePlayPause,
                            onExpand = vm::openNowPlaying,
                            onDismiss = vm::stopAndDismissPlayer,
                            onSkipNext = vm::skipNext,
                            onSkipPrevious = vm::skipPrevious,
                        )
                    }
                }

                if (showBottomBar) {
                    MuifyBottomBar(
                        current = currentTab,
                        onSelect = { tab ->
                            when (tab) {
                                RootTab.Home -> navigateRoot(HomeRoute)
                                RootTab.Search -> navigateRoot(SearchRoute)
                                RootTab.Library -> navigateRoot(LibraryRoute)
                            }
                        },
                    )
                }
            }
            }

            // Full-screen overlays sit above the content and bottom chrome.
            AnimatedVisibility(
                visibleState = nowPlayingVisibility,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
                modifier = Modifier.fillMaxSize(),
            ) {
                NowPlayingScreen(
                    vm = vm,
                    onCollapse = vm::closeNowPlaying,
                    onOpenSource = ::openSource,
                    isCovered = nowPlayingCovered,
                )
            }
            AnimatedVisibility(
                visibleState = queueVisibility,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
                modifier = Modifier.fillMaxSize(),
            ) {
                QueueOverlay(vm = vm, onClose = vm::closeQueue)
            }
            AnimatedVisibility(
                visibleState = lyricsVisibility,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
                modifier = Modifier.fillMaxSize(),
            ) {
                LyricsOverlay(vm = vm, onClose = vm::closeLyrics)
            }

            // Update prompt and snackbar above chrome/overlays. Both use the same bottom offset;
            // the prompt stacks above the snackbar host so they can coexist without overlap.
            val snackBottom = when {
                overlayOpen -> 16.dp + navBarBottom
                showBottomBar -> 56.dp + navBarBottom + if (showMini) 64.dp else 0.dp
                showMini -> 64.dp + navBarBottom
                else -> 16.dp + navBarBottom
            }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(bottom = snackBottom),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AnimatedVisibility(
                    visible = showUpdatePrompt,
                    enter = slideInVertically(
                        animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing),
                    ) { it } + fadeIn(animationSpec = tween(durationMillis = 220)),
                    exit = slideOutVertically(
                        animationSpec = tween(durationMillis = 220, easing = FastOutLinearInEasing),
                    ) { it } + fadeOut(animationSpec = tween(durationMillis = 160)),
                ) {
                    val version = availableUpdate?.version
                    if (version != null) {
                        val navigationGuard = remember(version) { BooleanArray(1) }
                        UpdatePrompt(
                            version = version,
                            onUpdate = {
                                if (navigationGuard[0]) return@UpdatePrompt
                                navigationGuard[0] = true
                                vm.dismissUpdatePrompt(version)
                                navController.navigate(SettingsRoute(section = SETTINGS_SECTION_UPDATES)) {
                                    launchSingleTop = true
                                }
                            },
                            onDismiss = { vm.dismissUpdatePrompt(version) },
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }
                }
                MuifySnackbarHost(hostState = snackbarHostState)
            }

            // Sheets & dialogs -----------------------------------------------------
            overlays.trackMenu?.let { target ->
                TrackMenuSheet(
                    target = target,
                    vm = vm,
                    onDismiss = { overlays.trackMenu = null },
                    onOpenAlbum = { albumId ->
                        overlays.trackMenu = null
                        // Opened from Now Playing's 3-dot menu: close the full-screen player
                        // first so the album screen is actually visible.
                        vm.closeNowPlaying()
                        navController.navigate(AlbumRoute(albumId))
                    },
                    onOpenArtist = { artistId ->
                        overlays.trackMenu = null
                        vm.closeNowPlaying()
                        navController.navigate(ArtistRoute(artistId))
                    },
                    onOpenInPlaylist = { playlistId ->
                        overlays.trackMenu = null
                        vm.closeNowPlaying()
                        navController.navigate(PlaylistRoute(playlistId))
                    },
                    onSearchArchive = { query ->
                        overlays.trackMenu = null
                        openSearchFor(query)
                    },
                    onImportFiles = {
                        overlays.trackMenu = null
                        audioPicker.launch(arrayOf("audio/*"))
                    },
                )
            }
            overlays.addToPlaylistTrackId?.let { trackId ->
                AddToPlaylistSheet(
                    trackId = trackId,
                    vm = vm,
                    onDismiss = { overlays.addToPlaylistTrackId = null },
                    onCreateNew = { seed ->
                        overlays.addToPlaylistTrackId = null
                        overlays.openCreatePlaylist(seed)
                    },
                )
            }
            if (overlays.createPlaylistOpen) {
                CreatePlaylistSheet(
                    seedTrackId = overlays.createPlaylistSeedTrackId,
                    vm = vm,
                    onDismiss = {
                        overlays.createPlaylistOpen = false
                        overlays.createPlaylistSeedTrackId = null
                    },
                    onCreated = { id ->
                        overlays.createPlaylistOpen = false
                        overlays.createPlaylistSeedTrackId = null
                        navController.navigate(PlaylistRoute(id))
                    },
                )
            }
            overlays.editPlaylistId?.let { playlistId ->
                EditPlaylistSheet(
                    playlistId = playlistId,
                    vm = vm,
                    onDismiss = { overlays.editPlaylistId = null },
                )
            }
            overlays.playlistMenu?.let { playlistId ->
                EntityMenuSheet(
                    playlistId = playlistId,
                    vm = vm,
                    onDismiss = { overlays.playlistMenu = null },
                    onOpenEdit = {
                        overlays.playlistMenu = null
                        overlays.editPlaylistId = playlistId
                    },
                )
            }
            if (overlays.profileOpen) {
                ProfileSheet(
                    vm = vm,
                    onDismiss = { overlays.profileOpen = false },
                    onOpenSettings = {
                        overlays.profileOpen = false
                        navController.navigate(SettingsRoute())
                    },
                    onOpenDownloads = {
                        overlays.profileOpen = false
                        navController.navigate(DownloadsRoute)
                    },
                    onOpenSources = {
                        overlays.profileOpen = false
                        navController.navigate(SourcesRoute)
                    },
                    onOpenAccount = {
                        overlays.profileOpen = false
                        navController.navigate(AccountRoute)
                    },
                )
            }
            if (overlays.addMusicOpen) {
                AddMusicSheet(
                    vm = vm,
                    onDismiss = { overlays.addMusicOpen = false },
                    onImportFiles = {
                        overlays.addMusicOpen = false
                        audioPicker.launch(arrayOf("audio/*"))
                    },
                    onImportBackup = {
                        overlays.addMusicOpen = false
                        backupPicker.launch(arrayOf("*/*"))
                    },
                    onAddUrl = { overlays.openDirectUrl() },
                    onSearchArchive = {
                        overlays.addMusicOpen = false
                        openSearchFor(null)
                    },
                    torrentsEnabled = torrentsEnabled,
                    onAddTorrent = {
                        overlays.addMusicOpen = false
                        overlays.openTorrents()
                    },
                    onSyncFolders = {
                        overlays.addMusicOpen = false
                        overlays.openFolderSync()
                    },
                )
            }
            if (overlays.folderSyncOpen) {
                FolderSyncSheet(
                    vm = vm,
                    onDismiss = { overlays.folderSyncOpen = false },
                    onPickFolder = { folderPicker.launch(null) },
                )
            }
            if (overlays.directUrlOpen) {
                DirectUrlSheet(
                    vm = vm,
                    onDismiss = {
                        overlays.directUrlOpen = false
                        overlays.directUrlAttachTrackId = null
                    },
                )
            }
            overlays.findSourceTrackId?.let { trackId ->
                LegalSourceSheet(
                    trackId = trackId,
                    vm = vm,
                    onDismiss = {
                        overlays.findSourceTrackId = null
                        vm.clearLegalSourceSearch()
                    },
                )
            }
            if (overlays.torrentsOpen) {
                TorrentSheet(
                    vm = vm,
                    initialQuery = overlays.torrentsPrefillQuery,
                    onDismiss = {
                        overlays.torrentsOpen = false
                        overlays.torrentsPrefillQuery = null
                    },
                    onPickTorrentFile = {
                        torrentPicker.launch(arrayOf("application/x-bittorrent", "application/octet-stream", "*/*"))
                    },
                )
            }
            overlays.confirmDialog?.let { state ->
                ConfirmDialog(
                    state = state,
                    onDismiss = { overlays.confirmDialog = null },
                )
            }
        }
    }
    }
}

@Composable
private fun SplashScreen() {
    Box(Modifier.fillMaxSize().background(MuifyColors.Base), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(
                Modifier.size(76.dp).clip(RoundedCornerShape(22.dp)).background(MuifyColors.Green),
                contentAlignment = Alignment.Center,
            ) {
                MuifyBrandMark(size = 42.dp)
            }
            Text("muify", style = MuifyType.Display.copy(fontSize = 34.sp, fontWeight = FontWeight.ExtraBold), color = MuifyColors.TextPrimary)
            Spacer(Modifier.height(4.dp))
            CircularProgressIndicator(color = MuifyColors.Green, strokeWidth = 2.5.dp, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun MuifyBottomBar(current: RootTab, onSelect: (RootTab) -> Unit) {
    val strings = LocalStrings.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MuifyColors.Black)
            .navigationBarsPadding()
            .height(MuifySpacing.bottomBar),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RootTab.entries.forEach { tab ->
            val selected = tab == current
            val tint = if (selected) MuifyColors.TextPrimary else MuifyColors.TextSecondary
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Tab,
                        onClick = { onSelect(tab) },
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                val label = strings[tab.labelKey]
                Icon(
                    imageVector = if (selected) tab.selectedIcon else tab.icon,
                    contentDescription = label,
                    tint = tint,
                    modifier = Modifier.size(25.dp),
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = label,
                    style = MuifyType.NavLabel.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
                    color = tint,
                    maxLines = 1,
                )
            }
        }
    }
}
