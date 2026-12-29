package com.muify.app.i18n.strings

/** Translation table used by background managers and notifications. */
internal val cloudManagerStrings: Map<String, Pair<String, String>> = mapOf(
    // Connection / settings messages
    "cloud_manager.invalid_url" to l10n(
        "نشانی معتبر سرور ابری وارد کنید، مثلاً https://muify.example.com.",
        "Enter a valid cloud server URL, for example https://muify.example.com.",
    ),
    "cloud_manager.token_required" to l10n(
        "ابتدا توکن آرشیو ابری خود را وارد کنید.",
        "Enter your cloud archive token first.",
    ),
    "cloud_manager.wait_for_sync" to l10n(
        "برای تغییر تنظیمات، صبر کنید همگام‌سازی ابری فعلی تمام شود.",
        "Wait for the current cloud sync to finish before changing settings.",
    ),
    "cloud_manager.connected_downloads_enabled" to l10n(
        "آرشیو ابری متصل شد — دانلودها فعال هستند.",
        "Cloud archive connected — downloads enabled.",
    ),
    "cloud_manager.connected_sync_hint" to l10n(
        "آرشیو ابری متصل شد. برای ادغام آرشیو، «اکنون همگام‌سازی» را بزنید.",
        "Cloud archive connected. Tap Sync now to merge the archive.",
    ),
    "cloud_manager.settings_saved_enabled" to l10n(
        "تنظیمات آرشیو ابری ذخیره شد — دانلودها فعال هستند.",
        "Cloud archive settings saved — downloads enabled.",
    ),
    "cloud_manager.settings_saved" to l10n(
        "تنظیمات آرشیو ابری ذخیره شد.",
        "Cloud archive settings saved.",
    ),
    "cloud_manager.save_token_first" to l10n(
        "ابتدا توکن آرشیو ابری خود را ذخیره کنید.",
        "Save your cloud archive token first.",
    ),
    "cloud_manager.downloads_enabled" to l10n(
        "دانلودهای ابری فعال شد — قطعه‌های جاافتاده ابتدا Muify Cloud را امتحان می‌کنند.",
        "Cloud downloads enabled — missing tracks try Muify Cloud first.",
    ),
    "cloud_manager.downloads_disabled" to l10n(
        "دانلودهای ابری غیرفعال شد — ترانه‌های همگام‌شده در کتابخانهٔ شما می‌مانند.",
        "Cloud downloads disabled — synced songs stay in your library.",
    ),
    "cloud_manager.not_connected" to l10n(
        "هیچ آرشیو ابری متصل نیست",
        "No cloud archive is connected",
    ),
    "cloud_manager.disconnected" to l10n(
        "آرشیو ابری قطع شد — ترانه‌های همگام‌شده در کتابخانهٔ شما می‌مانند",
        "Cloud archive disconnected — synced songs stay in your library",
    ),
    "cloud_manager.connect_first" to l10n(
        "ابتدا آرشیو ابری خود را متصل کنید.",
        "Connect your cloud archive first.",
    ),
    "cloud_manager.sync_already_running" to l10n(
        "همگام‌سازی آرشیو ابری از قبل در حال اجراست",
        "Cloud archive sync is already running",
    ),
    "cloud_manager.queued_tracks.one" to l10n(
        "%1\$d قطعه برای دانلود صدا در سرور ابری در صف قرار گرفت",
        "Queued %1\$d track for audio download on the cloud server",
    ),
    "cloud_manager.queued_tracks.many" to l10n(
        "%1\$d قطعه برای دانلود صدا در سرور ابری در صف قرار گرفت",
        "Queued %1\$d tracks for audio download on the cloud server",
    ),
    "cloud_manager.queued_artists.one" to l10n(
        "%1\$d هنرمند در آرشیو ابری در صف قرار گرفت",
        "Queued %1\$d artist in the cloud archive",
    ),
    "cloud_manager.queued_artists.many" to l10n(
        "%1\$d هنرمند در آرشیو ابری در صف قرار گرفت",
        "Queued %1\$d artists in the cloud archive",
    ),
    "cloud_manager.queue_artists_failed" to l10n(
        "قرار دادن هنرمندان در صف آرشیو ابری ممکن نشد: %1\$s",
        "Couldn't queue artists in the cloud archive: %1\$s",
    ),

    // Sync progress phases
    "cloud_manager.phase.checking" to l10n("بررسی", "Checking"),
    "cloud_manager.phase.reading_artists" to l10n("خواندن هنرمندان", "Reading artists"),
    "cloud_manager.phase.reading_albums" to l10n("خواندن آلبوم‌ها", "Reading albums"),
    "cloud_manager.phase.reading_tracks" to l10n("خواندن قطعه‌ها", "Reading tracks"),
    "cloud_manager.phase.merging" to l10n("ادغام", "Merging"),
    "cloud_manager.phase.merged" to l10n("ادغام شد", "Merged"),
    "cloud_manager.phase.done" to l10n("انجام شد", "Done"),
    "cloud_manager.phase.error" to l10n("خطا", "Error"),

    // Sync progress messages
    "cloud_manager.progress.checking" to l10n(
        "در حال بررسی آرشیو ابری…",
        "Checking the cloud archive…",
    ),
    "cloud_manager.progress.reading_artists" to l10n(
        "در حال خواندن هنرمندان ابری… (%1\$d)",
        "Reading cloud artists… (%1\$d)",
    ),
    "cloud_manager.progress.reading_albums" to l10n(
        "در حال خواندن آلبوم‌های ابری… (%1\$d)",
        "Reading cloud albums… (%1\$d)",
    ),
    "cloud_manager.progress.reading_tracks" to l10n(
        "در حال خواندن قطعه‌های ابری منطبق با کتابخانهٔ شما… (%1\$d)",
        "Reading cloud tracks matching your library… (%1\$d)",
    ),
    "cloud_manager.progress.no_changes" to l10n(
        "هیچ تغییر ابری با کتابخانهٔ شما مطابقت ندارد…",
        "No cloud changes match your library…",
    ),
    "cloud_manager.progress.merging.one" to l10n(
        "در حال ادغام %1\$d قطعهٔ ابری منطبق در کتابخانهٔ شما…",
        "Merging %1\$d matching cloud track into your library…",
    ),
    "cloud_manager.progress.merging.many" to l10n(
        "در حال ادغام %1\$d قطعهٔ ابری منطبق در کتابخانهٔ شما…",
        "Merging %1\$d matching cloud tracks into your library…",
    ),

    // Errors
    "cloud_manager.manifest_too_large" to l10n(
        "فهرست آرشیو ابری برای تمام شدن در یک همگام‌سازی بیش از حد بزرگ است. دوباره تلاش کنید.",
        "The cloud archive manifest is too large to finish in one sync. Try again.",
    ),
    "cloud_manager.manifest_incomplete" to l10n(
        "آرشیو ابری فهرست ناقصی فرستاد. دوباره تلاش کنید.",
        "The cloud archive sent an incomplete manifest. Try again.",
    ),
    "cloud_manager.sync_didnt_finish" to l10n(
        "همگام‌سازی ابری تمام نشد",
        "Cloud sync didn't finish",
    ),
    "cloud_manager.request_failed" to l10n(
        "درخواست ابری ناموفق بود.",
        "Cloud request failed.",
    ),
    "cloud_manager.sync_failed_check" to l10n(
        "همگام‌سازی آرشیو ابری ناموفق بود. نشانی سرور و اتصال خود را بررسی کنید.",
        "Cloud archive sync failed. Check the server URL and your connection.",
    ),

    // Merge messages
    "cloud_manager.merge.tracks_added.one" to l10n(
        "%1\$d قطعه افزوده شد",
        "%1\$d track added",
    ),
    "cloud_manager.merge.tracks_added.many" to l10n(
        "%1\$d قطعه افزوده شد",
        "%1\$d tracks added",
    ),
    "cloud_manager.merge.tracks_updated" to l10n(
        "%1\$d مورد به‌روزرسانی شد",
        "%1\$d updated",
    ),
    "cloud_manager.merge.artists_added.one" to l10n(
        "%1\$d هنرمند افزوده شد",
        "%1\$d artist added",
    ),
    "cloud_manager.merge.artists_added.many" to l10n(
        "%1\$d هنرمند افزوده شد",
        "%1\$d artists added",
    ),
    "cloud_manager.merge.artists_updated.one" to l10n(
        "%1\$d هنرمند به‌روزرسانی شد",
        "%1\$d artist updated",
    ),
    "cloud_manager.merge.artists_updated.many" to l10n(
        "%1\$d هنرمند به‌روزرسانی شد",
        "%1\$d artists updated",
    ),
    "cloud_manager.merge.albums_added.one" to l10n(
        "%1\$d آلبوم افزوده شد",
        "%1\$d album added",
    ),
    "cloud_manager.merge.albums_added.many" to l10n(
        "%1\$d آلبوم افزوده شد",
        "%1\$d albums added",
    ),
    "cloud_manager.merge.albums_updated.one" to l10n(
        "%1\$d آلبوم به‌روزرسانی شد",
        "%1\$d album updated",
    ),
    "cloud_manager.merge.albums_updated.many" to l10n(
        "%1\$d آلبوم به‌روزرسانی شد",
        "%1\$d albums updated",
    ),
    "cloud_manager.merge.nothing_new" to l10n(
        "آرشیو ابری به‌روز است — چیز تازه‌ای برای ادغام نیست",
        "Cloud archive up to date — nothing new to merge",
    ),
    "cloud_manager.merge.merged" to l10n(
        "آرشیو ابری ادغام شد: %1\$s",
        "Merged cloud archive: %1\$s",
    ),
    "cloud_manager.list_separator" to l10n("، ", ", "),

    // Sync summary
    "cloud_manager.summary.tracks_added.one" to l10n("+%1\$d قطعه", "+%1\$d track"),
    "cloud_manager.summary.tracks_added.many" to l10n("+%1\$d قطعه", "+%1\$d tracks"),
    "cloud_manager.summary.tracks_updated" to l10n("%1\$d به‌روزرسانی", "%1\$d updated"),
    "cloud_manager.summary.artists_added.one" to l10n("%1\$d هنرمند", "%1\$d artist"),
    "cloud_manager.summary.artists_added.many" to l10n("%1\$d هنرمند", "%1\$d artists"),
    "cloud_manager.summary.artists_updated.one" to l10n(
        "%1\$d هنرمند به‌روزرسانی‌شده",
        "%1\$d artist updated",
    ),
    "cloud_manager.summary.artists_updated.many" to l10n(
        "%1\$d هنرمند به‌روزرسانی‌شده",
        "%1\$d artists updated",
    ),
    "cloud_manager.summary.albums_added.one" to l10n("%1\$d آلبوم", "%1\$d album"),
    "cloud_manager.summary.albums_added.many" to l10n("%1\$d آلبوم", "%1\$d albums"),
    "cloud_manager.summary.albums_updated.one" to l10n(
        "%1\$d آلبوم به‌روزرسانی‌شده",
        "%1\$d album updated",
    ),
    "cloud_manager.summary.albums_updated.many" to l10n(
        "%1\$d آلبوم به‌روزرسانی‌شده",
        "%1\$d albums updated",
    ),
    "cloud_manager.summary.merged" to l10n(
        "آرشیو ابری ادغام شد: %1\$s",
        "Cloud archive merged: %1\$s",
    ),
    "cloud_manager.summary.up_to_date" to l10n("آرشیو ابری به‌روز است", "Cloud archive up to date"),

    // Track provenance
    "cloud_manager.attribution" to l10n("آرشیو ابری Muify", "Muify Cloud archive"),
)
