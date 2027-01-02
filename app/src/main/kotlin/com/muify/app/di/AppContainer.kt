package com.muify.app.di

import android.content.Context
import coil.Coil
import coil.ImageLoader
import com.muify.app.catalog.CatalogService
import com.muify.app.cloud.AccountClient
import com.muify.app.cloud.AccountDefaults
import com.muify.app.cloud.AccountManager
import com.muify.app.cloud.AndroidBrowserLauncher
import com.muify.app.cloud.AndroidSecureTokenStore
import com.muify.app.cloud.CloudArchiveClient
import com.muify.app.cloud.CloudArchiveManager
import com.muify.app.cloud.CloudTokenProvider
import com.muify.app.cloud.CloudUrls
import com.muify.app.cloud.LibraryCloudArchiveRepository
import com.muify.app.cloud.LibraryCloudAudioImporter
import com.muify.app.cloud.SecureTokenStore
import com.muify.app.data.LibraryRepository
import com.muify.app.data.LocalFileImporter
import com.muify.app.data.LyricsRepository
import com.muify.app.download.DownloadEngine
import com.muify.app.download.LegalSourceResolver
import com.muify.app.download.SmartDownloadManager
import com.muify.app.i18n.AppStrings
import com.muify.app.i18n.stringsFor
import com.muify.app.enrich.MuEnricher
import com.muify.app.playback.PlaybackEngine
import com.muify.app.provider.DeezerMetadataProvider
import com.muify.app.provider.ITunesMetadataProvider
import com.muify.app.provider.MuProviderRegistry
import com.muify.app.provider.MusicBrainzProvider
import com.muify.app.provider.TorrentProvider
import com.muify.app.provider.WikipediaProvider
import com.muify.app.source.InternetArchiveSource
import com.muify.app.sync.FolderSyncManager
import com.muify.app.telegram.TelegramBotClient
import com.muify.app.telegram.TelegramSyncManager
import com.muify.app.torrent.TorrentEngine
import com.muify.app.torrent.TorrentSearchAggregator
import com.muify.app.update.UpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Manual dependency graph shared by the whole app. One instance lives in [com.muify.app.MuifyApplication].
 */
class AppContainer(context: Context) {
    val appContext = context.applicationContext
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    /** Shares [httpClient]'s connection pool and dispatcher with streaming/prefetch audio. */
    val streamHttpClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    val secureTokenStore: SecureTokenStore = AndroidSecureTokenStore(appContext)
    val cloudTokens: CloudTokenProvider = CloudTokenProvider(secureTokenStore)
    val repository: LibraryRepository = LibraryRepository(
        context = appContext,
        scope = appScope,
        cloudTokens = cloudTokens,
    )
    private val stringsProvider: () -> AppStrings = {
        stringsFor(repository.data.value.settings.language)
    }
    val archive: InternetArchiveSource = InternetArchiveSource(httpClient)
    val torrentSearch: TorrentSearchAggregator = TorrentSearchAggregator(
        httpClient,
        stringsProvider = stringsProvider,
    )
    val legalSourceResolver: LegalSourceResolver = LegalSourceResolver(
        archive,
        stringsProvider = stringsProvider,
    )
    val downloads: DownloadEngine = DownloadEngine(
        appContext,
        repository,
        httpClient,
        appScope,
        stringsProvider = stringsProvider,
    )
    val playback: PlaybackEngine = PlaybackEngine(
        appContext,
        repository,
        appScope,
        stringsProvider = stringsProvider,
        streamHttpClient = streamHttpClient,
    )
    val localImporter: LocalFileImporter = LocalFileImporter(
        appContext,
        repository,
        stringsProvider = stringsProvider,
    )
    val torrents: TorrentEngine = TorrentEngine(
        appContext,
        repository,
        localImporter,
        appScope,
        stringsProvider = stringsProvider,
    )
    val folderSync: FolderSyncManager = FolderSyncManager(
        appContext,
        repository,
        localImporter,
        appScope,
        stringsProvider = stringsProvider,
    )
    val telegramSync: TelegramSyncManager = TelegramSyncManager(
        repository = repository,
        localImporter = localImporter,
        client = TelegramBotClient(httpClient),
        scope = appScope,
        stringsProvider = stringsProvider,
    )
    val cloudArchive: CloudArchiveManager = CloudArchiveManager(
        repository = LibraryCloudArchiveRepository(repository),
        localImporter = LibraryCloudAudioImporter(localImporter),
        client = CloudArchiveClient(httpClient),
        scope = appScope,
        tokens = cloudTokens,
        stringsProvider = stringsProvider,
    )
    val accountManager: AccountManager = AccountManager(
        client = AccountClient(httpClient),
        tokens = cloudTokens,
        scope = appScope,
        baseUrlProvider = { AccountDefaults.DEFAULT_BASE_URL },
        browser = AndroidBrowserLauncher(appContext),
        stringsProvider = stringsProvider,
    )
    val smartDownloads: SmartDownloadManager = SmartDownloadManager(
        repository = repository,
        legalResolver = legalSourceResolver,
        torrentSearch = torrentSearch,
        downloads = downloads,
        torrents = torrents,
        scope = appScope,
        cloudAudio = cloudArchive,
        stringsProvider = stringsProvider,
    )
    val lyrics: LyricsRepository = LyricsRepository(httpClient)
    val updates: UpdateManager = UpdateManager(
        appContext,
        httpClient,
        appScope,
        stringsProvider = stringsProvider,
    )

    /**
     * MuProvider registry. The metadata providers (MusicBrainz, Wikipedia, Deezer metadata,
     * iTunes metadata) are added here; the static catalog also lists planned/rejected sources.
     */
    val providerRegistry: MuProviderRegistry = MuProviderRegistry(
        archive = archive,
        metadataProviders = listOf(
            MusicBrainzProvider(httpClient),
            WikipediaProvider(httpClient),
            DeezerMetadataProvider(httpClient),
            ITunesMetadataProvider(httpClient),
        ),
        lyrics = lyrics,
        torrent = TorrentProvider(torrents),
    )
    val enricher: MuEnricher = MuEnricher(
        context = appContext,
        repository = repository,
        registry = providerRegistry,
        client = httpClient,
        scope = appScope,
        stringsProvider = stringsProvider,
    )
    val catalog: CatalogService = CatalogService(
        repository = repository,
        registry = providerRegistry,
        io = Dispatchers.IO,
    )

    init {
        repository.initialize()
        accountManager.onSessionChanged = { signedIn ->
            if (signedIn) {
                val configured = AccountDefaults.DEFAULT_BASE_URL
                if (CloudUrls.normalizeBaseUrl(configured) != null) {
                    cloudArchive.syncNow(trigger = "account")
                }
            }
        }
        runCatching {
            Coil.setImageLoader(
                ImageLoader.Builder(appContext)
                    .okHttpClient(httpClient)
                    .crossfade(180)
                    // Bound the bitmap cache with an absolute cap. A percentage of a largeHeap
                    // process (200-400 MB) could balloon to 50-100 MB and cause GC churn.
                    .memoryCache {
                        coil.memory.MemoryCache.Builder(appContext)
                            .maxSizeBytes(32 * 1024 * 1024)
                            .build()
                    }
                    .build(),
            )
        }
    }
}
