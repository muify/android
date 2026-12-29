package com.muify.app.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** In-memory fake for [SecureTokenStore] shared across JVM account tests. */
internal class FakeSecureTokenStore(
    initial: Map<String, String> = emptyMap(),
) : SecureTokenStore {
    private val map = LinkedHashMap(initial)
    val writes = ArrayList<Pair<String, String>>()
    var deletes = 0

    override fun read(key: String): String? = map[key]

    override fun write(key: String, value: String) {
        writes += key to value
        map[key] = value
    }

    override fun delete(key: String) {
        deletes++
        map.remove(key)
    }

    fun snapshot(): Map<String, String> = map.toMap()
}

class SecureTokenStoreTest {
    @Test
    fun `fake store round-trips write overwrite read and delete`() {
        val store = FakeSecureTokenStore()
        assertNull(store.read("missing"))
        store.write("account", "token-1")
        assertEquals("token-1", store.read("account"))
        store.write("account", "token-2")
        assertEquals("token-2", store.read("account"))
        store.write("manual", "mfy_legacy")
        assertEquals("mfy_legacy", store.read("manual"))
        store.delete("account")
        assertNull(store.read("account"))
        assertEquals("mfy_legacy", store.read("manual"))
        assertEquals(1, store.deletes)
    }

    @Test
    fun `token provider keeps account bearer preferred over manual fallback`() {
        val store = FakeSecureTokenStore()
        val provider = CloudTokenProvider(store)
        assertEquals("", provider.currentToken())

        provider.setManualToken("mfy_manual")
        assertEquals("mfy_manual", store.read(SecureTokenKeys.CLOUD_MANUAL))
        assertEquals("mfy_manual", provider.currentToken())
        assertEquals("mfy_manual", provider.effectiveToken.value)

        provider.setAccountToken("session-abc")
        assertEquals("session-abc", store.read(SecureTokenKeys.ACCOUNT_SESSION))
        assertEquals("session-abc", provider.sessionToken())
        assertEquals("session-abc", provider.currentToken())
        // Manual key is retained as fallback while signed in.
        assertEquals("mfy_manual", provider.currentManualToken())

        provider.clearAccountToken()
        assertNull(store.read(SecureTokenKeys.ACCOUNT_SESSION))
        assertEquals("", provider.sessionToken())
        assertEquals("mfy_manual", provider.currentToken())

        provider.clearManualToken()
        assertNull(store.read(SecureTokenKeys.CLOUD_MANUAL))
        assertEquals("", provider.currentToken())
    }

    @Test
    fun `token provider loads existing secure values and notifies on changes`() {
        val store = FakeSecureTokenStore(
            mapOf(
                SecureTokenKeys.ACCOUNT_SESSION to "saved-account",
                SecureTokenKeys.CLOUD_MANUAL to "saved-manual",
            ),
        )
        val provider = CloudTokenProvider(store)
        assertEquals("saved-account", provider.sessionToken())
        assertEquals("saved-manual", provider.currentManualToken())
        assertEquals("saved-account", provider.currentToken())

        val seen = ArrayList<String>()
        provider.onTokenChanged = { seen += it }
        provider.clearAccountToken()
        provider.setManualToken("new-manual")
        provider.setAccountToken("new-account")
        assertEquals(listOf("saved-manual", "new-manual", "new-account"), seen)
        assertTrue(provider.currentToken() == "new-account")
    }

    @Test
    fun `legacy plaintext token migrates once without overwriting a newer manual key`() {
        val store = FakeSecureTokenStore()
        val provider = CloudTokenProvider(store)
        provider.migrateLegacyManualToken("legacy-token")
        assertEquals("legacy-token", store.read(SecureTokenKeys.CLOUD_MANUAL))
        assertEquals("legacy-token", provider.currentToken())

        // A later legacy read must not clobber the secure value already stored.
        provider.migrateLegacyManualToken("stale-token")
        assertEquals("legacy-token", provider.currentToken())
        assertEquals("legacy-token", store.read(SecureTokenKeys.CLOUD_MANUAL))
    }

    @Test
    fun `migrating into a store that already has a manual key keeps the secure one`() {
        val store = FakeSecureTokenStore(mapOf(SecureTokenKeys.CLOUD_MANUAL to "fresh-key"))
        val provider = CloudTokenProvider(store)
        provider.migrateLegacyManualToken("old-plaintext")
        assertEquals("fresh-key", provider.currentToken())
        assertEquals("fresh-key", store.read(SecureTokenKeys.CLOUD_MANUAL))
    }
}
