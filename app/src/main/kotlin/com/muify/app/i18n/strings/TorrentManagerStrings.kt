package com.muify.app.i18n.strings

/** Translation table for TorrentEngine/TorrentSearch user-facing errors and quality labels. */
internal val torrentManagerStrings: Map<String, Pair<String, String>> = mapOf(
    // TorrentEngine — inspection and adding
    "torrent_manager.error.empty_torrent" to l10n(
        "این فایل .torrent خالی است.",
        "That .torrent file is empty.",
    ),
    "torrent_manager.error.torrent_too_large" to l10n(
        "حجم این فایل .torrent بیش از حد بزرگ است (حداکثر ۵ مگابایت).",
        "That .torrent file is too large (max 5 MB).",
    ),
    "torrent_manager.error.invalid_torrent" to l10n(
        "این فایل یک .torrent معتبر نیست.",
        "That file isn't a valid .torrent.",
    ),
    "torrent_manager.error.v2_unsupported" to l10n(
        "این تورنت فقط از BitTorrent v2 پشتیبانی می‌کند. Muify در حال حاضر به تورنت v1 (SHA-1) نیاز دارد.",
        "This torrent only supports BitTorrent v2. Muify currently needs a v1 (SHA-1) torrent.",
    ),
    "torrent_manager.error.torrent_no_files" to l10n(
        "این تورنت هیچ فایلی ندارد.",
        "That torrent doesn't contain any files.",
    ),
    "torrent_manager.error.wifi_only" to l10n(
        "دانلود تورنت‌ها منتظر اتصال به وای‌فای است. به وای‌فای وصل شوید یا گزینهٔ «فقط وای‌فای» را در تنظیمات خاموش کنید.",
        "Torrent downloads wait for Wi-Fi. Connect to Wi-Fi, or turn off Wi-Fi-only in Settings.",
    ),
    "torrent_manager.error.bad_magnet" to l10n(
        "این پیوند مگنت دارای هش اطلاعات BitTorrent v1 پشتیبانی‌شده نیست.",
        "That magnet link doesn't contain a supported BitTorrent v1 info hash.",
    ),
    "torrent_manager.error.missing_torrent_data" to l10n(
        "دادهٔ .torrent موجود نیست.",
        "The .torrent data is missing.",
    ),
    "torrent_manager.error.no_matching_audio" to l10n(
        "هیچ فایل صوتی منطبقی برای «%1\$s» در این تورنت پیدا نشد.",
        "No matching audio file found for “%1\$s” in this torrent.",
    ),
    "torrent_manager.error.select_audio" to l10n(
        "حداقل یک فایل صوتی انتخاب کنید.",
        "Select at least one audio file.",
    ),

    // TorrentEngine — task control
    "torrent_manager.error.task_gone" to l10n(
        "این تورنت دیگر در فهرست نیست.",
        "That torrent is no longer in the list.",
    ),
    "torrent_manager.error.files_locked_state" to l10n(
        "فایل‌ها فقط وقتی تورنت فعال یا متوقف باشد قابل تغییر هستند.",
        "Files can only be changed while a torrent is active or paused.",
    ),
    "torrent_manager.error.files_locked_auto" to l10n(
        "برای دانلودهای خودکار با بهترین تطابق، انتخاب فایل قفل است.",
        "File selection is locked for automatic best-match downloads.",
    ),
    "torrent_manager.error.files_not_ready" to l10n(
        "فهرست فایل‌ها هنوز دریافت نشده است.",
        "The file list hasn't arrived yet.",
    ),

    // TorrentEngine — native session and persistence errors
    "torrent_manager.error.engine_unavailable" to l10n(
        "موتور تورنت در این دستگاه در دسترس نیست.",
        "Torrent engine isn't available on this device.",
    ),
    "torrent_manager.error.saved_torrent_missing" to l10n(
        "فایل .torrent ذخیره‌شده موجود نیست. تورنت را دوباره اضافه کنید.",
        "The saved .torrent file is missing. Add the torrent again.",
    ),
    "torrent_manager.error.saved_torrent_invalid" to l10n(
        "فایل .torrent ذخیره‌شده نامعتبر است.",
        "The saved .torrent file is invalid.",
    ),

    // TorrentEngine — download polling
    "torrent_manager.error.metadata_timeout" to l10n(
        "جزئیات تورنت دریافت نشد. پیوند مگنت و اتصال خود را بررسی کنید و سپس روی تلاش دوباره بزنید.",
        "Couldn't fetch torrent details. Check the magnet link and your connection, then tap retry.",
    ),
    "torrent_manager.error.no_audio_files" to l10n(
        "هیچ فایل صوتی‌ای در این تورنت پیدا نشد.",
        "No audio files were found in this torrent.",
    ),
    "torrent_manager.error.not_enough_space_retry" to l10n(
        "فضای خالی کافی برای این تورنت نیست. فضا خالی کنید و روی تلاش دوباره بزنید.",
        "Not enough free storage for this torrent. Free up space and tap retry.",
    ),

    // TorrentEngine — import into library
    "torrent_manager.error.no_audio_selected" to l10n(
        "هیچ فایل صوتی‌ای انتخاب نشده است.",
        "No audio files were selected.",
    ),
    "torrent_manager.error.files_missing_on_disk" to l10n(
        "فایل‌های صوتی دانلودشده روی حافظه پیدا نشدند. روی تلاش دوباره بزنید.",
        "The downloaded audio files couldn't be found on disk. Tap retry.",
    ),
    "torrent_manager.import.partial" to l10n(
        "%1\$d از %2\$d فایل وارد شد؛ %3\$d فایل وارد نشد.",
        "Imported %1\$d of %2\$d files; %3\$d couldn't be imported.",
    ),
    "torrent_manager.import.duration_mismatch" to l10n(
        "مدت‌زمان فایل منطبق با این ترک مطابقت نداشت.",
        "The matched file's duration didn't match this track.",
    ),
    "torrent_manager.import.target_missing" to l10n(
        "ترک مقصد دیگر در کتابخانهٔ شما نیست.",
        "The target track is no longer in your library.",
    ),
    "torrent_manager.import.expected_one" to l10n(
        "دقیقاً یک فایل صوتی منطبق در این تورنت انتظار می‌رفت.",
        "Expected exactly one matching audio file in this torrent.",
    ),
    "torrent_manager.import.unreadable" to l10n(
        "فایل‌های دانلودشده به‌عنوان صدا قابل خواندن نبودند.",
        "The downloaded files couldn't be read as audio.",
    ),
    "torrent_manager.import.failed_generic" to l10n(
        "فایل‌های دانلودشده وارد نشدند.",
        "Downloaded files couldn't be imported.",
    ),

    // TorrentEngine — storage and fallback errors
    "torrent_manager.error.not_enough_space" to l10n(
        "فضای خالی کافی برای این تورنت نیست. فضا خالی کنید و دوباره تلاش کنید.",
        "Not enough free storage for this torrent. Free up space and try again.",
    ),
    "torrent_manager.error.start_failed" to l10n(
        "شروع آن تورنت ممکن نشد.",
        "Couldn't start that torrent.",
    ),
    "torrent_manager.error.storage_filled" to l10n(
        "حافظه در حین دانلود تورنت پر شد. فضا خالی کنید و روی تلاش دوباره بزنید.",
        "Storage filled up during the torrent download. Free up space and tap retry.",
    ),
    "torrent_manager.error.write_failed" to l10n(
        "Muify نتوانست فایل‌های دانلودشده را بنویسد.",
        "Muify couldn't write the downloaded files.",
    ),
    "torrent_manager.error.torrent_error" to l10n(
        "خطای تورنت: %1\$s",
        "Torrent error: %1\$s",
    ),
    "torrent_manager.error.download_failed" to l10n(
        "دانلود تورنت ناموفق بود. روی تلاش دوباره بزنید.",
        "Torrent download failed. Tap retry.",
    ),

    // Origins
    "torrent_manager.origin.torrent_file" to l10n("فایل تورنت", "Torrent file"),
    "torrent_manager.origin.default" to l10n("تورنت", "Torrent"),

    // TorrentSearch provider errors
    "torrent_manager.search.provider_error" to l10n("%1\$s: %2\$s", "%1\$s: %2\$s"),
    "torrent_manager.search.timed_out" to l10n("مهلت تمام شد", "timed out"),
    "torrent_manager.search.no_connection" to l10n("اتصال برقرار نشد", "no connection"),
    "torrent_manager.search.unavailable" to l10n("در دسترس نیست", "unavailable"),
    "torrent_manager.search.empty_response" to l10n("پاسخ خالی", "empty response"),
    "torrent_manager.search.too_large" to l10n("پاسخ بیش از حد بزرگ", "response too large"),

    // TorrentQuality labels (TorrentQuality.label stays English for data/tests)
    "torrent_manager.quality.hi_res" to l10n("Hi-Res", "Hi-Res"),
    "torrent_manager.quality.lossless" to l10n("بی‌اتلاف", "Lossless"),
    "torrent_manager.quality.high" to l10n("بیت‌ریت بالا", "High bitrate"),
    "torrent_manager.quality.mp3" to l10n("MP3", "MP3"),
    "torrent_manager.quality.other" to l10n("سایر", "Other"),
    "torrent_manager.quality.unknown" to l10n("نامشخص", "Unknown"),
)
