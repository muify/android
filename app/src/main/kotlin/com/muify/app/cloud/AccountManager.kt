package com.muify.app.cloud

import com.muify.app.i18n.AppLanguage
import com.muify.app.i18n.AppStrings
import com.muify.app.i18n.stringsFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Account plan shown in the UI badge (`Free` / `Member`). */
enum class AccountPlan(val raw: String, val label: String) {
    FREE("free", "Free"),
    MEMBER("member", "Member");

    companion object {
        fun from(raw: String?): AccountPlan {
            val normalized = raw?.trim()?.lowercase().orEmpty()
            return if (normalized == "member" || normalized == "premium" || normalized == "admin") {
                MEMBER
            } else {
                FREE
            }
        }
    }
}

/** Localized plan name for UI badges and sheets; [AccountPlan.label] stays as the English label. */
fun AccountPlan.displayLabel(strings: AppStrings): String =
    strings[if (this == AccountPlan.MEMBER) "account.plan.member" else "account.plan.free"]

/** Observable authentication state of the cloud account. */
sealed interface AccountState {
    data object SignedOut : AccountState
    data object Loading : AccountState
    data class CaptchaRequired(val prompt: String, val id: String) : AccountState
    data class SignedIn(
        val user: AccountUserDto,
        val email: String,
        val username: String,
        val plan: AccountPlan,
        val usage: AccountUsageDto,
    ) : AccountState
    data object SessionExpired : AccountState
    data class Error(val message: String) : AccountState
}

/** Device-link sign-in progress while the browser approval is pending. */
sealed interface DeviceLinkState {
    data object Idle : DeviceLinkState
    data class Waiting(
        val userCode: String,
        val verificationUrl: String,
        val expiresAtMs: Long,
    ) : DeviceLinkState
}

/**
 * Owns cloud account authentication: in-app username/password sign-in and sign-up with captcha,
 * the optional browser device-link flow (Google; disabled while the server has no OAuth
 * credentials), session restoration via `/v1/auth/me`, sign-out, and secure session-token
 * handoff to [CloudTokenProvider].
 */
