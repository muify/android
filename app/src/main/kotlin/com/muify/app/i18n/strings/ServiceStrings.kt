package com.muify.app.i18n.strings

/** Notification channel names and foreground-service notification copy. */
internal val serviceStrings: Map<String, Pair<String, String>> = mapOf(
    "service.playback.channel_name" to l10n("پخش", "Playback"),
    "service.downloads.channel_name" to l10n("دانلودها", "Downloads"),
    "service.downloads.channel_desc" to l10n("پیشرفت دانلود موسیقی", "Progress for music downloads"),
    "service.downloads.idle_title" to l10n("دانلودهای Muify", "Muify downloads"),
    "service.downloads.idle_text" to l10n("بررسی صف دانلود…", "Checking the download queue…"),
    "service.downloads.title_one" to l10n("در حال دانلود %1\$s", "Downloading %1\$s"),
    "service.downloads.title_many" to l10n("در حال دانلود %1\$d قطعه", "Downloading %1\$d tracks"),
    "service.downloads.waiting" to l10n("در انتظار شروع…", "Waiting to start…"),
    "service.downloads.subtext" to l10n("%1\$d فعال · %2\$d در صف", "%1\$d active · %2\$d queued"),
)
