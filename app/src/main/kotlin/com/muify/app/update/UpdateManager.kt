package com.muify.app.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.muify.app.BuildConfig
import com.muify.app.i18n.AppLanguage
import com.muify.app.i18n.AppStrings
import com.muify.app.i18n.stringsFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/** State rendered by the Settings update section. */
data class UpdateState(
    val checking: Boolean = false,
    val downloading: Boolean = false,
    val progress: Int? = null,
    val available: UpdateInfo? = null,
    val downloadedPath: String? = null,
    val error: String? = null,
    val lastCheckedAt: Long = 0L,
    val upToDate: Boolean = false,
    val installNeedsPermission: Boolean = false,
    /** Version the user swiped away/closed in the bottom prompt; persisted across restarts. */
    val dismissedVersion: String? = null,
) {
    val downloaded: Boolean get() = !downloadedPath.isNullOrBlank()
}

/**
 * Checks GitHub Releases for a newer stable Muify build, downloads the APK into app-private
 * storage and hands it to Android's package installer.
 *
 * No credentials are used: the repository and its release assets are public.
 */
class UpdateManager(
    context: Context,
    private val client: OkHttpClient,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val currentVersion: String = BuildConfig.VERSION_NAME,
    private val updateRepo: String = BuildConfig.UPDATE_REPO,
    private val checkIntervalMs: Long = DEFAULT_CHECK_INTERVAL_MS,
    private val stringsProvider: () -> AppStrings = { stringsFor(AppLanguage.EN) },
) {
    private val strings get() = stringsProvider()
    private val appContext = context.applicationContext
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val updatesDir = File(appContext.filesDir, "updates").apply { mkdirs() }

    private val _state = MutableStateFlow(restorePersistedState())
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private var checkJob: Job? = null
    private var downloadJob: Job? = null

    private fun restorePersistedState(): UpdateState {
        val available = prefs.getString(KEY_AVAILABLE_UPDATE, null)
            ?.let { raw -> runCatching { json.decodeFromString(UpdateInfo.serializer(), raw) }.getOrNull() }
            ?.takeIf { info ->
                info.apkUrl.startsWith("https://", ignoreCase = true) &&
                    UpdateReleaseParser.isNewer(currentVersion, info.version)
            }
        val dismissed = prefs.getString(KEY_DISMISSED_VERSION, null)?.trim()?.takeIf { it.isNotEmpty() }
        return UpdateState(
            available = available,
            lastCheckedAt = prefs.getLong(KEY_LAST_CHECK, 0L),
            dismissedVersion = dismissed,
        )
    }

    /** Automatic check, throttled to once per day and silent on network errors. */
    fun checkIfDue() {
        val nowMs = now()
        if (!UpdateCheckPolicy.isAutomaticCheckDue(
                now = nowMs,
                lastSuccessAt = prefs.getLong(KEY_LAST_CHECK, 0L),
                lastAttemptAt = prefs.getLong(KEY_LAST_ATTEMPT, 0L),
                intervalMs = checkIntervalMs,
            )
        ) {
            return
        }
        checkForUpdates(manual = false)
    }

    /** Remembers that the user swiped away/closed the update prompt for [version]. */
    fun dismissPrompt(version: String) {
        val clean = version.trim()
        if (clean.isEmpty()) return
        prefs.edit().putString(KEY_DISMISSED_VERSION, clean).apply()
        _state.update { it.copy(dismissedVersion = clean) }
    }

    /** Manual or throttled check. Manual checks always hit the network and report the outcome. */
    fun checkForUpdates(manual: Boolean = true) {
        if (checkJob?.isActive == true || downloadJob?.isActive == true) {
            if (manual) _messages.tryEmit(strings["update_manager.checking_already"])
            return
        }
        if (_state.value.checking) return
        prefs.edit().putLong(KEY_LAST_ATTEMPT, now()).apply()
        _state.update { it.copy(checking = true, error = null, upToDate = false) }
        checkJob = scope.launch {
            try {
                val result = withContext(io) { fetchLatestRelease() }
                val checkedAt = now()
                if (result != null) {
                    val encoded = runCatching { json.encodeToString(UpdateInfo.serializer(), result) }.getOrNull()
                    prefs.edit()
                        .putLong(KEY_LAST_CHECK, checkedAt)
                        .putLong(KEY_LAST_ATTEMPT, checkedAt)
                        .apply {
                            if (encoded != null) putString(KEY_AVAILABLE_UPDATE, encoded) else remove(KEY_AVAILABLE_UPDATE)
                        }
                        .apply()
                    val existed = _state.value.available?.version == result.version && _state.value.downloaded
                    _state.update {
                        it.copy(
                            checking = false,
                            available = result,
                            upToDate = false,
                            error = null,
                            lastCheckedAt = checkedAt,
                            downloadedPath = if (existed) it.downloadedPath else null,
                            progress = if (existed) it.progress else null,
                        )
                    }
                    // Available updates are announced by the bottom UpdatePrompt, not a snackbar.
                } else {
                    prefs.edit()
                        .putLong(KEY_LAST_CHECK, checkedAt)
                        .putLong(KEY_LAST_ATTEMPT, checkedAt)
                        .remove(KEY_AVAILABLE_UPDATE)
                        .apply()
                    _state.update {
                        it.copy(
                            checking = false,
                            available = null,
                            upToDate = true,
                            error = null,
                            lastCheckedAt = checkedAt,
                            downloadedPath = null,
                            progress = null,
                        )
                    }
                    if (manual) _messages.tryEmit(strings["update_manager.up_to_date"])
                }
            } catch (cancelled: CancellationException) {
                _state.update { it.copy(checking = false) }
                throw cancelled
            } catch (error: Throwable) {
                if (error is NoPublishedRelease) {
                    val checkedAt = now()
                    prefs.edit()
                        .putLong(KEY_LAST_CHECK, checkedAt)
                        .putLong(KEY_LAST_ATTEMPT, checkedAt)
                        .remove(KEY_AVAILABLE_UPDATE)
                        .apply()
                    _state.update {
                        it.copy(checking = false, available = null, error = null, upToDate = true, lastCheckedAt = checkedAt)
                    }
                    if (manual) _messages.tryEmit(strings["update_manager.no_release"])
                    return@launch
                }
                Log.w(TAG, "Update check failed", error)
                val message = error.message?.takeIf { it.isNotBlank() } ?: strings["update_manager.check_failed"]
                _state.update { it.copy(checking = false, error = message) }
                if (manual) _messages.tryEmit(message)
            }
        }
    }

    /** Downloads the available APK with progress; leaves it ready for [installDownloaded]. */
    fun downloadUpdate() {
        val info = _state.value.available ?: return
        if (downloadJob?.isActive == true) return
        val target = File(updatesDir, safeFileName(info.apkName, info.version))
        if (target.isFile && target.length() > 0L) {
            _state.update { it.copy(downloadedPath = target.absolutePath, progress = 100, error = null) }
            return
        }
        if (info.apkSizeBytes > 0L) {
            val usable = updatesDir.usableSpace
            if (usable in 1 until info.apkSizeBytes * 2) {
                val message = strings["update_manager.no_storage"]
                _state.update { it.copy(error = message) }
                _messages.tryEmit(message)
                return
            }
        }
        _state.update { it.copy(downloading = true, progress = 0, error = null) }
        downloadJob = scope.launch {
            val tmp = File(updatesDir, "${target.name}.part")
            try {
                withContext(io) {
                    val request = Request.Builder()
                        .url(info.apkUrl)
                        .header("Accept", "application/vnd.android.package-archive, application/octet-stream")
                        .header("User-Agent", "Muify/${BuildConfig.VERSION_NAME} (Android)")
                        .build()
                    client.newBuilder().callTimeout(0, TimeUnit.SECONDS).build().newCall(request).execute().use { response ->
                        if (!response.isSuccessful) throw IllegalStateException(strings.format("update_manager.download_http_error", response.code))
                        val body = response.body ?: throw IllegalStateException(strings["update_manager.download_no_data"])
                        val total = body.contentLength().takeIf { it > 0L } ?: info.apkSizeBytes
                        var copied = 0L
                        var lastPercent = -1
                        body.byteStream().use { input ->
                            FileOutputStream(tmp).use { output ->
                                val buffer = ByteArray(64 * 1024)
                                while (true) {
                                    val read = input.read(buffer)
                                    if (read < 0) break
                                    output.write(buffer, 0, read)
                                    copied += read
                                    if (total > 0L) {
                                        val percent = ((copied * 100L) / total).toInt().coerceIn(0, 100)
                                        if (percent != lastPercent) {
                                            lastPercent = percent
                                            _state.update { it.copy(progress = percent) }
                                        }
                                    }
                                }
                                output.flush()
                                output.fd.sync()
                            }
                        }
                        if (copied <= 0L) throw IllegalStateException(strings["update_manager.download_empty"])
                        if (total > 0L && copied != total) {
                            throw IllegalStateException(strings.format("update_manager.download_incomplete", copied, total))
                        }
                    }
                }
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                updatesDir.listFiles()?.filter { it != target }?.forEach { runCatching { it.delete() } }
                _state.update {
                    it.copy(
                        downloading = false,
                        progress = 100,
                        downloadedPath = target.absolutePath,
                        error = null,
                    )
                }
                _messages.tryEmit(strings["update_manager.download_done"])
            } catch (cancelled: CancellationException) {
                tmp.delete()
                _state.update { it.copy(downloading = false, progress = null) }
                throw cancelled
            } catch (error: Throwable) {
                Log.w(TAG, "Update download failed", error)
                tmp.delete()
                val message = error.message?.takeIf { it.isNotBlank() } ?: strings["update_manager.download_failed"]
                _state.update { it.copy(downloading = false, progress = null, error = message) }
                _messages.tryEmit(message)
            }
        }
    }

    /**
     * Opens Android's package installer for the downloaded APK. On Android 8+ the user must first
     * allow "Install unknown apps" for Muify; when that permission is missing this opens the
     * matching system settings page and asks the user to tap Install again.
     */
    fun installDownloaded(): Boolean {
        val path = _state.value.downloadedPath ?: return false
        val file = File(path)
        if (!file.isFile || file.length() <= 0L) {
            val message = strings["update_manager.file_missing"]
            _state.update { it.copy(downloadedPath = null, progress = null, error = message) }
            _messages.tryEmit(message)
            return false
        }
        // Never hand a mismatched, older or non-Muify APK to the installer. This is a normal
        // in-place Android update (same applicationId + signing key + higher versionCode), so
        // Android keeps all app data (library, playlists, sync cursors and settings) intact.
        val validationError = validateDownloadedApk(file)
        if (validationError != null) {
            _state.update { it.copy(downloadedPath = null, progress = null, error = validationError) }
            _messages.tryEmit(validationError)
            return false
        }
        if (!appContext.packageManager.canRequestPackageInstalls()) {
            _state.update { it.copy(installNeedsPermission = true) }
            _messages.tryEmit(strings["update_manager.allow_installs"])
            runCatching {
                val intent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${appContext.packageName}"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                appContext.startActivity(intent)
            }
            return false
        }
        return runCatching {
            val uri = FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
            _state.update { it.copy(installNeedsPermission = false, error = null) }
            true
        }.getOrElse { error ->
            Log.w(TAG, "Could not start installer", error)
            val message = strings["update_manager.installer_failed"]
            _state.update { it.copy(error = message) }
            _messages.tryEmit(message)
            false
        }
    }

    /**
     * Validates the downloaded APK before installation. Only an APK for this application id with
     * a higher versionCode than the running app is accepted; reinstall/downgrade attempts are
     * rejected so update installs always use Android's in-place data-preserving update path.
     */
    private fun validateDownloadedApk(file: File): String? {
        val archive: PackageInfo = appContext.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
            ?: return strings["update_manager.invalid_apk"]
        if (archive.packageName != appContext.packageName) {
            return strings["update_manager.wrong_app"]
        }
        val incomingCode = archive.longVersionCodeCompat()
        val currentCode = runCatching {
            appContext.packageManager.getPackageInfo(appContext.packageName, 0).longVersionCodeCompat()
        }.getOrNull() ?: 0L
        if (incomingCode <= currentCode) {
            return strings["update_manager.not_newer"]
        }
        return null
    }

    private fun PackageInfo.longVersionCodeCompat(): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            longVersionCode
        } else {
            @Suppress("DEPRECATION")
            versionCode.toLong()
        }

    /** Clears a previous install-permission hint when the user returns to Settings. */
    fun clearInstallPermissionHint() {
        if (_state.value.installNeedsPermission) {
            _state.update { it.copy(installNeedsPermission = false) }
        }
    }

    private fun fetchLatestRelease(): UpdateInfo? {
        val request = Request.Builder()
            .url("https://api.github.com/repos/$updateRepo/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "Muify/${BuildConfig.VERSION_NAME} (Android)")
            .build()
        client.newBuilder().callTimeout(30, TimeUnit.SECONDS).build().newCall(request).execute().use { response ->
            if (response.code == 404) throw NoPublishedRelease()
            if (!response.isSuccessful) throw IllegalStateException(strings.format("update_manager.check_http_error", response.code))
            val body = response.body?.string() ?: throw IllegalStateException(strings["update_manager.server_no_data"])
            val dto = json.decodeFromString(GitHubReleaseDto.serializer(), body)
            return UpdateReleaseParser.parse(dto, currentVersion)
        }
    }

    private fun safeFileName(rawName: String, version: String): String {
        val cleaned = rawName.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_")
        return cleaned.takeIf { it.endsWith(".apk", ignoreCase = true) } ?: "muify-$version.apk"
    }

    private class NoPublishedRelease : Exception()

    companion object {
        private const val TAG = "UpdateManager"
        private const val PREFS_NAME = "muify_updates"
        private const val KEY_LAST_CHECK = "last_check_ms"
        private const val KEY_LAST_ATTEMPT = "last_attempt_ms"
        private const val KEY_AVAILABLE_UPDATE = "available_update_json"
        private const val KEY_DISMISSED_VERSION = "dismissed_version"
        const val DEFAULT_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L
    }
}
