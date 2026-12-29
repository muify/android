package com.muify.app.cloud

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AndroidKeyStore-backed [SecureTokenStore].
 *
 * The AES-256 key lives in the non-exportable AndroidKeyStore under [KEY_ALIAS], generated with
 * AES/GCM/NoPadding. Every write encrypts the whole secret map with a fresh random IV generated
 * by the cipher and stores `[version][ivLength][iv][ciphertext]` in a private file under
 * `Context.noBackupFilesDir` (excluded from cloud backup and device transfer). Secrets never
 * appear in `library.json`, `sync_state.json`, logs, or exception messages.
 */
class AndroidSecureTokenStore(
    context: Context,
) : SecureTokenStore {
    private val appContext = context.applicationContext
    private val file = File(appContext.noBackupFilesDir, "secure/muify_tokens.bin")
    private val lock = Any()
    private var loaded = false
    private val entries = LinkedHashMap<String, String>()

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override fun read(key: String): String? = synchronized(lock) {
        ensureLoaded()
        entries[key]
    }

    override fun write(key: String, value: String) = synchronized(lock) {
        ensureLoaded()
        if (value.isEmpty()) {
            if (entries.remove(key) != null) persist()
            return
        }
        if (entries[key] == value) return
        entries[key] = value
        persist()
    }

    override fun delete(key: String) = synchronized(lock) {
        ensureLoaded()
        if (entries.remove(key) != null) persist()
    }

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        entries.clear()
        if (!file.exists()) return
        runCatching {
            val bytes = file.readBytes()
            if (bytes.size < 3) return
            val version = bytes[0].toInt() and 0xFF
            if (version != FORMAT_VERSION) return
            val ivLength = bytes[1].toInt() and 0xFF
            if (ivLength <= 0 || bytes.size <= 2 + ivLength) return
            val iv = bytes.copyOfRange(2, 2 + ivLength)
            val ciphertext = bytes.copyOfRange(2 + ivLength, bytes.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            val plaintext = cipher.doFinal(ciphertext).toString(Charsets.UTF_8)
            val payload = json.decodeFromString<TokenStorePayload>(plaintext)
            entries.clear()
            payload.entries.forEach { (key, value) ->
                if (value.isNotEmpty()) entries[key] = value
            }
        }.onFailure { error ->
            // A key reset (factory reset / restored backup) makes old ciphertext unreadable.
            // Start clean rather than crashing the app; the user can sign in again.
            Log.w(TAG, "Secure token storage could not be decrypted; starting with an empty store", error)
            entries.clear()
        }
    }

    private fun persist() {
        runCatching {
            if (entries.isEmpty()) {
                file.delete()
                return
            }
            file.parentFile?.mkdirs()
            val plaintext = json.encodeToString(TokenStorePayload(entries = entries.toMap()))
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey())
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            val output = ByteArray(2 + iv.size + ciphertext.size)
            output[0] = FORMAT_VERSION.toByte()
            output[1] = iv.size.toByte()
            System.arraycopy(iv, 0, output, 2, iv.size)
            System.arraycopy(ciphertext, 0, output, 2 + iv.size, ciphertext.size)
            val tmp = File(file.parentFile, "${file.name}.tmp")
            FileOutputStream(tmp).use { stream ->
                stream.write(output)
                stream.flush()
                stream.fd.sync()
            }
            if (!tmp.renameTo(file)) {
                file.delete()
                if (!tmp.renameTo(file)) {
                    tmp.copyTo(file, overwrite = true)
                    tmp.delete()
                }
            }
        }.onFailure { error ->
            Log.w(TAG, "Secure token storage write failed", error)
        }
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    @Serializable
    private data class TokenStorePayload(
        val entries: Map<String, String> = emptyMap(),
    )

    companion object {
        private const val TAG = "MuifySecureTokens"
        const val KEY_ALIAS = "muify_account_key"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val FORMAT_VERSION = 1
    }
}
