package com.muify.app.i18n.strings

/** Translation table used by background managers and notifications. */
internal val playbackManagerStrings: Map<String, Pair<String, String>> = mapOf(
    "playback_manager.service_unavailable" to l10n(
        "سرویس پخش در دسترس نیست. Muify را دوباره اجرا کنید و دوباره تلاش کنید.",
        "Playback service unavailable. Restart Muify and try again.",
    ),
    "playback_manager.play_failed" to l10n(
        "پخش این قطعه ممکن نشد. ممکن است فایل حذف شده یا آسیب دیده باشد.",
        "Couldn't play this track. The file may be missing or damaged.",
    ),
    "playback_manager.context_queue" to l10n("صف", "Queue"),
)
