package com.muify.app.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muify.app.cloud.AccountDefaults
import com.muify.app.cloud.AccountPlan
import com.muify.app.cloud.AccountState
import com.muify.app.cloud.AccountUserDto
import com.muify.app.cloud.DeviceLinkState
import com.muify.app.cloud.displayLabel
import com.muify.app.i18n.AppLanguage
import com.muify.app.i18n.AppStrings
import com.muify.app.i18n.LocalStrings
import com.muify.app.i18n.stringsFor
import com.muify.app.ui.MuifyViewModel
import com.muify.app.ui.components.MuifyBrandMark
import com.muify.app.ui.components.MuifyPillButton
import com.muify.app.ui.components.MuifyTextButton
import com.muify.app.ui.components.ScreenTopBar
import com.muify.app.ui.sheets.MuifyTextField
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyType
import com.muify.app.ui.util.formatBytes

private enum class AccountMode(val labelKey: String) {
    SIGN_IN("account.mode.sign_in"),
    CREATE("account.mode.create"),
}

private val EMAIL_PATTERN = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")

@Composable
fun AccountScreen(
    vm: MuifyViewModel,
    onBack: () -> Unit,
) {
    val library by vm.library.collectAsStateWithLifecycle()
    val accountState by vm.accountState.collectAsStateWithLifecycle()
    val config by vm.accountConfig.collectAsStateWithLifecycle()
    val captcha by vm.accountCaptcha.collectAsStateWithLifecycle()
    val notice by vm.accountNotice.collectAsStateWithLifecycle()
    val deviceLink by vm.deviceLinkState.collectAsStateWithLifecycle()

    var lastSignedIn by remember { mutableStateOf<AccountState.SignedIn?>(null) }
    LaunchedEffect(accountState) {
        when (val state = accountState) {
            is AccountState.SignedIn -> lastSignedIn = state
            AccountState.SignedOut, AccountState.SessionExpired -> lastSignedIn = null
            else -> Unit
        }
    }
    LaunchedEffect(Unit) { vm.refreshAccountConfig() }

    val loading = accountState is AccountState.Loading
    val deviceWaiting = deviceLink as? DeviceLinkState.Waiting
    val showSignedIn = accountState is AccountState.SignedIn ||
        (lastSignedIn != null && (loading || accountState is AccountState.Error))
    val signedIn = (accountState as? AccountState.SignedIn) ?: lastSignedIn
    val s = LocalStrings.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MuifyColors.Base),
    ) {
        ScreenTopBar(title = s["account.title"], onBack = onBack)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (showSignedIn && signedIn != null) {
                item(key = "signed-in") {
                    SignedInView(
                        state = signedIn,
                        loading = loading,
                        errorMessage = (accountState as? AccountState.Error)?.message,
                        notice = notice,
                        onRefresh = vm::refreshAccountMe,
                        onSignOut = vm::accountLogout,
                    )
                }
            } else {
                item(key = "signed-out") {
                    SignedOutView(
                        vm = vm,
                        state = accountState,
                        minPasswordLength = config.effectiveMinPasswordLength,
                        captchaId = captcha?.id,
                        captchaPrompt = captcha?.prompt,
                        notice = notice,
                        loading = loading,
                        deviceWaiting = deviceWaiting,
                    )
                }
            }
            item(key = "server") {
                ServerSettingsCard(
                    vm = vm,
                    currentBaseUrl = library.cloud.baseUrl.ifBlank { AccountDefaults.DEFAULT_BASE_URL },
                    loading = loading,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Signed in
// ---------------------------------------------------------------------------------------------

@Composable
private fun SignedInView(
    state: AccountState.SignedIn,
    loading: Boolean,
    errorMessage: String?,
    notice: String?,
    onRefresh: () -> Unit,
    onSignOut: () -> Unit,
) {
    val s = LocalStrings.current
    val displayName = state.user.effectiveDisplayName
    SettingsCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(MuifyColors.GreenBright, MuifyColors.GreenPressed),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                MuifyBrandMark(size = 30.dp)
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                if (displayName.isNotBlank()) {
                    Text(
                        text = displayName,
                        style = MuifyType.RowTitle,
                        color = MuifyColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(1.dp))
                }
                Text(
                    text = state.email.ifBlank { state.user.email }.ifBlank { s["account.cloud_account"] },
                    style = if (displayName.isNotBlank()) MuifyType.BodySmall else MuifyType.RowTitle,
                    color = if (displayName.isNotBlank()) MuifyColors.TextSecondary else MuifyColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            PlanBadge(state.plan)
        }
        val message = errorMessage ?: notice
        if (!message.isNullOrBlank() && !loading) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = message,
                style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                color = if (errorMessage != null) MuifyColors.Error else MuifyColors.TextSecondary,
            )
        }
    }

    SettingsSectionLabel(s["account.usage.today"])
    SettingsCard {
        UsageRow(
            label = s["account.usage.streams"],
            value = state.usage.streamsUsed.toString(),
        )
        Spacer(Modifier.height(14.dp))
        UsageRow(
            label = s["account.usage.downloads"],
            value = state.usage.downloadsUsed.toString(),
        )
        if (state.plan == AccountPlan.MEMBER || state.usage.downloadQuotaBytes != null) {
            Spacer(Modifier.height(14.dp))
            UsageRow(
                label = s["account.usage.download_data"],
                value = formatBytes(state.usage.downloadBytes),
            )
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MuifyPillButton(
            text = if (loading) s["account.refreshing"] else s["common.refresh"],
            onClick = onRefresh,
            enabled = !loading,
            leadingIcon = Icons.Rounded.Refresh,
        )
        MuifyTextButton(
            text = s["account.sign_out"],
            onClick = onSignOut,
            enabled = !loading,
            color = MuifyColors.Error,
        )
    }
}

@Composable
private fun PlanBadge(plan: AccountPlan) {
    val s = LocalStrings.current
    val member = plan == AccountPlan.MEMBER
    val shape = RoundedCornerShape(50)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (member) MuifyColors.GreenTint else MuifyColors.WhiteOverlay12)
            .border(
                width = 1.dp,
                color = if (member) MuifyColors.Green.copy(alpha = 0.55f) else MuifyColors.WhiteOverlay16,
                shape = shape,
            )
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = plan.displayLabel(s),
            style = MuifyType.Overline.copy(letterSpacing = 0.6.sp),
            color = if (member) MuifyColors.Green else MuifyColors.TextSecondary,
            maxLines = 1,
        )
    }
}

