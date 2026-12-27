package com.muify.app.provider

import com.muify.app.torrent.TorrentEngine

/**
 * Exposes Muify's licensed-only BitTorrent acquisition path through the MuProvider registry.
 * The torrent engine is not a search index: it only downloads files/links the user supplies.
 */
class TorrentProvider(
    private val engine: TorrentEngine,
) : MuProvider {
    override val descriptor: ProviderDescriptor = ProviderCatalog.TORRENT

    override suspend fun healthCheck(): ProviderHealth {
        val available = engine.isNativeAvailable()
        return if (available) {
            ProviderHealth(ok = true, message = "BitTorrent engine ready")
        } else {
            ProviderHealth(ok = false, message = "BitTorrent engine isn't available on this device.")
        }
    }
}