class AccountManager(
    private val client: AccountClient,
    private val tokens: CloudTokenProvider,
    private val scope: CoroutineScope,
    private val baseUrlProvider: () -> String = { AccountDefaults.DEFAULT_BASE_URL },
    private val saveBaseUrl: (String) -> Unit = {},
    private val browser: BrowserLauncher = BrowserLauncher.NoOp,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val devicePollIntervalMs: Long? = null,
    private val clientName: String = "android",
    private val deviceLabel: String = "Muify Android",
    private val stringsProvider: () -> AppStrings = { stringsFor(AppLanguage.EN) },
) {
    private val strings get() = stringsProvider()

    private val _state = MutableStateFlow<AccountState>(AccountState.SignedOut)
    val state: StateFlow<AccountState> = _state.asStateFlow()

    private val _config = MutableStateFlow(AccountConfigDto())
    val config: StateFlow<AccountConfigDto> = _config.asStateFlow()

    private val _captcha = MutableStateFlow<AccountCaptchaDto?>(null)
    val captcha: StateFlow<AccountCaptchaDto?> = _captcha.asStateFlow()

    /** Transient inline notice (for example a wrong captcha while staying on the captcha step). */
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private val _deviceLink = MutableStateFlow<DeviceLinkState>(DeviceLinkState.Idle)
    val deviceLink: StateFlow<DeviceLinkState> = _deviceLink.asStateFlow()

    /** Invoked with true after sign-in/restore and false after sign-out/session expiry. */
    var onSessionChanged: ((Boolean) -> Unit)? = null

    private var actionJob: Job? = null
    private var deviceJob: Job? = null

    /**
     * Restores the saved session on app start: calls `GET /v1/auth/me` to load plan and usage.
     * A 401 clears the token and surfaces [AccountState.SessionExpired] instead of a dead error.
     */
    fun restoreSession() {
        val token = tokens.sessionToken()
        if (token.isBlank()) {
            if (_state.value !is AccountState.SignedIn) _state.value = AccountState.SignedOut
            return
        }
        actionJob?.cancel()
        _notice.value = null
        _state.value = AccountState.Loading
        actionJob = scope.launch {
            try {
                val base = currentBaseUrl()
                val me = withContext(io) { client.me(base, token) }
                applySignedIn(me)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: AccountApiException) {
                handleMeFailure(error)
            } catch (_: Throwable) {
                setError(strings["account.error.unreachable"])
            }
        }
    }

    /** Re-fetches `/v1/auth/config` (public capabilities used by the sign-in UI). */
    fun refreshConfig() {
        val base = runCatching { currentBaseUrl() }.getOrNull() ?: return
        scope.launch {
            try {
                val config = withContext(io) { client.config(base) }
                _config.value = config
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // Keep defaults; sign-in still works and server errors stay authoritative.
            }
        }
    }

    /** Signs in with a username (or legacy email) and password. */
    fun login(
        identifier: String,
        password: String,
        captchaId: String? = null,
        captchaAnswer: String? = null,
    ) {
        val cleanIdentifier = identifier.trim()
        val validation = validateIdentifier(cleanIdentifier) ?: validatePasswordPresent(password)
        if (validation != null) {
            setError(validation)
            return
        }
        cancelDeviceFlow()
        actionJob?.cancel()
        _notice.value = null
        _state.value = AccountState.Loading
        actionJob = scope.launch {
            try {
                val base = currentBaseUrl()
                val response = withContext(io) {
                    client.login(
                        baseUrl = base,
                        identifier = cleanIdentifier,
                        password = password,
                        captchaId = captchaId?.trim()?.takeIf { it.isNotEmpty() },
                        captchaAnswer = captchaAnswer?.trim()?.takeIf { it.isNotEmpty() },
                        client = clientName,
                        label = deviceLabel,
                    )
                }
                applyAuthResponse(response)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: AccountApiException) {
                handleAuthFailure(error)
            } catch (_: Throwable) {
                setError(strings["account.error.unreachable"])
            }
        }
    }

    /** Creates a free account with username, password and the current captcha answer. */
    fun register(
        username: String,
        password: String,
        captchaId: String,
        captchaAnswer: String,
    ) {
        val cleanUsername = username.trim()
        val minLength = _config.value.effectiveMinPasswordLength
        val validation = validateUsername(cleanUsername)
            ?: validatePasswordPresent(password)
            ?: if (password.length < minLength) {
                strings.format("account.error.password_too_short", minLength)
            } else {
                null
            }
            ?: if (captchaId.isBlank() || captchaAnswer.isBlank()) {
                strings["account.error.captcha_answer_required"]
            } else {
                null
            }
        if (validation != null) {
            setError(validation)
            return
        }
        cancelDeviceFlow()
        actionJob?.cancel()
        _notice.value = null
        _state.value = AccountState.Loading
        actionJob = scope.launch {
            try {
                val base = currentBaseUrl()
                val response = withContext(io) {
                    client.register(
                        baseUrl = base,
                        username = cleanUsername,
                        password = password,
                        captchaId = captchaId.trim(),
                        captchaAnswer = captchaAnswer.trim(),
                        client = clientName,
                        label = deviceLabel,
                    )
                }
                applyAuthResponse(response)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: AccountApiException) {
                handleAuthFailure(error)
            } catch (_: Throwable) {
                setError(strings["account.error.unreachable"])
            }
        }
    }

    /** Fetches a fresh captcha (used on signup and after `captcha_required`/`captcha_invalid`). */
    fun refreshCaptcha() {
        actionJob?.cancel()
        _notice.value = null
        _state.value = AccountState.Loading
        actionJob = scope.launch {
            val base = try {
                currentBaseUrl()
            } catch (error: AccountApiException) {
                setError(error.localizedMessage())
                return@launch
            }
            fetchCaptchaIntoState(base)
        }
    }

    /** Clears a captcha prompt / inline error when switching auth modes. */
    fun clearCaptcha() {
        _captcha.value = null
        _notice.value = null
        if (_state.value is AccountState.CaptchaRequired || _state.value is AccountState.Error) {
            _state.value = AccountState.SignedOut
        }
    }

    /** Clears a transient inline notice without changing the auth state. */
    fun clearNotice() {
        _notice.value = null
    }

    /**
     * Starts the browser device-link flow: `POST /v1/auth/device/start`, opens the verification
     * URL in the system browser, then polls `POST /v1/auth/device/poll` every 2 seconds until
     * approved (stores the session token) or expired.
     */
    fun startDeviceFlow() {
        if (_state.value is AccountState.SignedIn) return
        actionJob?.cancel()
        deviceJob?.cancel()
        deviceJob = null
        _deviceLink.value = DeviceLinkState.Idle
        _notice.value = null
        val base = try {
            currentBaseUrl()
        } catch (error: AccountApiException) {
            setError(error.localizedMessage())
            return
        }
        _state.value = AccountState.Loading
        deviceJob = scope.launch {
            try {
                val start = withContext(io) { client.deviceStart(base, clientName, deviceLabel) }
                if (start.deviceCode.isBlank() || start.userCode.isBlank() || start.verificationUrl.isBlank()) {
                    throw AccountApiException(null, "bad_response", strings["account.error.device_start_failed"])
                }
                browser.open(start.verificationUrl)
                val expiresInSeconds = start.expiresIn.takeIf { it > 0L } ?: 600L
                val expiresAt = now() + expiresInSeconds * 1000L
                _deviceLink.value = DeviceLinkState.Waiting(
                    userCode = start.userCode,
                    verificationUrl = start.verificationUrl,
                    expiresAtMs = expiresAt,
                )
                _state.value = AccountState.SignedOut
                val pollDelayMs = devicePollIntervalMs
                    ?: (start.interval.takeIf { it > 0L } ?: 2L) * 1000L
                while (isActive) {
                    if (now() >= expiresAt) {
                        expireDeviceFlow()
                        return@launch
                    }
                    delay(pollDelayMs)
                    if (now() >= expiresAt) {
                        expireDeviceFlow()
                        return@launch
                    }
                    val poll = withContext(io) { client.devicePoll(base, start.deviceCode) }
                    when (poll.status.trim().lowercase()) {
                        "approved" -> {
                            val token = poll.token?.trim().orEmpty()
                            if (token.isBlank()) {
                                throw AccountApiException(null, "bad_response", strings["account.error.session_token_missing"])
                            }
                            _deviceLink.value = DeviceLinkState.Idle
                            applyAuthResponse(
                                AccountAuthResponseDto(
                                    token = token,
                                    user = poll.user,
                                    usage = poll.usage,
                                    plan = poll.plan,
                                    csrfToken = poll.csrfToken,
                                    session = poll.session,
                                ),
                            )
                            return@launch
                        }
                        "expired" -> {
                            expireDeviceFlow()
                            return@launch
                        }
                        else -> Unit
                    }
                }
            } catch (cancelled: CancellationException) {
                // cancelDeviceFlow()/sign-in resets the device-link state and the shared job slot.
                throw cancelled
            } catch (error: AccountApiException) {
                _deviceLink.value = DeviceLinkState.Idle
                setError(error.localizedMessage())
            } catch (_: Throwable) {
                _deviceLink.value = DeviceLinkState.Idle
                setError(strings["account.error.device_flow_failed"])
            }
        }
    }

    /** Cancels the pending device-link flow without signing out. */
    fun cancelDeviceFlow() {
        val active = deviceJob?.isActive == true || _deviceLink.value is DeviceLinkState.Waiting
        deviceJob?.cancel()
        deviceJob = null
        _deviceLink.value = DeviceLinkState.Idle
        if (active && _state.value !is AccountState.SignedIn) {
            _state.value = AccountState.SignedOut
        }
    }

    /** Signs out locally and revokes the bearer session on the server (best effort). */
    fun logout() {
        val token = tokens.sessionToken()
        actionJob?.cancel()
        actionJob = null
        deviceJob?.cancel()
        deviceJob = null
        _deviceLink.value = DeviceLinkState.Idle
        tokens.clearAccountToken()
        _captcha.value = null
        _notice.value = null
        _state.value = AccountState.SignedOut
        onSessionChanged?.invoke(false)
        if (token.isNotBlank()) {
            val base = runCatching { currentBaseUrl() }.getOrNull()
            if (base != null) {
                scope.launch(io) {
                    runCatching { client.logout(base, token) }
                }
            }
        }
    }

    /** Refreshes plan and usage for the signed-in session via `GET /v1/auth/me`. */
    fun refreshMe() {
        val token = tokens.sessionToken()
        if (token.isBlank()) {
            _state.value = AccountState.SignedOut
            return
        }
        actionJob?.cancel()
        _notice.value = null
        _state.value = AccountState.Loading
        actionJob = scope.launch {
            try {
                val base = currentBaseUrl()
                val me = withContext(io) { client.me(base, token) }
                applySignedIn(me)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: AccountApiException) {
                handleMeFailure(error)
            } catch (_: Throwable) {
                setError(strings["account.error.unreachable"])
            }
        }
    }

    /**
     * Saves a new cloud server URL (https, or loopback http for dev). Changing the server drops
     * the current session so a token is never sent to a different host.
     */
    fun setBaseUrl(rawUrl: String): Boolean {
        val normalized = AccountUrls.normalizeBaseUrl(rawUrl)
        if (normalized == null) {
            _notice.value = strings["account.error.server_url_invalid"]
            return false
        }
        val previous = AccountUrls.normalizeBaseUrl(baseUrlProvider())
        val changed = previous != normalized
        saveBaseUrl(normalized)
        if (!changed) return true
        actionJob?.cancel()
        actionJob = null
        deviceJob?.cancel()
        deviceJob = null
        _deviceLink.value = DeviceLinkState.Idle
        _captcha.value = null
        _notice.value = null
        _config.value = AccountConfigDto()
        if (tokens.sessionToken().isNotBlank()) {
            tokens.clearAccountToken()
            onSessionChanged?.invoke(false)
        }
        _state.value = AccountState.SignedOut
        refreshConfig()
        return true
    }

    // ---------------------------------------------------------------------------------------------
    // Internals
    // ---------------------------------------------------------------------------------------------

    private fun currentBaseUrl(): String = AccountUrls.requireBaseUrl(baseUrlProvider())

    private fun validateIdentifier(identifier: String): String? = when {
        identifier.isBlank() -> strings["account.error.username_required"]
        else -> null
    }

    private fun validateUsername(username: String): String? = when {
        username.isBlank() -> strings["account.error.username_required"]
        !USERNAME_PATTERN.matches(username) -> strings["account.error.username_invalid"]
        else -> null
    }

    private fun validatePasswordPresent(password: String): String? =
        if (password.isEmpty()) strings["account.error.password_required"] else null

    private fun setError(message: String) {
        _notice.value = message
        _state.value = AccountState.Error(message)
    }

    private fun applySignedIn(me: AccountMeResponseDto) {
        val email = me.user.email.trim()
        val username = me.user.effectiveUsername
        val plan = AccountPlan.from(me.plan ?: me.usage.plan ?: me.user.plan)
        _captcha.value = null
        _notice.value = null
        _state.value = AccountState.SignedIn(
            user = me.user,
            email = email,
            username = username,
            plan = plan,
            usage = me.usage,
        )
    }

    private fun applyAuthResponse(response: AccountAuthResponseDto) {
        val token = response.token.trim()
        if (token.isBlank()) {
            setError(strings["account.error.session_token_missing"])
            return
        }
        tokens.setAccountToken(token)
        val email = response.user.email.trim()
        val username = response.user.effectiveUsername
        val plan = AccountPlan.from(response.plan ?: response.usage.plan ?: response.user.plan)
        _captcha.value = null
        _notice.value = null
        _state.value = AccountState.SignedIn(
            user = response.user,
            email = email,
            username = username,
            plan = plan,
            usage = response.usage,
        )
        onSessionChanged?.invoke(true)
    }

    private fun handleMeFailure(error: AccountApiException) {
        if (error.isSessionExpired) {
            tokens.clearAccountToken()
            _notice.value = strings["account.error.session_expired"]
            _state.value = AccountState.SessionExpired
            onSessionChanged?.invoke(false)
        } else {
            setError(error.localizedMessage())
        }
    }

    private suspend fun handleAuthFailure(error: AccountApiException) {
        when (error.errorCode) {
            "captcha_required", "captcha_invalid" -> {
                val base = runCatching { currentBaseUrl() }.getOrNull()
                if (base != null) {
                    try {
                        val captcha = withContext(io) { client.captcha(base) }
                        if (captcha.id.isNotBlank() && captcha.prompt.isNotBlank()) {
                            _captcha.value = captcha
                            _notice.value = if (error.errorCode == "captcha_invalid") {
                                strings["account.error.captcha_invalid"]
                            } else {
                                strings["account.error.captcha_required_notice"]
                            }
                            _state.value = AccountState.CaptchaRequired(captcha.prompt, captcha.id)
                            return
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Throwable) {
                        // Fall through to the original error.
                    }
                }
                setError(error.localizedMessage())
            }
            else -> setError(error.localizedMessage())
        }
    }

    private suspend fun fetchCaptchaIntoState(base: String) {
        try {
            val captcha = withContext(io) { client.captcha(base) }
            if (captcha.id.isBlank() || captcha.prompt.isBlank()) {
                setError(strings["account.error.captcha_invalid_response"])
                return
            }
            _captcha.value = captcha
            _state.value = AccountState.CaptchaRequired(captcha.prompt, captcha.id)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: AccountApiException) {
            setError(error.localizedMessage())
        } catch (_: Throwable) {
            setError(strings["account.error.captcha_load_failed"])
        }
    }

    private fun expireDeviceFlow() {
        if (_state.value is AccountState.SignedIn) return
        _deviceLink.value = DeviceLinkState.Idle
        setError(strings["account.error.device_code_expired"])
    }

    /**
     * Maps an [AccountApiException] to localized UI copy by error code/status while preserving a
     * server-provided message when the client passed one through. With the default English
     * [strings] this returns exactly the same text AccountManager produced before localization.
     */
    private fun AccountApiException.localizedMessage(): String {
        val s = strings
        val raw = message?.trim().orEmpty()

        fun serverOr(key: String, vararg args: Any?): String {
            val englishDefault = stringsFor(AppLanguage.EN).format(key, *args)
            return if (raw.isNotEmpty() && raw != englishDefault) raw else s.format(key, *args)
        }

        fun rateLimit(code: String?): String {
            val retryAfter = retryAfterSeconds
            if (retryAfter != null && retryAfter > 0L) {
                return s.format("account.error.rate_limited_retry", retryAfter)
            }
            val key = when (code) {
                "daily_stream_limit" -> "account.error.daily_stream_limit"
                "daily_download_limit" -> "account.error.daily_download_limit"
                "daily_request_limit" -> "account.error.daily_request_limit"
                "server_busy" -> "account.error.server_busy"
                else -> "account.error.rate_limited"
            }
            return serverOr(key)
        }

        return when (errorCode) {
            "insecure_url" -> s["account.error.insecure_url"]
            "invalid_url" -> s["account.error.invalid_url"]
            "username_taken" -> serverOr("account.error.username_taken")
            "invalid_username" -> s["account.error.username_invalid"]
            "email_taken" -> serverOr("account.error.email_taken")
            "invalid_email" -> s["account.error.email_invalid"]
            "weak_password" -> serverOr("account.error.weak_password")
            "captcha_invalid" -> serverOr("account.error.captcha_invalid")
            "captcha_required" -> serverOr("account.error.captcha_required")
            "invalid_credentials" -> s["account.error.invalid_credentials"]
            "account_suspended" -> s["account.error.account_suspended"]
            "unauthorized" -> s["account.error.unauthorized"]
            "google_unavailable" -> s["account.error.google_unavailable"]
            "device_expired", "expired" -> s["account.error.device_expired"]
            "rate_limited", "daily_stream_limit", "daily_download_limit",
            "daily_request_limit", "server_busy" -> rateLimit(errorCode)
            "network" -> serverOr("account.error.network")
            "bad_response" -> serverOr("account.error.bad_response")
            else -> when {
                statusCode == null -> serverOr("account.error.request_failed")
                statusCode == 400 || statusCode == 422 -> serverOr("account.error.bad_request")
                statusCode == 401 -> s["account.error.unauthorized"]
                statusCode == 403 -> serverOr("account.error.forbidden")
                statusCode == 404 -> serverOr("account.error.not_found")
                statusCode == 409 -> serverOr("account.error.conflict")
                statusCode == 429 -> rateLimit(errorCode)
                statusCode in 500..599 -> s.format("account.error.server_status", statusCode)
                else -> serverOr("account.error.request_failed_http", statusCode)
            }
        }
    }

    companion object {
        private val USERNAME_PATTERN = Regex("^[\\p{L}\\p{N}._-]{3,32}$")
    }
}