@Composable
private fun UsageRow(
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MuifyType.BodySmall.copy(fontWeight = FontWeight.Medium),
            color = MuifyColors.TextPrimary,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MuifyType.BodySmall.copy(fontWeight = FontWeight.SemiBold),
            color = MuifyColors.TextSecondary,
            maxLines = 1,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Signed out
// ---------------------------------------------------------------------------------------------

@Composable
private fun SignedOutView(
    vm: MuifyViewModel,
    state: AccountState,
    minPasswordLength: Int,
    captchaId: String?,
    captchaPrompt: String?,
    notice: String?,
    loading: Boolean,
    deviceWaiting: DeviceLinkState.Waiting?,
) {
    val s = LocalStrings.current
    var mode by remember { mutableStateOf(AccountMode.SIGN_IN) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var captchaAnswer by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var emailError by remember { mutableStateOf<String?>(null) }
    var passwordError by remember { mutableStateOf<String?>(null) }
    var captchaError by remember { mutableStateOf<String?>(null) }

    val stateCaptcha = state as? AccountState.CaptchaRequired
    val needsCaptcha = mode == AccountMode.CREATE || stateCaptcha != null
    val activeCaptchaId = stateCaptcha?.id ?: captchaId
    val activeCaptchaPrompt = stateCaptcha?.prompt ?: captchaPrompt

    LaunchedEffect(activeCaptchaId) {
        captchaAnswer = ""
        captchaError = null
    }
    LaunchedEffect(mode) {
        if (mode == AccountMode.CREATE && activeCaptchaId == null && !loading) {
            vm.refreshAccountCaptcha()
        }
    }

    fun switchMode(next: AccountMode) {
        if (next == mode || loading || deviceWaiting != null) return
        emailError = null
        passwordError = null
        captchaError = null
        mode = next
        if (next == AccountMode.CREATE) {
            vm.clearAccountNotice()
            if (activeCaptchaId == null) vm.refreshAccountCaptcha()
        } else {
            vm.clearAccountCaptcha()
            vm.clearAccountNotice()
        }
    }

    fun submit() {
        val cleanEmail = email.trim()
        emailError = when {
            cleanEmail.isBlank() -> s["account.error.email_required"]
            !EMAIL_PATTERN.matches(cleanEmail) -> s["account.error.email_invalid"]
            else -> null
        }
        passwordError = when {
            password.isEmpty() -> s["account.error.password_required"]
            mode == AccountMode.CREATE && password.length < minPasswordLength ->
                s.format("account.error.password_too_short", minPasswordLength)
            else -> null
        }
        captchaError = if (needsCaptcha && captchaAnswer.isBlank()) {
            s["account.error.captcha_answer_required"]
        } else {
            null
        }
        if (emailError != null || passwordError != null || captchaError != null) return
        if (mode == AccountMode.CREATE) {
            val id = activeCaptchaId
            if (id.isNullOrBlank()) {
                captchaError = s["account.error.captcha_loading"]
                return
            }
            vm.accountRegister(
                email = cleanEmail,
                password = password,
                captchaId = id,
                captchaAnswer = captchaAnswer.trim(),
                displayName = displayName.trim().takeIf { it.isNotEmpty() },
            )
        } else {
            vm.accountLogin(
                email = cleanEmail,
                password = password,
                captchaId = if (stateCaptcha != null) activeCaptchaId else null,
                captchaAnswer = if (stateCaptcha != null) captchaAnswer.trim() else null,
            )
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(MuifyColors.GreenBright, MuifyColors.GreenPressed),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    MuifyBrandMark(size = 24.dp)
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = s["account.cloud_account"],
                        style = MuifyType.RowTitle,
                        color = MuifyColors.TextPrimary,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = s["account.signed_out.subtitle"],
                        style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                        color = MuifyColors.TextSecondary,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            if (deviceWaiting == null) {
                AccountModeToggle(mode = mode, enabled = !loading, onSelect = ::switchMode)
            }
        }

        if (state is AccountState.SessionExpired) {
            NoticeBanner(
                text = s["account.session_expired_detail"],
                color = MuifyColors.Warning,
            )
        }
        val serverError = (state as? AccountState.Error)?.message
        if (!serverError.isNullOrBlank()) {
            NoticeBanner(text = serverError, color = MuifyColors.Error)
        } else if (notice != null && state is AccountState.CaptchaRequired && notice.isNotBlank()) {
            NoticeBanner(text = notice, color = MuifyColors.Error)
        }

        if (deviceWaiting != null) {
            DeviceLinkCard(
                waiting = deviceWaiting,
                onCancel = vm::cancelAccountDeviceFlow,
            )
        } else {
            MuifyPillButton(
                text = s["account.continue_google"],
                onClick = vm::startAccountDeviceFlow,
                modifier = Modifier.fillMaxWidth(),
                enabled = !loading,
            )
            Text(
                text = s["account.google_hint"],
                style = MuifyType.Caption,
                color = MuifyColors.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f).height(1.dp).background(MuifyColors.Divider))
                Text(
                    text = s["account.or_email"],
                    style = MuifyType.Caption,
                    color = MuifyColors.TextSecondary,
                    modifier = Modifier.padding(horizontal = 10.dp),
                )
                Box(Modifier.weight(1f).height(1.dp).background(MuifyColors.Divider))
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (mode == AccountMode.CREATE) {
                    MuifyTextField(
                        value = displayName,
                        onValueChange = { displayName = it },
                        placeholder = s["account.field.display_name"],
                        enabled = !loading,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Text,
                            imeAction = ImeAction.Next,
                        ),
                    )
                }
                MuifyTextField(
                    value = email,
                    onValueChange = {
                        email = it
                        if (emailError != null) emailError = null
                    },
                    placeholder = s["account.field.email"],
                    enabled = !loading,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Next,
                    ),
                )
                FieldError(emailError)
                MuifyTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        if (passwordError != null) passwordError = null
                    },
                    placeholder = if (mode == AccountMode.CREATE) {
                        s.format("account.field.password_min", minPasswordLength)
                    } else {
                        s["account.field.password"]
                    },
                    enabled = !loading,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = if (needsCaptcha) ImeAction.Next else ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    visualTransformation = if (showPassword) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        FieldTrailingAction(
                            text = if (showPassword) s["account.field.hide"] else s["account.field.show"],
                            enabled = !loading,
                            onClick = { showPassword = !showPassword },
                        )
                    },
                )
                FieldError(passwordError)

                if (needsCaptcha) {
                    CaptchaBlock(
                        prompt = activeCaptchaPrompt,
                        answer = captchaAnswer,
                        onAnswerChange = {
                            captchaAnswer = it
                            if (captchaError != null) captchaError = null
                        },
                        enabled = !loading,
                        loading = loading && activeCaptchaPrompt == null,
                        error = captchaError,
                        onRefresh = vm::refreshAccountCaptcha,
                    )
                }

                Spacer(Modifier.height(2.dp))
                MuifyPillButton(
                    text = when {
                        loading && mode == AccountMode.CREATE && activeCaptchaPrompt == null ->
                            s["account.loading_captcha"]
                        loading -> if (mode == AccountMode.CREATE) {
                            s["account.creating"]
                        } else {
                            s["account.signing_in"]
                        }
                        mode == AccountMode.CREATE -> s["account.mode.create"]
                        else -> s["account.mode.sign_in"]
                    },
                    onClick = ::submit,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !loading,
                )
                if (loading) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MuifyColors.Green,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (needsCaptcha && activeCaptchaPrompt == null) {
                                s["account.loading_captcha"]
                            } else {
                                s["account.waiting_cloud"]
                            },
                            style = MuifyType.Caption,
                            color = MuifyColors.TextSecondary,
                        )
                    }
                }
            }

            if (mode == AccountMode.CREATE) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = s["account.have_account"],
                        style = MuifyType.Caption,
                        color = MuifyColors.TextSecondary,
                    )
                    MuifyTextButton(
                        text = s["account.mode.sign_in"],
                        onClick = { switchMode(AccountMode.SIGN_IN) },
                        enabled = !loading,
                    )
                }
            } else if (mode == AccountMode.SIGN_IN) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = s["account.new_to_cloud"],
                        style = MuifyType.Caption,
                        color = MuifyColors.TextSecondary,
                    )
                    MuifyTextButton(
                        text = s["account.mode.create"],
                        onClick = { switchMode(AccountMode.CREATE) },
                        enabled = !loading,
                    )
                }
            }
        }
    }
}

