package com.muify.app.i18n.strings

/** Translation table used by background managers and notifications. */
internal val downloadManagerStrings: Map<String, Pair<String, String>> = mapOf(
    // HTTP download engine (task errors surfaced in Downloads and snackbars)
    "download_manager.info_lost" to l10n(
        "اطلاعات دانلود از دست رفت. دوباره تلاش کنید.",
        "Download information was lost. Try again.",
    ),
    "download_manager.wifi_only" to l10n(
        "دانلودها روی دادهٔ همراه متوقف شده‌اند. به Wi-Fi وصل شوید، یا «فقط Wi-Fi» را در تنظیمات خاموش کنید و روی تلاش دوباره بزنید.",
        "Downloads are paused on mobile data. Connect to Wi-Fi, or turn off Wi-Fi-only in Settings and tap retry.",
    ),
    "download_manager.no_storage" to l10n(
        "فضای ذخیره‌سازی کافی نیست. دست‌کم 80 MB فضای خالی کنید و روی تلاش دوباره بزنید.",
        "Not enough free storage. Free up at least 80 MB and tap retry.",
    ),
    "download_manager.http_error" to l10n(
        "سرور پاسخ HTTP %1\$d را برگرداند.",
        "Server returned HTTP %1\$d.",
    ),
    "download_manager.empty_response" to l10n(
        "سرور پاسخ خالی فرستاد.",
        "The server sent an empty response.",
    ),
    "download_manager.not_audio" to l10n(
        "این پیوند یک فایل صوتی نیست.",
        "That link isn't an audio file.",
    ),
    "download_manager.storage_filled" to l10n(
        "حافظه هنگام دانلود پر شد. فضای خالی کنید و روی تلاش دوباره بزنید.",
        "Storage filled up during download. Free up space and tap retry.",
    ),
    "download_manager.connection_dropped" to l10n(
        "اتصال پیش از پایان دانلود قطع شد.",
        "The connection dropped before the download finished.",
    ),
    "download_manager.too_small" to l10n(
        "فایل دانلودشده خالی بود یا برای صدا بسیار کوچک است.",
        "The downloaded file was empty or too small to be audio.",
    ),
    "download_manager.failed" to l10n(
        "دانلود ناموفق بود.",
        "Download failed.",
    ),
    "download_manager.timed_out" to l10n(
        "اتصال به پایان زمان رسید. برای ادامه روی تلاش دوباره بزنید.",
        "The connection timed out. Tap retry to resume.",
    ),
    "download_manager.offline" to l10n(
        "اتصال اینترنت وجود ندارد. پس از وصل شدن دوباره روی تلاش دوباره بزنید.",
        "No internet connection. Tap retry when you're back online.",
    ),
    "download_manager.unavailable" to l10n(
        "این قطعه دیگر در منبع موجود نیست.",
        "This track is no longer available at the source.",
    ),
    "download_manager.failed_generic" to l10n(
        "دانلود ناموفق بود. اتصال خود را بررسی کنید و دوباره تلاش کنید.",
        "Download failed. Check your connection and try again.",
    ),

    // Smart one-tap downloader (progress states, completion and failure snackbars)
    "smart.already_on_device" to l10n(
        "از قبل روی این دستگاه است",
        "Already on this device",
    ),
    "smart.paused" to l10n(
        "متوقف شد — برای ادامه «ادامهٔ همه» را بزنید",
        "Paused — tap Resume all to continue",
    ),
    "smart.waiting" to l10n(
        "در انتظار یافتن بهترین صدا…",
        "Waiting to find best audio…",
    ),
    "smart.finding" to l10n(
        "در حال یافتن بهترین تطبیق صدا…",
        "Finding best audio match…",
    ),
    "smart.finding_torrent" to l10n(
        "در حال یافتن جزئیات تورنت…",
        "Finding torrent details…",
    ),
    "smart.checking_torrent" to l10n(
        "در حال بررسی فایل‌های تورنت…",
        "Checking torrent files…",
    ),
    "smart.adding_to_library" to l10n(
        "در حال افزودن بهترین تطبیق به کتابخانهٔ شما…",
        "Adding best match to your library…",
    ),
    "smart.downloading_best" to l10n(
        "در حال دانلود بهترین تطبیق…",
        "Downloading best match…",
    ),
    "smart.downloading_from" to l10n(
        "در حال دانلود از %1\$s…",
        "Downloading from %1\$s…",
    ),
    "smart.downloaded" to l10n(
        "«%1\$s» دانلود شد",
        "Downloaded “%1\$s”",
    ),
    "smart.downloaded_with_label" to l10n(
        "«%1\$s» دانلود شد · %2\$s",
        "Downloaded “%1\$s” · %2\$s",
    ),
    "smart.cloud.downloading" to l10n(
        "در حال دانلود از Muify Cloud…",
        "Downloading from Muify Cloud…",
    ),
    "smart.cloud.downloading_percent" to l10n(
        "در حال دانلود از Muify Cloud… %1\$d٪",
        "Downloading from Muify Cloud… %1\$d%%",
    ),
    "smart.source.cloud" to l10n("Muify Cloud", "Muify Cloud"),
    "smart.source.archive" to l10n("Internet Archive", "Internet Archive"),
    "smart.source.direct" to l10n("پیوند مستقیم", "Direct link"),
    "smart.source.generic" to l10n("منبع", "source"),
    "smart.this_track" to l10n("این ترانه", "this track"),
    "smart.track_generic" to l10n("ترانه", "track"),
    "smart.failed_for_track" to l10n(
        "صدا برای «%1\$s» پیدا نشد: %2\$s. برای انتخاب دستی منبع از ⋮ استفاده کنید.",
        "Couldn't find audio for “%1\$s”: %2\$s. Use ⋮ to choose a source manually.",
    ),
    "smart.sources_unavailable" to l10n(
        "منابع در دسترس نیستند",
        "sources unavailable",
    ),
    "smart.no_match" to l10n(
        "هیچ تطبیق دقیق صوتی برای «%1\$s» پیدا نشد. برای انتخاب دستی منبع از ⋮ استفاده کنید.",
        "No exact audio match found for “%1\$s”. Use ⋮ to choose a source manually.",
    ),
    "smart.auto_failed" to l10n(
        "دانلود خودکار «%1\$s» ممکن نشد. برای انتخاب دستی منبع از ⋮ استفاده کنید.",
        "Couldn't download “%1\$s” automatically. Use ⋮ to choose a source manually.",
    ),
    "smart.auto_failed_detail" to l10n(
        "دانلود خودکار «%1\$s» ممکن نشد (%2\$s). برای انتخاب دستی منبع از ⋮ استفاده کنید.",
        "Couldn't download “%1\$s” automatically (%2\$s). Use ⋮ to choose a source manually.",
    ),
    "smart.reason.start_failed" to l10n(
        "شروع دانلود ممکن نشد",
        "couldn't start download",
    ),
    "smart.reason.no_magnet" to l10n(
        "پیوند مغناطیسی موجود نیست",
        "no magnet link",
    ),
    "smart.reason.didnt_start" to l10n(
        "دانلود شروع نشد",
        "download didn't start",
    ),
    "smart.reason.download_failed" to l10n(
        "دانلود ناموفق بود",
        "download failed",
    ),
    "smart.reason.torrent_timeout" to l10n(
        "زمان دریافت جزئیات تورنت تمام شد",
        "torrent details timed out",
    ),
    "smart.reason.torrent_failed" to l10n(
        "تورنت ناموفق بود",
        "torrent failed",
    ),
)
