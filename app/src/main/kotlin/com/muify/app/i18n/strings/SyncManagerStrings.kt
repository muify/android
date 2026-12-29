package com.muify.app.i18n.strings

/** Translation table used by background managers and notifications. */
internal val syncManagerStrings: Map<String, Pair<String, String>> = mapOf(
    // ---------------------------------------------------------------------------------------------
    // Folder sync
    // ---------------------------------------------------------------------------------------------
    "folder.already_running.verify" to l10n(
        "بررسی پوشه از قبل در حال اجراست",
        "Folder verification is already running",
    ),
    "folder.already_running.sync" to l10n(
        "همگام‌سازی پوشه از قبل در حال اجراست",
        "Folder sync is already running",
    ),
    "folder.none_synced" to l10n(
        "هنوز پوشه‌ای از گوشی همگام نشده است",
        "No synced phone folders yet",
    ),
    "folder.sync.failed" to l10n("همگام‌سازی پوشه ناموفق بود", "Folder sync failed"),
    "folder.sync.failed_reason" to l10n(
        "همگام‌سازی پوشه ناموفق بود: %1\$s",
        "Folder sync failed: %1\$s",
    ),
    "folder.unknown_error" to l10n("خطای ناشناخته", "unknown error"),
    "folder.access_lost" to l10n(
        "دسترسی به پوشه از دست رفت. آن را حذف کنید و دوباره پوشه را انتخاب کنید.",
        "Folder access was lost. Remove it and choose the folder again.",
    ),
    "folder.error.named" to l10n("«%1\$s»: %2\$s", "“%1\$s”: %2\$s"),
    "folder.list_separator" to l10n("، ", ", "),
    "folder.errors_separator" to l10n("؛ ", "; "),

    // Folder sync run summary parts
    "folder.part.added" to l10n("%1\$d افزوده شد", "added %1\$d"),
    "folder.part.updated" to l10n("%1\$d به‌روزرسانی شد", "updated %1\$d"),
    "folder.part.removed" to l10n("%1\$d حذف شد", "removed %1\$d"),
    "folder.part.merged" to l10n("%1\$d تکراری ادغام شد", "merged %1\$d duplicates"),
    "folder.part.failed" to l10n("%1\$d ناموفق", "%1\$d failed"),

    // Folder sync run summary
    "folder.verify.head_single" to l10n("«%1\$s» بررسی شد", "Verified “%1\$s”"),
    "folder.verify.head_all" to l10n("محتوای پوشه بررسی شد", "Folder contents verified"),
    "folder.sync.head_single" to l10n("«%1\$s» همگام‌سازی شد", "Synced “%1\$s”"),
    "folder.sync.head_all" to l10n("همگام‌سازی پوشه‌ها", "Folder sync"),
    "folder.summary.up_to_date" to l10n("%1\$s — به‌روز است", "%1\$s — up to date"),
    "folder.summary.with_changes" to l10n("%1\$s — %2\$s", "%1\$s — %2\$s"),
    "folder.summary.unchanged_files" to l10n(" (%1\$d فایل)", " (%1\$d files)"),
    "folder.summary.files_checked.one" to l10n(
        " · %1\$d فایل بررسی شد",
        " · %1\$d file checked",
    ),
    "folder.summary.files_checked.many" to l10n(
        " · %1\$d فایل بررسی شد",
        " · %1\$d files checked",
    ),
    "folder.summary.verify_failed" to l10n(
        " · %1\$d خوانده نشد",
        " · %1\$d couldn't be read",
    ),
    "folder.summary.with_errors" to l10n("%1\$s · %2\$s", "%1\$s · %2\$s"),

    // Folder sync persisted lastResult
    "folder.result.added" to l10n("%1\$d افزوده شد", "Added %1\$d"),
    "folder.result.updated" to l10n("%1\$d به‌روزرسانی شد", "Updated %1\$d"),
    "folder.result.removed" to l10n("%1\$d حذف شد", "Removed %1\$d"),
    "folder.result.merged" to l10n("%1\$d تکراری ادغام شد", "Merged %1\$d duplicates"),
    "folder.result.unreadable" to l10n("%1\$d خوانده نشد", "%1\$d unreadable"),
    "folder.result.unchanged" to l10n("%1\$d بدون تغییر", "%1\$d unchanged"),
    "folder.result.partial_scan" to l10n(
        "برخی پوشه‌ها خوانده نشدند",
        "some folders couldn't be read",
    ),
    "folder.result.up_to_date" to l10n("به‌روز است", "Up to date"),

    // ---------------------------------------------------------------------------------------------
    // Telegram sync
    // ---------------------------------------------------------------------------------------------
    "telegram.token.paste_first" to l10n(
        "ابتدا توکن ربات BotFather خود را جای‌گذاری کنید.",
        "Paste your BotFather bot token first.",
    ),
    "telegram.token.invalid_format" to l10n(
        "این شبیه توکن BotFather نیست. باید از رقم‌ها، یک دونقطه و بخش محرمانه تشکیل شود (مثلاً 123456789:AA…).",
        "That doesn't look like a BotFather token. It should be digits, a colon and the secret (for example 123456789:AA…).",
    ),
    "telegram.wait_for_sync_token" to l10n(
        "برای تغییر توکن، صبر کنید همگام‌سازی Telegram فعلی تمام شود.",
        "Wait for the current Telegram sync to finish before changing the token.",
    ),
    "telegram.wait_for_sync_server" to l10n(
        "برای تغییر سرور، صبر کنید همگام‌سازی Telegram فعلی تمام شود.",
        "Wait for the current Telegram sync to finish before changing the server.",
    ),
    "telegram.connected_sync" to l10n(
        "به %1\$s متصل شد. در حال همگام‌سازی فایل‌های Telegram…",
        "Connected to %1\$s. Syncing Telegram files…",
    ),
    "telegram.your_bot" to l10n("ربات شما", "your bot"),
    "telegram.invalid_server_url" to l10n(
        "نشانی معتبر سرور http(s) Bot API وارد کنید، مثلاً http://192.168.1.10:8081.",
        "Enter a valid http(s) Bot API server URL, for example http://192.168.1.10:8081.",
    ),
    "telegram.already_official_api" to l10n(
        "در حال استفاده از Bot API رسمی Telegram هستید (محدودیت ۲۰ مگابایتی فایل).",
        "Already using the official Telegram Bot API (20 MB file limit).",
    ),
    "telegram.already_local_api" to l10n(
        "در حال استفاده از سرور محلی Bot API در %1\$s هستید.",
        "Already using local Bot API server %1\$s.",
    ),
    "telegram.using_official_api" to l10n(
        "از Bot API رسمی Telegram استفاده می‌شود (محدودیت ۲۰ مگابایتی فایل).",
        "Using the official Telegram Bot API (20 MB file limit).",
    ),
    "telegram.using_local_api" to l10n(
        "از سرور محلی Bot API در %1\$s استفاده می‌شود (تا ۲ گیگابایت برای هر فایل).",
        "Using local Bot API server %1\$s (up to 2 GB per file).",
    ),
    "telegram.connect_bot_first" to l10n(
        "ابتدا توکن ربات Telegram را متصل کنید.",
        "Connect a Telegram bot token first.",
    ),
    "telegram.sync_already_running" to l10n(
        "همگام‌سازی Telegram از قبل در حال اجراست",
        "Telegram sync is already running",
    ),
    "telegram.not_connected" to l10n("هیچ ربات Telegram متصل نیست", "No Telegram bot is connected"),
    "telegram.disconnected" to l10n(
        "Telegram قطع شد — ترانه‌های همگام‌شده در کتابخانهٔ شما می‌مانند",
        "Telegram disconnected — synced songs stay in your library",
    ),

    // Telegram progress phases
    "telegram.phase.checking_bot" to l10n("بررسی ربات", "Checking bot"),
    "telegram.phase.downloading" to l10n("در حال دانلود", "Downloading"),
    "telegram.phase.importing" to l10n("در حال وارد کردن", "Importing"),
    "telegram.phase.reading_updates" to l10n("خواندن به‌روزرسانی‌ها", "Reading updates"),
    "telegram.phase.reading_more_updates" to l10n(
        "خواندن به‌روزرسانی‌های بیشتر",
        "Reading more updates",
    ),
    "telegram.phase.done" to l10n("انجام شد", "Done"),
    "telegram.phase.error" to l10n("خطا", "Error"),

    // Telegram progress messages
    "telegram.progress.connecting" to l10n(
        "در حال اتصال به Telegram…",
        "Connecting to Telegram…",
    ),
    "telegram.progress.retrying" to l10n("تلاش دوباره برای «%1\$s»…", "Retrying “%1\$s”…"),
    "telegram.progress.imported" to l10n("«%1\$s» وارد شد", "Imported “%1\$s”"),
    "telegram.progress.import_failed" to l10n(
        "وارد کردن «%1\$s» ممکن نشد",
        "Couldn't import “%1\$s”",
    ),
    "telegram.progress.pending_over_limit" to l10n(
        "«%1\$s» بیش از حد ۲ گیگابایتی Bot API است",
        "“%1\$s” is above the 2 GB Bot API limit",
    ),
    "telegram.progress.kept_over_20mb" to l10n(
        "«%1\$s» در انتظار ماند — بیش از ۲۰ مگابایت",
        "Kept “%1\$s” pending — over 20 MB",
    ),
    "telegram.progress.checking_new" to l10n(
        "در حال بررسی فایل‌های تازهٔ Telegram…",
        "Checking for new Telegram files…",
    ),
    "telegram.progress.checking_more" to l10n(
        "در حال بررسی به‌روزرسانی‌های بیشتر Telegram…",
        "Checking more Telegram updates…",
    ),
    "telegram.progress.downloading_files.one" to l10n(
        "در حال دانلود %1\$d فایل…",
        "Downloading %1\$d file…",
    ),
    "telegram.progress.downloading_files.many" to l10n(
        "در حال دانلود %1\$d فایل…",
        "Downloading %1\$d files…",
    ),
    "telegram.progress.pending_limit_local.one" to l10n(
        "%1\$d فایل بیش از حد ۲ گیگابایتی Bot API در انتظار ماند",
        "%1\$d file above the 2 GB Bot API limit kept pending",
    ),
    "telegram.progress.pending_limit_local.many" to l10n(
        "%1\$d فایل بیش از حد ۲ گیگابایتی Bot API در انتظار ماند",
        "%1\$d files above the 2 GB Bot API limit kept pending",
    ),
    "telegram.progress.pending_limit_cloud.one" to l10n(
        "%1\$d فایل بیش از ۲۰ مگابایت برای سرور محلی Bot API نگه داشته شد",
        "%1\$d file over 20 MB kept for a local Bot API server",
    ),
    "telegram.progress.pending_limit_cloud.many" to l10n(
        "%1\$d فایل بیش از ۲۰ مگابایت برای سرور محلی Bot API نگه داشته شد",
        "%1\$d files over 20 MB kept for a local Bot API server",
    ),
    "telegram.progress.downloading_named" to l10n(
        "در حال دانلود «%1\$s»…",
        "Downloading “%1\$s”…",
    ),
    "telegram.progress.importing_named" to l10n(
        "در حال وارد کردن «%1\$s»…",
        "Importing “%1\$s”…",
    ),

    // Telegram errors and fallbacks
    "telegram.error.no_download_path" to l10n(
        "Telegram مسیر دانلود را برنگرداند",
        "Telegram didn't return a download path",
    ),
    "telegram.error.not_audio" to l10n("به‌عنوان صدا خوانده نشد", "couldn't read it as audio"),
    "telegram.error.request_failed" to l10n(
        "درخواست Telegram ناموفق بود",
        "Telegram request failed",
    ),
    "telegram.error.request_failed_period" to l10n(
        "درخواست Telegram ناموفق بود.",
        "Telegram request failed.",
    ),
    "telegram.error.download_or_read" to l10n(
        "دانلود یا خواندن این فایل ممکن نشد",
        "couldn't download or read this file",
    ),
    "telegram.error.sync_failed" to l10n(
        "همگام‌سازی Telegram ناموفق بود. اتصال خود را بررسی کنید و دوباره تلاش کنید.",
        "Telegram sync failed. Check your connection and try again.",
    ),
    "telegram.error.file_detail" to l10n("%1\$s: %2\$s", "%1\$s: %2\$s"),
    "telegram.sync_didnt_finish" to l10n("همگام‌سازی تمام نشد", "Sync didn't finish"),

    // Telegram error mapping (TelegramErrors)
    "telegram.error.invalid_token" to l10n(
        "Telegram این توکن ربات را رد کرد. توکن را دوباره از @BotFather کپی کنید و بررسی کنید که لغو نشده باشد.",
        "Telegram rejected this bot token. Copy the token from @BotFather again and check it wasn't revoked.",
    ),
    "telegram.error.webhook_active" to l10n(
        "برای این ربات webhook تنظیم شده، بنابراین getUpdates مسدود است. webhook را در @BotFather (یا با deleteWebhook) حذف کنید و دوباره تلاش کنید.",
        "This bot has a webhook set, so getUpdates is blocked. Remove the webhook in @BotFather (or with deleteWebhook) and try again.",
    ),
    "telegram.error.polling_conflict" to l10n(
        "برنامه یا اسکریپت دیگری همین حالا این ربات را با getUpdates نظرسنجی می‌کند. آن را متوقف کنید و دوباره تلاش کنید.",
        "Another app or script is already polling this bot with getUpdates. Stop it and try again.",
    ),
    "telegram.error.rate_limited_retry" to l10n(
        "Telegram در حال محدود کردن درخواست‌هاست. %1\$d ثانیهٔ دیگر دوباره تلاش کنید.",
        "Telegram is rate limiting requests. Try again in %1\$ds.",
    ),
    "telegram.error.rate_limited_moment" to l10n(
        "Telegram در حال محدود کردن درخواست‌هاست. کمی بعد دوباره تلاش کنید.",
        "Telegram is rate limiting requests. Try again in a moment.",
    ),
    "telegram.error.bad_request" to l10n(
        "Telegram نتوانست آن درخواست را پردازش کند.",
        "Telegram couldn't process that request.",
    ),
    "telegram.error.forbidden" to l10n(
        "Telegram آن درخواست را رد کرد. مجوزهای ربات را در گفت‌وگو بررسی کنید.",
        "Telegram refused that request. Check the bot's permissions in the chat.",
    ),
    "telegram.error.not_found" to l10n(
        "Telegram نتوانست آن ربات یا فایل را پیدا کند.",
        "Telegram couldn't find that bot or file.",
    ),
    "telegram.error.server" to l10n(
        "Telegram همین حالا مشکل دارد (خطای سرور %1\$d). بعداً دوباره تلاش کنید.",
        "Telegram is having trouble right now (server error %1\$d). Try again later.",
    ),
    "telegram.error.request_failed_code" to l10n(
        "درخواست Telegram ناموفق بود (خطای %1\$d).",
        "Telegram request failed (error %1\$d).",
    ),
    "telegram.error.request_failed_code_detail" to l10n(
        "درخواست Telegram ناموفق بود (خطای %1\$d): %2\$s",
        "Telegram request failed (error %1\$d): %2\$s",
    ),
    "telegram.error.timeout" to l10n(
        "زمان درخواست Telegram تمام شد. اتصال خود را بررسی کنید و دوباره تلاش کنید.",
        "Telegram request timed out. Check your connection and try again.",
    ),
    "telegram.error.unreachable" to l10n(
        "رسیدن به Telegram ممکن نشد. اتصال اینترنت خود را بررسی کنید و دوباره تلاش کنید.",
        "Couldn't reach Telegram. Check your internet connection and try again.",
    ),
    "telegram.error.too_large" to l10n(
        "این فایل بیش از حد مجاز دانلود Bot API است (۲۰ مگابایت در API ابری، ۲ گیگابایت در سرور محلی Bot API).",
        "That file is above the Bot API download limit (20 MB on the cloud API, 2 GB on a local Bot API server).",
    ),
    "telegram.error.malformed" to l10n(
        "Telegram پاسخی فرستاد که Muify نتوانست بخواند. دوباره تلاش کنید.",
        "Telegram sent a response Muify couldn't read. Try again.",
    ),
    "telegram.error.empty_download" to l10n(
        "Telegram فایل خالی برگرداند، بنابراین رد شد.",
        "Telegram returned an empty file, so it was skipped.",
    ),

    // Telegram sync summary
    "telegram.summary.imported.one" to l10n("%1\$d فایل وارد شد", "Imported %1\$d file"),
    "telegram.summary.imported.many" to l10n("%1\$d فایل وارد شد", "Imported %1\$d files"),
    "telegram.summary.pending_limit_local" to l10n(
        "%1\$d بیش از حد ۲ گیگابایتی Bot API",
        "%1\$d above the 2 GB Bot API limit",
    ),
    "telegram.summary.pending_over_20mb" to l10n(
        "%1\$d بیش از ۲۰ مگابایت در انتظار — یک سرور محلی Bot API اضافه کنید",
        "%1\$d over 20 MB waiting — add a local Bot API server",
    ),
    "telegram.summary.failed" to l10n("%1\$d ناموفق", "%1\$d failed"),
    "telegram.summary.imported_and_extras" to l10n("%1\$s · %2\$s", "%1\$s · %2\$s"),
    "telegram.summary.imported_to_playlist" to l10n(
        "%1\$s به فایل‌های Telegram",
        "%1\$s to Telegram Files",
    ),
    "telegram.summary.up_to_date" to l10n(
        "به‌روز است — صدای تازه‌ای نیست",
        "Up to date — no new audio",
    ),
    "telegram.summary.more_pending" to l10n(
        "%1\$s · به‌روزرسانی‌های بیشتری در انتظار است — دوباره همگام‌سازی کنید",
        "%1\$s · more updates pending — sync again",
    ),
    "telegram.summary.with_error" to l10n("%1\$s · %2\$s", "%1\$s · %2\$s"),
    "telegram.errors.more" to l10n("%1\$s · +%2\$d مورد دیگر", "%1\$s · +%2\$d more"),
    "telegram.attribution" to l10n(
        "همگام‌سازی‌شده از Telegram «%1\$s»",
        "Synced from Telegram “%1\$s”",
    ),

    // ---------------------------------------------------------------------------------------------
    // Metadata enrichment
    // ---------------------------------------------------------------------------------------------
    "enrich.phase.cancelled" to l10n("لغو شد", "Cancelled"),
    "enrich.phase.failed" to l10n("ناموفق", "Failed"),
    "enrich.phase.planning" to l10n("برنامه‌ریزی غنی‌سازی", "Planning enrichment"),
    "enrich.phase.saving" to l10n("ذخیرهٔ غنی‌سازی", "Saving enrichment"),
    "enrich.phase.done" to l10n("انجام شد", "Done"),
    "enrich.phase.tracks" to l10n("غنی‌سازی ترانه‌ها", "Enriching tracks"),
    "enrich.phase.albums" to l10n("غنی‌سازی آلبوم‌ها", "Enriching albums"),
    "enrich.phase.artists" to l10n("غنی‌سازی هنرمندان", "Enriching artists"),
    "enrich.error.failed" to l10n("غنی‌سازی ناموفق بود.", "Enrichment failed."),
    "enrich.note.already_enriched" to l10n(
        "همهٔ موارد درخواستی از قبل غنی شده‌اند.",
        "Everything requested is already enriched.",
    ),
    "enrich.failure.track" to l10n("ترانه: %1\$s — %2\$s", "Track: %1\$s — %2\$s"),
    "enrich.failure.album" to l10n("آلبوم: %1\$s — %2\$s", "Album: %1\$s — %2\$s"),
    "enrich.failure.artist" to l10n("هنرمند: %1\$s", "Artist: %1\$s"),
)