@Composable
private fun AccountModeToggle(
    mode: AccountMode,
    enabled: Boolean,
    onSelect: (AccountMode) -> Unit,
) {
    val s = LocalStrings.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(MuifyColors.Tile)
            .padding(4.dp),
    ) {
        AccountMode.entries.forEach { option ->
            val selected = option == mode
            val interactionSource = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 40.dp)
                    .clip(CircleShape)
                    .background(if (selected) MuifyColors.TextPrimary else Color.Transparent)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = ripple(color = if (selected) Color.Black else Color.White),
                        enabled = enabled,
                        role = Role.Tab,
                        onClick = { onSelect(option) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = s[option.labelKey],
                    style = MuifyType.Button.copy(letterSpacing = 0.2.sp),
                    color = if (selected) MuifyColors.TextInverse else MuifyColors.TextSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun CaptchaBlock(
    prompt: String?,
    answer: String,
    onAnswerChange: (String) -> Unit,
    enabled: Boolean,
    loading: Boolean,
    error: String?,
    onRefresh: () -> Unit,
) {
    val s = LocalStrings.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MuifyColors.Tile)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = s["account.captcha.title"],
                    style = MuifyType.Overline,
                    color = MuifyColors.TextSecondary,
                )
                Spacer(Modifier.height(4.dp))
                if (loading) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = MuifyColors.Green,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = s["account.captcha.loading"],
                            style = MuifyType.BodySmall,
                            color = MuifyColors.TextSecondary,
                        )
                    }
                } else {
                    Text(
                        text = prompt?.takeIf { it.isNotBlank() } ?: s["account.captcha.unavailable"],
                        style = MuifyType.Greeting.copy(fontSize = 17.sp),
                        color = MuifyColors.TextPrimary,
                    )
                }
            }
            MuifyTextButton(
                text = s["account.captcha.new_question"],
                onClick = onRefresh,
                enabled = enabled,
            )
        }
        MuifyTextField(
            value = answer,
            onValueChange = onAnswerChange,
            placeholder = s["account.captcha.answer"],
            enabled = enabled,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
            ),
        )
        FieldError(error)
    }
}

