package com.muify.app.cloud

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Small key/value abstraction for secrets that must never be serialized into `library.json` or
 * `sync_state.json`. The Android implementation encrypts every value with an AndroidKeyStore
 * AES-GCM key and stores only ciphertext in app-private storage; JVM unit tests substitute a fake
 * or in-memory implementation.
 */
interface SecureTokenStore {
    /** Returns the stored secret for [key], or null when absent or unreadable. */
    fun read(key: String): String?

    /** Stores [value] under [key] (no-op when blank). */
    fun write(key: String, value: String)

    /** Removes the secret for [key]. */
    fun delete(key: String)
}

/** Storage keys used by the cloud account and legacy manual API token. */
object SecureTokenKeys {
    const val ACCOUNT_SESSION = "account_session_token"
    const val CLOUD_MANUAL = "cloud_manual_api_token"
}

/**
 * Holds the account session token (from email/password or the device-link flow) and the legacy
 * manual cloud API token, persisted only in [SecureTokenStore].
 *
 * The effective cloud bearer token is the account session token when signed in, otherwise the
 * manual API key. Every consumer of [CloudArchiveState.token] reads the effective value because
 * the library repository mirrors [effectiveToken] into its in-memory cloud state.
 */
class CloudTokenProvider(
    private val store: SecureTokenStore,
) {
    private val _accountToken = MutableStateFlow(store.read(SecureTokenKeys.ACCOUNT_SESSION).orEmpty().trim())
    val accountToken: StateFlow<String> = _accountToken.asStateFlow()

    private val _manualToken = MutableStateFlow(store.read(SecureTokenKeys.CLOUD_MANUAL).orEmpty().trim())
    val manualToken: StateFlow<String> = _manualToken.asStateFlow()

    private val _effectiveToken = MutableStateFlow(effective(_accountToken.value, _manualToken.value))
    val effectiveToken: StateFlow<String> = _effectiveToken.asStateFlow()

    /**
     * Called synchronously whenever the effective token changes. The library repository mirrors
     * the value into its in-memory (non-serialized) cloud state so streaming, downloads, sync and
     * playback all see the account token immediately.
     */
    var onTokenChanged: ((String) -> Unit)? = null

    /** Current account session bearer token, or empty when signed out. */
    fun sessionToken(): String = _accountToken.value

    /** Current manual API key (Advanced fallback), or empty. */
    fun currentManualToken(): String = _manualToken.value

    /** Bearer token to use for cloud archive calls. */
    fun currentToken(): String = _effectiveToken.value

    /** Persists a new account session token and makes it the effective cloud token. */
    fun setAccountToken(token: String) {
        val cleaned = token.trim()
        if (cleaned.isBlank()) {
            clearAccountToken()
            return
        }
        if (store.read(SecureTokenKeys.ACCOUNT_SESSION) != cleaned) {
            store.write(SecureTokenKeys.ACCOUNT_SESSION, cleaned)
        }
        _accountToken.value = cleaned
        recompute()
    }

    /** Clears the account session token; a saved manual token becomes effective again. */
    fun clearAccountToken() {
        if (store.read(SecureTokenKeys.ACCOUNT_SESSION) != null) {
            store.delete(SecureTokenKeys.ACCOUNT_SESSION)
        }
        _accountToken.value = ""
        recompute()
    }

    /** Persists the legacy/manual cloud API key fallback. */
    fun setManualToken(token: String) {
        val cleaned = token.trim()
        if (cleaned.isBlank()) {
            clearManualToken()
            return
        }
        if (store.read(SecureTokenKeys.CLOUD_MANUAL) != cleaned) {
            store.write(SecureTokenKeys.CLOUD_MANUAL, cleaned)
        }
        _manualToken.value = cleaned
        recompute()
    }

    /** Clears the legacy/manual cloud API key without touching an account session. */
    fun clearManualToken() {
        if (store.read(SecureTokenKeys.CLOUD_MANUAL) != null) {
            store.delete(SecureTokenKeys.CLOUD_MANUAL)
        }
        _manualToken.value = ""
        recompute()
    }

    /**
     * Moves a plaintext token found in an older `library.json` / `sync_state.json` into the
     * secure store. Keeps an already-stored manual key when present so a stale legacy copy never
     * overwrites a newer one.
     */
    fun migrateLegacyManualToken(token: String) {
        val cleaned = token.trim()
        if (cleaned.isEmpty()) return
        if (_manualToken.value.isNotBlank()) return
        if (store.read(SecureTokenKeys.CLOUD_MANUAL).isNullOrBlank().not()) {
            _manualToken.value = store.read(SecureTokenKeys.CLOUD_MANUAL).orEmpty().trim()
            recompute()
            return
        }
        setManualToken(cleaned)
    }

    private fun recompute() {
        val next = effective(_accountToken.value, _manualToken.value)
        if (_effectiveToken.value == next) return
        _effectiveToken.value = next
        runCatching { onTokenChanged?.invoke(next) }
    }

    private fun effective(account: String, manual: String): String =
        account.trim().ifEmpty { manual.trim() }
}
