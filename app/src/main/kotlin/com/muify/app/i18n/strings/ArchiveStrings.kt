package com.muify.app.i18n.strings

/** Translation table for ArchiveScreen / ArchiveLogic. Keys use the `archive.*` prefix. */
internal val archiveStrings: Map<String, Pair<String, String>> = mapOf(
    // Loading / error / empty states
    "archive.loading" to l10n("در حال بارگذاری اثر…", "Loading release…"),
    "archive.error.title" to l10n("بارگذاری این اثر ممکن نشد", "Couldn't load this release"),
    "archive.error.fallback" to l10n(
        "دسترسی به Internet Archive ممکن نشد. اتصال خود را بررسی کنید و دوباره تلاش کنید.",
        "Couldn't reach the Internet Archive. Check your connection and try again.",
    ),
    "archive.empty.title" to l10n("فایل صوتی قابل دانلودی وجود ندارد", "No downloadable audio"),
    "archive.empty.subtitle" to l10n(
        "این اثر برای هر قطعه فایل MP3 جداگانه ندارد. نتیجهٔ دیگری از Internet Archive را امتحان کنید.",
        "This release doesn't have per-track MP3 files. Try another result from the Internet Archive.",
    ),
    "archive.open_source_failed" to l10n("باز کردن صفحهٔ منبع ممکن نشد.", "Couldn't open the source page."),

    // Hero
    "archive.cover_description" to l10n("کاور %1\$s", "%1\$s cover"),
    "archive.license_unspecified" to l10n("مجوز مشخص نشده", "Licence not specified"),
    "archive.view_source" to l10n("مشاهدهٔ صفحهٔ منبع", "View source page"),
    "archive.play_release" to l10n("پخش اثر", "Play release"),
    "archive.pause_release" to l10n("توقف پخش اثر", "Pause release"),
    "archive.shuffle_release" to l10n("پخش تصادفی اثر", "Shuffle release"),
    "archive.download_release" to l10n("دانلود اثر", "Download release"),
    "archive.downloading_release" to l10n("در حال دانلود اثر", "Downloading release"),
    "archive.all_downloaded" to l10n("همهٔ قطعه‌ها دانلود شده‌اند", "All tracks downloaded"),

    // Download banner and track rows
    "archive.download.progress" to l10n("دانلود %1\$d از %2\$d…", "Downloading %1\$d of %2\$d…"),
    "archive.download.percent" to l10n("%1\$d٪", "%1\$d%%"),
    "archive.now_playing" to l10n("در حال پخش", "Now playing"),
    "archive.cancel_download" to l10n("لغو دانلود %1\$s", "Cancel download of %1\$s"),
    "archive.retry_download" to l10n("تلاش دوباره برای دانلود %1\$s", "Retry download of %1\$s"),
    "archive.download_track" to l10n("دانلود %1\$s", "Download %1\$s"),
    "archive.downloading_track" to l10n("در حال دانلود %1\$s", "Downloading %1\$s"),
    "archive.failure_fallback" to l10n("دانلود ناموفق بود. برای تلاش دوباره ضربه بزنید.", "Download failed. Tap to retry."),

    // Footer
    "archive.footer.all_on_device" to l10n("همهٔ قطعه‌ها روی این دستگاه", "All tracks on this device"),
    "archive.footer.partial" to l10n("%1\$d از %2\$d قطعه روی این دستگاه", "%1\$d of %2\$d tracks on this device"),
    "archive.footer.truncated" to l10n(
        "فقط %1\$d قطعهٔ اول این اثر نمایش داده می‌شود.",
        "Showing the first %1\$d tracks from this release.",
    ),
    "archive.attribution" to l10n(
        "مجوزها را بارگذارنده تعیین می‌کند. پیش از اتکا به اثر، آن را در صفحهٔ منبع بررسی کنید. منبع: %1\$s",
        "Licences are supplied by the uploader. Verify on the source page before relying on a work. Source: %1\$s",
    ),
)
