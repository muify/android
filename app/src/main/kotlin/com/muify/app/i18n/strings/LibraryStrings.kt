package com.muify.app.i18n.strings

/** Translation table for library. Keys use the `library.*` prefix (or a feature prefix). */
internal val libraryStrings: Map<String, Pair<String, String>> = mapOf(
    // Filter tabs
    "library.filter.playlists" to l10n("پلی‌لیست‌ها", "Playlists"),
    "library.filter.artists" to l10n("هنرمندان", "Artists"),
    "library.filter.albums" to l10n("آلبوم‌ها", "Albums"),
    "library.filter.downloaded" to l10n("دانلودشده‌ها", "Downloaded"),

    // Sort & filter sheet
    "library.sort_filter" to l10n("مرتب‌سازی و فیلتر", "Sort & filter"),
    "library.sort_filter_cd" to l10n("مرتب‌سازی و فیلتر", "Sort and filter"),
    "library.sort_by" to l10n("مرتب‌سازی بر اساس", "SORT BY"),
    "library.sort.recents" to l10n("اخیراً پخش‌شده", "Recents"),
    "library.sort.recently_added" to l10n("به‌تازگی اضافه‌شده", "Recently added"),
    "library.sort.alphabetical" to l10n("الفبایی", "Alphabetical"),
    "library.sort.creator" to l10n("سازنده", "Creator"),
    "library.downloaded_only" to l10n("فقط دانلودشده‌ها", "Downloaded only"),
    "library.view" to l10n("نمایش", "VIEW"),
    "library.view_list" to l10n("فهرست", "List"),
    "library.view_grid" to l10n("شبکه", "Grid"),
    "library.show_all" to l10n("نمایش همه", "Show all"),

    // Header & search
    "library.search_cd" to l10n("جستجو در کتابخانه شما", "Search Your Library"),
    "library.search_placeholder" to l10n("جستجو در کتابخانه شما", "Find in Your Library"),
    "library.close_search" to l10n("بستن جستجو", "Close search"),
    "library.clear_search" to l10n("پاک کردن جستجو", "Clear search"),
    "library.searching" to l10n("در حال جستجو در کتابخانه شما…", "Searching your library…"),
    "library.search.no_matches" to l10n("در کتابخانه شما موردی پیدا نشد", "No matches in your library"),
    "library.search.no_matches_message" to l10n(
        "هیچ‌کدام از آهنگ‌ها، آلبوم‌ها، هنرمندان یا پلی‌لیست‌های کتابخانه شما با «%1\$s» مطابقت ندارد. منابع راه دور از تب جستجو جستجو می‌شوند.",
        "Nothing in your songs, albums, artists or playlists matches “%1\$s”. Remote sources are searched from the Search tab.",
    ),
    "library.search.songs_header" to l10n("آهنگ‌های کتابخانه شما", "Songs in your library"),
    "library.search.albums_header" to l10n("آلبوم‌های کتابخانه شما", "Albums in your library"),
    "library.search.artists_header" to l10n("هنرمندان کتابخانه شما", "Artists in your library"),
    "library.search.playlists_header" to l10n("پلی‌لیست‌های کتابخانه شما", "Playlists in your library"),
    "library.no_results" to l10n("نتیجه‌ای پیدا نشد", "No results found"),
    "library.filter.no_results_message" to l10n(
        "جستجوی دیگری را امتحان کنید یا جستجو را پاک کنید.",
        "Try a different search or clear the search.",
    ),

    // Empty states
    "library.empty_title" to l10n("اولین پلی‌لیست خود را بسازید", "Create your first playlist"),
    "library.empty_subtitle" to l10n(
        "ساده است — پلی‌لیستی از موسیقی ذخیره‌شده روی این دستگاه بسازید.",
        "It's easy — build a playlist of music stored on this device.",
    ),
    "library.create_playlist" to l10n("ساخت پلی‌لیست", "Create playlist"),
    "library.add_music" to l10n("افزودن موسیقی", "Add music"),
    "library.filter.downloaded_only_empty" to l10n(
        "هنوز چیزی دانلود نشده است. «فقط دانلودشده‌ها» را خاموش کنید تا کل کتابخانه‌تان را ببینید.",
        "Nothing here has been downloaded yet. Turn off Downloaded only to see your whole library.",
    ),
    "library.filter.artists_empty" to l10n(
        "هنرمندان وقتی اینجا نمایش داده می‌شوند که قطعه‌های شما شامل نام هنرمند باشند.",
        "Artists appear here when your tracks include artist credits.",
    ),
    "library.filter.albums_empty" to l10n(
        "آلبوم‌ها وقتی اینجا نمایش داده می‌شوند که قطعه‌های شما شامل اطلاعات آلبوم باشند.",
        "Albums appear here when your tracks include album information.",
    ),
    "library.filter.playlists_empty" to l10n(
        "برای شروع ساخت کتابخانه‌تان یک پلی‌لیست بسازید.",
        "Create a playlist to start building your library.",
    ),

    // Downloads
    "library.downloads.empty_title" to l10n("هنوز چیزی دانلود نکرده‌اید", "No downloads yet"),
    "library.downloads.empty_subtitle" to l10n(
        "موسیقی‌ای که از Internet Archive دانلود می‌کنید یا به‌صورت فایل اضافه می‌کنید، اینجا نمایش داده می‌شود.",
        "Music you download from the Internet Archive or add as files appears here.",
    ),
    "library.downloads.search_archive" to l10n("جستجو در Internet Archive", "Search Internet Archive"),
    "library.downloads.no_results_message" to l10n(
        "جستجوی دیگری را امتحان کنید یا جستجو را پاک کنید تا دانلودهایتان را ببینید.",
        "Try a different search or clear it to see your downloads.",
    ),
    "library.downloads.none" to l10n("ترانه‌ای دانلود نشده", "No downloaded tracks"),
    "library.downloads.filtered_count" to l10n(
        "%1\$s از %2\$s ترانه‌های دانلودشده",
        "%1\$s of %2\$s downloaded tracks",
    ),
    "library.downloads.count.one" to l10n("%1\$d ترانه دانلودشده", "%1\$d downloaded track"),
    "library.downloads.count.many" to l10n("%1\$d ترانه دانلودشده", "%1\$d downloaded tracks"),
    "library.downloads.shuffle_cd" to l10n(
        "پخش تصادفی ترانه‌های دانلودشده",
        "Shuffle downloaded tracks",
    ),
    "library.downloads.play_cd" to l10n("پخش ترانه‌های دانلودشده", "Play downloaded tracks"),

    // Row & tile labels
    "library.pinned" to l10n("سنجاق‌شده", "Pinned"),
    "library.more_options_for" to l10n("گزینه‌های بیشتر برای %1\$s", "More options for %1\$s"),
    "library.artist_with_tracks" to l10n("هنرمند • %1\$s", "Artist • %1\$s"),
    "library.album_subtitle" to l10n("آلبوم • %1\$s", "Album • %1\$s"),
    "library.album_subtitle_year" to l10n("آلبوم • %1\$s • %2\$d", "Album • %1\$s • %2\$d"),
)
