package com.muify.app.i18n.strings

/** Translation table for account. Keys use the `account.*` prefix (or a feature prefix). */
internal val accountStrings: Map<String, Pair<String, String>> = mapOf(
    // Plan names
    "account.plan.free" to l10n("رایگان", "Free"),
    "account.plan.member" to l10n("اشتراک پریمیوم", "Premium"),

    // Screen chrome
    "account.title" to l10n("حساب کاربری", "Account"),
    "account.cloud_account" to l10n("حساب Muify Cloud", "Muify Cloud account"),
    "account.mode.sign_in" to l10n("ورود", "Sign in"),
    "account.mode.create" to l10n("ساخت حساب", "Create account"),

    // Signed out intro and actions
    "account.signed_out.subtitle" to l10n(
        "برای همگام‌سازی کتابخانه و پخش صدای ابری وارد شوید.",
        "Sign in to sync your library and stream cloud audio.",
    ),
    "account.session_expired_detail" to l10n(
        "نشست شما منقضی شد. دوباره وارد شوید تا اشتراک و مصرف امروز به‌روز شود.",
        "Your session expired. Sign in again to refresh your plan and usage.",
    ),
    "account.continue_google" to l10n("ادامه با گوگل", "Continue with Google"),
    "account.google_hint" to l10n(
        "برای اتصال این دستگاه، گوگل را در مرورگر باز می‌کند.",
        "Opens Google in your browser to link this device.",
    ),
    "account.google_disabled_hint" to l10n(
        "ورود با گوگل در حال حاضر غیرفعال است. با نام کاربری و رمز عبور وارد شوید.",
        "Google sign-in is currently disabled. Use your username and password.",
    ),
    "account.or_email" to l10n("یا با نام کاربری و رمز عبور", "or with username and password"),
    "account.have_account" to l10n("از قبل حساب دارید؟", "Already have an account?"),
    "account.new_to_cloud" to l10n("تازه به Muify Cloud آمده‌اید؟", "New to Muify Cloud?"),

    // Fields
    "account.field.display_name" to l10n("نام نمایشی (اختیاری)", "Display name (optional)"),
    "account.field.username" to l10n("نام کاربری", "Username"),
    "account.field.username_or_email" to l10n("نام کاربری", "Username"),
    "account.field.email" to l10n("ایمیل", "Email"),
    "account.field.password" to l10n("رمز عبور", "Password"),
    "account.field.password_confirm" to l10n("تکرار رمز عبور", "Confirm password"),
    "account.field.password_min" to l10n(
        "رمز عبور (حداقل %1\$d نویسه)",
        "Password (at least %1\$d characters)",
    ),
    "account.field.show" to l10n("نمایش", "Show"),
    "account.field.hide" to l10n("پنهان", "Hide"),

    // Inline form validation
    "account.error.username_required" to l10n("نام کاربری خود را وارد کنید.", "Enter your username."),
    "account.error.username_invalid" to l10n(
        "نام کاربری باید ۳ تا ۳۲ نویسه باشد و فقط حروف، عدد و . _ - داشته باشد.",
        "Username must be 3-32 characters using letters, numbers, or . _ -.",
    ),
    "account.error.username_taken" to l10n(
        "این نام کاربری قبلاً گرفته شده است. نام دیگری انتخاب کنید.",
        "That username is already taken. Try another one.",
    ),
    "account.error.email_required" to l10n("ایمیل خود را وارد کنید.", "Enter your email address."),
    "account.error.email_invalid" to l10n("یک ایمیل معتبر وارد کنید.", "Enter a valid email address."),
    "account.error.password_required" to l10n("رمز عبور خود را وارد کنید.", "Enter your password."),
    "account.error.password_confirm_required" to l10n("تکرار رمز عبور را وارد کنید.", "Confirm your password."),
    "account.error.password_mismatch" to l10n("رمز عبور و تکرار آن یکسان نیستند.", "Passwords do not match."),
    "account.error.password_too_short" to l10n(
        "رمز عبور باید حداقل %1\$d نویسه باشد.",
        "Password must be at least %1\$d characters.",
    ),
    "account.error.captcha_answer_required" to l10n("به پرسش امنیتی پاسخ دهید.", "Answer the captcha question."),
    "account.error.captcha_loading" to l10n(
        "پرسش امنیتی هنوز در حال بارگذاری است. لحظه‌ای دیگر دوباره تلاش کنید.",
        "Captcha is still loading. Try again in a moment.",
    ),

    // Loading states
    "account.loading_captcha" to l10n("در حال بارگذاری پرسش امنیتی…", "Loading captcha…"),
    "account.creating" to l10n("در حال ساخت حساب…", "Creating account…"),
    "account.signing_in" to l10n("در حال ورود…", "Signing in…"),
    "account.waiting_cloud" to l10n("در انتظار Muify Cloud…", "Waiting for Muify Cloud…"),

    // Captcha block
    "account.captcha.title" to l10n("تأیید انسانی", "Human check"),
    "account.captcha.loading" to l10n("در حال بارگذاری پرسش…", "Loading question…"),
    "account.captcha.unavailable" to l10n("پرسش امنیتی در دسترس نیست", "Captcha unavailable"),
    "account.captcha.new_question" to l10n("پرسش جدید", "New question"),
    "account.captcha.answer" to l10n("پاسخ", "Answer"),

    // Device-link sign-in
    "account.device.title" to l10n("ورود را در وب کامل کنید", "Finish signing in on the web"),
    "account.device.instructions" to l10n(
        "این کد را در صفحه Muify Cloud که در مرورگر باز شده وارد کنید:",
        "Enter this code on the Muify Cloud page opened in your browser:",
    ),
    "account.device.waiting" to l10n("در انتظار تأیید…", "Waiting for approval…"),
    "account.device.open_browser" to l10n("باز کردن دوباره مرورگر", "Open browser again"),

    // Server settings card
    "account.server.settings" to l10n("تنظیمات سرور", "Server settings"),
    "account.server.section" to l10n("سرور ابری", "Cloud server"),
    "account.server.title" to l10n("سرور Muify Cloud", "Muify Cloud server"),
    "account.server.description" to l10n(
        "حساب‌ها و همگام‌سازی از این سرور استفاده می‌کنند. به‌جز توسعه روی localhost، HTTPS الزامی است.",
        "Accounts and sync use this server. HTTPS is required except for localhost development.",
    ),
    "account.server.invalid_url_short" to l10n(
        "یک نشانی سرور ابری معتبر وارد کنید.",
        "Enter a valid cloud server URL.",
    ),
    "account.server.save" to l10n("ذخیره سرور", "Save server"),

    // Usage and plan
    "account.usage.today" to l10n("مصرف امروز", "Usage today"),
    "account.usage.streams" to l10n("پخش آنلاین", "Streams"),
    "account.usage.downloads" to l10n("دانلود‌ها", "Downloads"),
    "account.usage.download_data" to l10n("حجم دانلود", "Download data"),
    "account.refreshing" to l10n("در حال تازه‌سازی…", "Refreshing…"),
    "account.sign_out" to l10n("خروج از حساب", "Sign out"),

    // Account manager errors and notices
    "account.error.email_taken" to l10n(
        "حسابی با این ایمیل از قبل وجود دارد. به‌جای آن وارد شوید.",
        "An account with this email already exists. Sign in instead.",
    ),
    "account.error.weak_password" to l10n("رمز عبور قوی‌تری انتخاب کنید.", "Choose a stronger password."),
    "account.error.captcha_invalid" to l10n(
        "پاسخ پرسش امنیتی نادرست بود. دوباره تلاش کنید.",
        "That captcha answer was incorrect. Try again.",
    ),
    "account.error.captcha_required" to l10n(
        "برای ادامه، پرسش امنیتی را پاسخ دهید.",
        "Complete the captcha to continue.",
    ),
    "account.error.captcha_required_notice" to l10n(
        "برای ادامه، پرسش امنیتی را پاسخ دهید.",
        "Enter the captcha to continue.",
    ),
    "account.error.invalid_credentials" to l10n("نام کاربری یا رمز عبور اشتباه است.", "Incorrect username or password."),
    "account.error.account_suspended" to l10n("این حساب تعلیق شده است.", "This account is suspended."),
    "account.error.unauthorized" to l10n(
        "نشست شما منقضی شده است. دوباره وارد شوید.",
        "Your session has expired. Sign in again.",
    ),
    "account.error.session_expired" to l10n(
        "نشست شما منقضی شد. دوباره وارد شوید.",
        "Your session expired. Sign in again.",
    ),
    "account.error.google_unavailable" to l10n(
        "ورود با گوگل در حال حاضر در دسترس نیست.",
        "Google sign-in isn't available right now.",
    ),
    "account.error.device_expired" to l10n(
        "اعتبار این کد ورود تمام شده است. برای دریافت کد جدید دوباره شروع کنید.",
        "This sign-in code has expired. Start again for a new code.",
    ),
    "account.error.device_code_expired" to l10n(
        "اعتبار این کد ورود تمام شده است. برای دریافت کد جدید دوباره شروع کنید.",
        "This sign-in code expired. Start again for a new code.",
    ),
    "account.error.rate_limited_retry" to l10n(
        "تلاش‌های زیادی انجام شد. %1\$d ثانیه دیگر دوباره تلاش کنید.",
        "Too many attempts. Try again in %1\$ds.",
    ),
    "account.error.rate_limited" to l10n(
        "تلاش‌های زیادی انجام شد. کمی صبر کنید و دوباره تلاش کنید.",
        "Too many attempts. Wait a moment and try again.",
    ),
    "account.error.daily_stream_limit" to l10n(
        "به محدودیت پخش امروز رسیده‌اید. نیمه‌شب بازنشانی می‌شود.",
        "You’ve reached today’s streaming limit. It resets at midnight.",
    ),
    "account.error.daily_download_limit" to l10n(
        "به محدودیت دانلود امروز رسیده‌اید. نیمه‌شب بازنشانی می‌شود.",
        "You’ve reached today’s download limit. It resets at midnight.",
    ),
    "account.error.daily_request_limit" to l10n(
        "به محدودیت درخواست امروز رسیده‌اید. نیمه‌شب بازنشانی می‌شود.",
        "You’ve reached today’s request limit. It resets at midnight.",
    ),
    "account.error.server_busy" to l10n(
        "سرور اکنون شلوغ است. کمی بعد دوباره تلاش کنید.",
        "Too many attempts. Wait a moment and try again.",
    ),
    "account.error.bad_request" to l10n("درخواست انجام نشد.", "The request couldn't be completed."),
    "account.error.forbidden" to l10n(
        "این حساب در حال حاضر اجازه انجام این کار را ندارد.",
        "This account can't do that right now.",
    ),
    "account.error.plan_required" to l10n(
        "این قابلیت به اشتراک پریمیوم نیاز دارد.",
        "This feature needs a Premium subscription.",
    ),
    "account.error.download_quota" to l10n(
        "سهمیهٔ دانلود شما تمام شده است.",
        "Your download allowance is used up.",
    ),
    "account.error.not_found" to l10n(
        "منبع حساب کاربری درخواستی پیدا نشد.",
        "The requested account resource wasn't found.",
    ),
    "account.error.conflict" to l10n(
        "این حساب از قبل وجود دارد.",
        "That account already exists.",
    ),
    "account.error.server_status" to l10n(
        "Muify Cloud مشکلی داشت (HTTP %1\$d). بعداً دوباره تلاش کنید.",
        "Muify Cloud had a problem (HTTP %1\$d). Try again later.",
    ),
    "account.error.request_failed_http" to l10n(
        "درخواست Muify Cloud ناموفق بود (HTTP %1\$d).",
        "Muify Cloud request failed (HTTP %1\$d).",
    ),
    "account.error.request_failed" to l10n("درخواست Muify Cloud ناموفق بود.", "Muify Cloud request failed."),
    "account.error.network" to l10n(
        "به Muify Cloud دسترسی پیدا نشد. اتصال خود را بررسی کنید.",
        "Couldn't reach Muify Cloud. Check your connection.",
    ),
    "account.error.bad_response" to l10n(
        "پاسخ غیرمنتظره‌ای از Muify Cloud دریافت شد.",
        "Muify Cloud sent an unexpected response.",
    ),
    "account.error.insecure_url" to l10n(
        "حساب‌های ابری به نشانی سرور https:// نیاز دارند. HTTP فقط برای توسعه روی localhost مجاز است.",
        "Cloud accounts require an https:// server URL. HTTP is only allowed for localhost development.",
    ),
    "account.error.invalid_url" to l10n(
        "یک نشانی سرور ابری معتبر وارد کنید، برای مثال https://cloud.example.com.",
        "Enter a valid cloud server URL, for example https://cloud.example.com.",
    ),
    "account.error.unreachable" to l10n(
        "به Muify Cloud دسترسی پیدا نشد. اتصال خود را بررسی کنید و دوباره تلاش کنید.",
        "Couldn't reach Muify Cloud. Check your connection and try again.",
    ),
    "account.error.device_start_failed" to l10n(
        "Muify Cloud ورود با دستگاه را شروع نکرد.",
        "Muify Cloud didn't start the device sign-in.",
    ),
    "account.error.session_token_missing" to l10n(
        "Muify Cloud توکن نشست را برنگرداند.",
        "Muify Cloud didn't return a session token.",
    ),
    "account.error.device_flow_failed" to l10n(
        "ورود از طریق مرورگر کامل نشد. اتصال خود را بررسی کنید و دوباره تلاش کنید.",
        "Couldn't finish browser sign-in. Check your connection and try again.",
    ),
    "account.error.captcha_invalid_response" to l10n(
        "Muify Cloud پرسش امنیتی نامعتبری فرستاد. دوباره تلاش کنید.",
        "Muify Cloud sent an invalid captcha. Try again.",
    ),
    "account.error.captcha_load_failed" to l10n(
        "پرسش امنیتی بارگذاری نشد. اتصال خود را بررسی کنید و دوباره تلاش کنید.",
        "Couldn't load the captcha. Check your connection and try again.",
    ),
    "account.error.server_url_invalid" to l10n(
        "یک نشانی سرور ابری معتبر وارد کنید. حساب‌ها به https:// نیاز دارند (HTTP فقط برای توسعه روی localhost مجاز است).",
        "Enter a valid cloud server URL. Accounts require https:// (HTTP is only allowed for localhost development).",
    ),
)
