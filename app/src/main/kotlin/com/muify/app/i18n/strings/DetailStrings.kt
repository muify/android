package com.muify.app.i18n.strings

/** Translation table for album/playlist detail screens and shared detail components. */
internal val detailStrings: Map<String, Pair<String, String>> = mapOf(
    "detail.album_with_year" to l10n("آلبوم • %1\$d", "Album • %1\$d"),
    "detail.playlist_by" to l10n("پلی‌لیست • %1\$s", "Playlist • %1\$s"),
    "detail.made_by" to l10n("ساختهٔ %1\$s", "Made by %1\$s"),
    "detail.less" to l10n("…کمتر", "…less"),
    "detail.more" to l10n("…بیشتر", "…more"),
    "detail.download_all" to l10n("دانلود همه", "Download all"),

    // Album detail
    "album.overline" to l10n("آلبوم", "ALBUM"),
    "album.loading_tracklist" to l10n("در حال بارگذاری فهرست کامل قطعه‌ها…", "Loading complete tracklist…"),
    "album.download_hint.one" to l10n(
        "%1\$d ترانه هنوز روی این دستگاه نیست — برای استفادهٔ آفلاین دانلود کنید.",
        "%1\$d song is not on this device yet — download to keep it offline.",
    ),
    "album.download_hint.many" to l10n(
        "%1\$d ترانه هنوز روی این دستگاه نیست — برای استفادهٔ آفلاین دانلود کنید.",
        "%1\$d songs are not on this device yet — download to keep them offline.",
    ),
    "album.more_by" to l10n("بیشتر از %1\$s", "More by %1\$s"),
    "album.complete_tracklist" to l10n("فهرست کامل قطعه‌ها · %1\$s", "Complete tracklist · %1\$s"),
    "album.metadata_enriched" to l10n("فراداده: غنی‌شده", "Metadata: enriched"),
    "album.metadata_sources" to l10n("فراداده: %1\$s", "Metadata: %1\$s"),
    "album.source_bundled" to l10n("پروفایل داخلی", "bundled profile"),
    "album.refresh_metadata" to l10n("تازه‌سازی فراداده آلبوم", "Refresh album metadata"),

    // Playlist detail
    "playlist.liked_songs" to l10n("آهنگ‌های موردعلاقه", "Liked Songs"),
    "playlist.overline" to l10n("پلی‌لیست", "PLAYLIST"),
    "playlist.liked_summary" to l10n("آهنگ‌هایی که پسندیده‌اید. %1\$s.", "Songs you've liked. %1\$s."),
    "playlist.load_more_error" to l10n(
        "بارگذاری قطعه‌های بیشتر ممکن نشد. اتصال خود را بررسی کنید و دوباره تلاش کنید.",
        "Couldn't load more tracks. Check your connection and try again.",
    ),
    "playlist.loading_tracks" to l10n("در حال بارگذاری قطعه‌ها…", "Loading tracks…"),
    "playlist.last_page_empty" to l10n("در صفحهٔ آخر قطعه‌ای پیدا نشد.", "No tracks found on the last page."),
    "playlist.load_more" to l10n("بارگذاری بیشتر", "Load more"),
    "playlist.sort" to l10n("مرتب‌سازی", "Sort"),
    "playlist.sort_mode_on" to l10n("حالت مرتب‌سازی روشن", "Sort mode on"),
    "playlist.sort_mode_off" to l10n("حالت مرتب‌سازی خاموش", "Sort mode off"),
    "playlist.options" to l10n("گزینه‌های پلی‌لیست", "Playlist options"),
    "playlist.move_up" to l10n("انتقال به بالا", "Move up"),
    "playlist.move_down" to l10n("انتقال به پایین", "Move down"),
    "playlist.liked_empty_title" to l10n(
        "آهنگ‌هایی که می‌پسندید اینجا نمایش داده می‌شوند",
        "Songs you like will appear here",
    ),
    "playlist.liked_empty_helper" to l10n(
        "با زدن نماد قلب، آهنگ‌ها را ذخیره کنید.",
        "Save songs by tapping the heart icon.",
    ),
    "playlist.empty_title" to l10n(
        "بیایید چیزی برای پلی‌لیست شما پیدا کنیم",
        "Let's find something for your playlist",
    ),
    "playlist.empty_helper" to l10n(
        "آهنگ جستجو کنید یا از دستگاه خود موسیقی اضافه کنید.",
        "Search for songs or add music from your device.",
    ),
    "playlist.import_music" to l10n("افزودن موسیقی", "Import music"),

    // Artist collection (Liked / Downloaded for an artist)
    "collection.liked_title" to l10n("پسندیده‌شده‌ها", "Liked"),
    "collection.downloaded_title" to l10n("دانلودشده‌ها", "Downloaded"),
    "collection.artist_overline" to l10n("هنرمند", "ARTIST"),
    "collection.liked_subtitle" to l10n(
        "آهنگ‌هایی از %1\$s که پسندیده‌اید.",
        "Songs you've liked by %1\$s.",
    ),
    "collection.downloaded_subtitle" to l10n(
        "آهنگ‌هایی از %1\$s که از قبل روی این دستگاه هستند.",
        "Songs by %1\$s already on this device.",
    ),
    "collection.liked_empty_title" to l10n(
        "هنوز هیچ آهنگی از %1\$s را نپسندیده‌اید",
        "No liked songs by %1\$s yet",
    ),
    "collection.downloaded_empty_title" to l10n(
        "هنوز چیزی از %1\$s دانلود نشده",
        "Nothing downloaded from %1\$s yet",
    ),
    "collection.liked_empty_helper" to l10n(
        "برای افزودن آهنگ به اینجا، روی نماد قلب آن بزنید.",
        "Tap the heart icon on a song to add it here.",
    ),
    "collection.downloaded_empty_helper" to l10n(
        "برای نگه‌داشتن آهنگ روی این دستگاه، دکمهٔ دانلود آن را بزنید.",
        "Tap the download button on a song to keep it on this device.",
    ),
    "collection.back_to_artist" to l10n("بازگشت به هنرمند", "Back to artist"),
)
