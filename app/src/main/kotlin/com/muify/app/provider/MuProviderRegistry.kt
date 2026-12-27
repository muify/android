package com.muify.app.provider

import com.muify.app.data.LyricsRepository
import com.muify.app.source.InternetArchiveSource

/**
 * Central MuProvider registry. Holds every active provider instance plus the static catalog of
 * investigated sources, so the UI and diagnostics can display one honest list.
 */
class MuProviderRegistry(
    val archive: InternetArchiveSource,
    val metadataProviders: List<MetadataProvider>,
    val lyrics: LyricsRepository,
    val torrent: TorrentProvider? = null,
) {
    val internetArchive: InternetArchiveProvider = InternetArchiveProvider(archive)
    val lyricsProvider: LyricsProvider = LyricsProviderAdapter(lyrics)

    val metadata: List<MetadataProvider> = metadataProviders.sortedBy { it.descriptor.priority }

    val descriptors: List<ProviderDescriptor> = run {
        val activeById = metadataProviders.associate { it.descriptor.id to it.descriptor }
        val known = ProviderCatalog.ALL.map { base ->
            when (base.id) {
                "internet_archive" -> internetArchive.descriptor
                "torrent" -> torrent?.descriptor ?: base
                "lrclib" -> lyricsProvider.descriptor
                else -> activeById[base.id] ?: base
            }
        }
        val extra = activeById.values.filter { active -> known.none { it.id == active.id } }
        known + extra
    }

    val discoveryProviders: List<DiscoveryProvider> = listOf(internetArchive)

    fun provider(id: String): MuProvider? = when (id) {
        internetArchive.descriptor.id -> internetArchive
        torrent?.descriptor?.id -> torrent
        lyricsProvider.descriptor.id -> lyricsProvider
        else -> metadataProviders.firstOrNull { it.descriptor.id == id }
    }

    fun descriptor(id: String): ProviderDescriptor? = descriptors.firstOrNull { it.id == id }

    suspend fun healthCheck(id: String): ProviderHealth {
        val provider = provider(id) ?: return ProviderHealth(false, "Provider is not active in this build.")
        return runCatching { provider.healthCheck() }
            .getOrElse { error -> ProviderHealth(false, error.message ?: "Health check failed.") }
    }
}