@Composable
private fun DeviceLinkCard(
    waiting: DeviceLinkState.Waiting,
    onCancel: () -> Unit,
) {
    val s = LocalStrings.current
    val uriHandler = LocalUriHandler.current
    SettingsCard {
        Text(
            text = s["account.device.title"],
            style = MuifyType.RowTitle,
            color = MuifyColors.TextPrimary,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = s["account.device.instructions"],
            style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
            color = MuifyColors.TextSecondary,
        )
        Spacer(Modifier.height(12.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(MuifyColors.Tile)
                .padding(vertical = 14.dp, horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = formatUserCode(waiting.userCode),
                style = MuifyType.HeroTitle.copy(
                    fontSize = 26.sp,
                    letterSpacing = 3.sp,
                    fontWeight = FontWeight.ExtraBold,
                ),
                color = MuifyColors.TextPrimary,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = MuifyColors.Green,
            )
            Text(
                text = s["account.device.waiting"],
                style = MuifyType.BodySmall.copy(fontSize = 13.sp),
                color = MuifyColors.TextSecondary,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = waiting.verificationUrl,
            style = MuifyType.Caption,
            color = MuifyColors.Info,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = { runCatching { uriHandler.openUri(waiting.verificationUrl) } },
            ),
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            MuifyTextButton(
                text = s["account.device.open_browser"],
                onClick = { runCatching { uriHandler.openUri(waiting.verificationUrl) } },
            )
            Spacer(Modifier.weight(1f))
            MuifyTextButton(
                text = s["common.cancel"],
                onClick = onCancel,
                color = MuifyColors.Error,
            )
        }
    }
}

private fun formatUserCode(code: String): String {
    val clean = code.trim()
    if (clean.length <= 4) return clean
    val mid = (clean.length + 1) / 2
    return "${clean.substring(0, mid)}-${clean.substring(mid)}"
}

@Composable
private fun ServerSettingsCard(
    vm: MuifyViewModel,
    currentBaseUrl: String,
    loading: Boolean,
) {
    val s = LocalStrings.current
    val notice by vm.accountNotice.collectAsStateWithLifecycle()
    var expanded by remember { mutableStateOf(false) }
    var urlInput by remember(currentBaseUrl) { mutableStateOf(currentBaseUrl) }
    var serverError by remember { mutableStateOf<String?>(null) }

    if (!expanded) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            MuifyTextButton(
                text = s["account.server.settings"],
                onClick = {
                    urlInput = currentBaseUrl
                    serverError = null
                    expanded = true
                },
                enabled = !loading,
            )
        }
        return
    }
    SettingsSectionLabel(s["account.server.section"])
    SettingsCard {
        Text(
            text = s["account.server.title"],
            style = MuifyType.RowTitle,
            color = MuifyColors.TextPrimary,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = s["account.server.description"],
            style = MuifyType.Caption,
            color = MuifyColors.TextSecondary,
        )
        Spacer(Modifier.height(10.dp))
        MuifyTextField(
            value = urlInput,
            onValueChange = {
                urlInput = it
                serverError = null
            },
            placeholder = "https://cloud.example.com",
            enabled = !loading,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(
                onDone = {
                    if (vm.saveAccountServerUrl(urlInput)) {
                        expanded = false
                    } else {
                        serverError = vm.accountNotice.value ?: s["account.server.invalid_url_short"]
                    }
                },
            ),
        )
        val error = serverError ?: notice?.takeIf { isServerUrlNotice(it) }
        if (!error.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = error,
                style = MuifyType.Caption,
                color = MuifyColors.Error,
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MuifyPillButton(
                text = s["account.server.save"],
                onClick = {
                    if (vm.saveAccountServerUrl(urlInput)) {
                        expanded = false
                    } else {
                        serverError = vm.accountNotice.value ?: s["account.server.invalid_url_short"]
                    }
                },
                enabled = !loading,
            )
            MuifyTextButton(
                text = s["common.cancel"],
                onClick = {
                    expanded = false
                    urlInput = currentBaseUrl
                    serverError = null
                },
                enabled = !loading,
            )
        }
    }
}

/** True when [text] is the localized server-URL notice emitted by AccountManager.setBaseUrl. */
private fun isServerUrlNotice(text: String?): Boolean {
    if (text == null) return false
    return text == stringsFor(AppLanguage.FA)["account.error.server_url_invalid"] ||
        text == stringsFor(AppLanguage.EN)["account.error.server_url_invalid"]
}

@Composable
private fun NoticeBanner(text: String, color: Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(
            text = text,
            style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
            color = color,
        )
    }
}

@Composable
private fun FieldError(error: String?) {
    if (error.isNullOrBlank()) return
    Text(
        text = error,
        style = MuifyType.Caption,
        color = MuifyColors.Error,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

@Composable
private fun FieldTrailingAction(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .heightIn(min = 36.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = Color.White),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MuifyType.Caption.copy(fontWeight = FontWeight.SemiBold),
            color = if (enabled) MuifyColors.TextSecondary else MuifyColors.TextDisabled,
            maxLines = 1,
        )
    }
}
