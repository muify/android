package com.muify.app.i18n.strings

/** Translation table for player. Keys use the `player.*` prefix (or a feature prefix). */
internal val playerStrings: Map<String, Pair<String, String>> = mapOf(
    // Now Playing header and transport
    "player.collapse_now_playing" to l10n("جمع کردن پخش‌کننده", "Collapse now playing"),
    "player.close_now_playing" to l10n("بستن پخش‌کننده", "Close now playing"),
    "player.nothing_playing" to l10n("چیزی در حال پخش نیست", "Nothing playing"),
    "player.playing_from" to l10n("در حال پخش از", "PLAYING FROM"),
    "player.go_to_source" to l10n("رفتن به منبع", "Go to source"),
    "player.album_art_desc" to l10n("کاور آلبوم %1\$s", "Album art for %1\$s"),
    "player.album_artist_options" to l10n("گزینه‌های آلبوم و هنرمند", "Album and artist options"),
    "player.album_artist_options_for" to l10n(
        "گزینه‌های آلبوم و هنرمند برای %1\$s",
        "Album and artist options for %1\$s",
    ),
    "player.prev_track" to l10n("قطعه قبلی", "Previous track"),
    "player.next_track" to l10n("قطعه بعدی", "Next track"),
    "player.repeat" to l10n("تکرار", "Repeat"),
    "player.repeat_one" to l10n("تکرار یک قطعه", "Repeat one"),
    "player.like_add" to l10n("افزودن به آهنگ‌های پسندیده", "Add to Liked Songs"),
    "player.like_remove" to l10n("حذف از آهنگ‌های پسندیده", "Remove from Liked Songs"),
    "player.seek_bar" to l10n("نوار موقعیت پخش", "Seek bar"),
    "player.lyrics" to l10n("متن آهنگ", "Lyrics"),
    "player.share_track" to l10n("اشتراک‌گذاری قطعه", "Share track"),
    "player.share_text" to l10n(
        "در حال گوش دادن به «%1\$s» از %2\$s در Muify",
        "Listening to %1\$s by %2\$s on Muify",
    ),
    "player.share_failed" to l10n("پنجره اشتراک‌گذاری باز نشد.", "Couldn't open the share sheet."),
    "player.now_playing" to l10n("در حال پخش", "Now playing"),
    "player.open_queue" to l10n("باز کردن صف پخش", "Open queue"),

    // Mini player
    "player.expand_player" to l10n("باز کردن پخش‌کننده", "Expand player"),
    "player.buffering" to l10n("در حال بارگذاری…", "Buffering"),

    // Queue overlay
    "player.queue" to l10n("صف پخش", "Queue"),
    "player.close_queue" to l10n("بستن صف پخش", "Close queue"),
    "player.queue_empty_title" to l10n("صف پخش شما خالی است", "Your queue is empty"),
    "player.queue_empty_subtitle" to l10n(
        "آهنگ‌ها را از منوی سه‌نقطه‌ای هر قطعه به صف پخش اضافه کنید.",
        "Add songs to your queue from any track's three-dot menu.",
    ),
    "player.browse" to l10n("مرور", "Browse"),
    "player.next_in_queue" to l10n("بعدی در صف", "Next in queue"),
    "player.next_from" to l10n("بعدی از: %1\$s", "Next from: %1\$s"),
    "player.next_from_library" to l10n("بعدی از: کتابخانه شما", "Next from: your library"),
    "player.end_of_queue" to l10n("پایان صف پخش", "End of queue"),
    "player.remove_from_queue" to l10n("حذف از صف پخش", "Remove from queue"),
    "player.reorder" to l10n("جابه‌جایی", "Reorder"),
    "player.move_up" to l10n("انتقال به بالا", "Move up"),
    "player.move_down" to l10n("انتقال به پایین", "Move down"),

    // Lyrics overlay
    "player.close_lyrics" to l10n("بستن متن آهنگ", "Close lyrics"),
    "player.lyrics_finding" to l10n("در حال پیدا کردن متن آهنگ…", "Finding lyrics…"),
    "player.lyrics_unavailable_title" to l10n(
        "متن آهنگی برای این ترانه موجود نیست",
        "Lyrics aren't available for this song",
    ),
    "player.lyrics_unavailable_subtitle" to l10n(
        "این قطعه هنوز متن آهنگ ندارد.",
        "This track doesn't have lyrics yet.",
    ),
    "player.instrumental" to l10n("بی‌کلام", "Instrumental"),
    "player.instrumental_subtitle" to l10n("این قطعه متن آهنگ ندارد.", "This track has no lyrics."),
    "player.instrumental_interlude" to l10n("بخش بی‌کلام", "Instrumental interlude"),
    "player.lyrics_maybe_unsynced" to l10n(
        "ممکن است متن آهنگ با صدا همگام نباشد",
        "Lyrics may not be synced",
    ),

    // "Go to" links sheet
    "player.go_to" to l10n("رفتن به", "Go to"),
    "player.go_to_album" to l10n("رفتن به آلبوم", "Go to album"),
    "player.go_to_album_named" to l10n("رفتن به آلبوم %1\$s", "Go to album %1\$s"),
    "player.go_to_artist" to l10n("رفتن به هنرمند", "Go to artist"),
    "player.go_to_artist_named" to l10n("رفتن به هنرمند %1\$s", "Go to artist %1\$s"),
)
