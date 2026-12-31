package com.muify.app.i18n.strings

/** Translation table for SearchScreen. Keys use the `search.*` prefix. */
internal val searchStrings: Map<String, Pair<String, String>> = mapOf(
    // Filter chips and section headings
    "search.filter.all" to l10n("همه", "All"),
    "search.filter.songs" to l10n("ترانه‌ها", "Songs"),
    "search.filter.artists" to l10n("هنرمندان", "Artists"),
    "search.filter.albums" to l10n("آلبوم‌ها", "Albums"),
    "search.filter.playlists" to l10n("پلی‌لیست‌ها", "Playlists"),

    // Playback context label for local results
    "search.context_name" to l10n("نتایج جستجو", "Search results"),

    // Unified loading / error
    "search.loading" to l10n("در حال جستجو…", "Searching…"),
    "search.error" to l10n("جستجو موقتاً در دسترس نیست. دوباره تلاش کنید.", "Search is temporarily unavailable. Try again."),

    // Search field
    "search.hint" to l10n("چه چیزی می‌خواهید پخش کنید؟", "What do you want to play?"),
    "search.clear" to l10n("پاک کردن جستجو", "Clear search"),

    // Recent searches
    "search.recent.title" to l10n("جستجوهای اخیر", "Recent searches"),
    "search.recent.clear_all" to l10n("پاک کردن همه", "Clear all"),
    "search.recent.remove" to l10n("حذف %1\$s از جستجوهای اخیر", "Remove %1\$s from recent searches"),

    // Browse categories (labels only; the stable English id stays the search query)
    "search.browse.title" to l10n("مرور همه", "Browse all"),
    "search.browse.pop" to l10n("پاپ", "Pop"),
    "search.browse.hip_hop" to l10n("هیپ‌هاپ", "Hip-Hop"),
    "search.browse.rock" to l10n("راک", "Rock"),
    "search.browse.electronic" to l10n("الکترونیک", "Electronic"),
    "search.browse.chill" to l10n("چیل", "Chill"),
    "search.browse.jazz" to l10n("جاز", "Jazz"),
    "search.browse.classical" to l10n("کلاسیک", "Classical"),
    "search.browse.ambient" to l10n("امبینت", "Ambient"),
    "search.browse.piano" to l10n("پیانو", "Piano"),
    "search.browse.lofi" to l10n("لوفای", "Lo-fi"),
    "search.browse.indie" to l10n("ایندی", "Indie"),
    "search.browse.focus" to l10n("تمرکز", "Focus"),

    // Results
    "search.section.top_result" to l10n("نتیجهٔ برتر", "Top result"),
    "search.card.song" to l10n("ترانه • %1\$s", "Song • %1\$s"),
    "search.card.album" to l10n("آلبوم • %1\$s", "Album • %1\$s"),
    "search.card.playlist" to l10n("پلی‌لیست • %1\$s", "Playlist • %1\$s"),
    "search.top.play" to l10n("پخش %1\$s", "Play %1\$s"),
    "search.top.pause" to l10n("توقف %1\$s", "Pause %1\$s"),
    "search.no_results.songs" to l10n("ترانه‌ای پیدا نشد", "No songs found"),
    "search.no_results.artists" to l10n("هنرمندی پیدا نشد", "No artists found"),
    "search.no_results.albums" to l10n("آلبومی پیدا نشد", "No albums found"),
    "search.no_results.playlists" to l10n("پلی‌لیستی پیدا نشد", "No playlists found"),
    "search.empty.title" to l10n("نتیجه‌ای برای «%1\$s» پیدا نشد", "No results found for “%1\$s”"),
    "search.empty.subtitle" to l10n(
        "املای عبارت را بررسی کنید یا کلمه‌های دیگری را امتحان کنید.",
        "Please check your spelling or try different keywords.",
    ),

    // Cloud Archive results
    "search.section.cloud" to l10n("از آرشیو ابری", "From the Cloud Archive"),
    "search.section.cloud_songs" to l10n("ترانه‌های آرشیو ابری", "Songs from the Cloud Archive"),
    "search.section.cloud_albums" to l10n("آلبوم‌های آرشیو ابری", "Albums from the Cloud Archive"),
    "search.section.cloud_artists" to l10n("هنرمندان آرشیو ابری", "Artists from the Cloud Archive"),
    "search.cloud.loading" to l10n("در حال جستجو در آرشیو ابری…", "Searching the Cloud Archive…"),
    "search.cloud_error" to l10n("بارگذاری نتایج آرشیو ابری ناموفق بود", "Couldn't load Cloud Archive results"),
    "search.cloud_album_error" to l10n(
        "جزئیات این آلبوم از آرشیو ابری بارگذاری نشد. دوباره تلاش کنید.",
        "Couldn't load that album from the Cloud Archive. Try again.",
    ),
    "search.cloud_artist_error" to l10n(
        "اطلاعات این هنرمند از آرشیو ابری بارگذاری نشد. دوباره تلاش کنید.",
        "Couldn't load that artist from the Cloud Archive. Try again.",
    ),
    "search.cloud_track_error" to l10n(
        "این قطعه از آرشیو ابری اضافه نشد. دوباره تلاش کنید.",
        "Couldn't add that track from the Cloud Archive. Try again.",
    ),

    // Catalog results
    "search.section.catalog" to l10n("از کاتالوگ", "From the catalog"),
    "search.section.catalog_songs" to l10n("ترانه‌های کاتالوگ", "Songs from the catalog"),
    "search.section.catalog_albums" to l10n("آلبوم‌های کاتالوگ", "Albums from the catalog"),
    "search.section.catalog_artists" to l10n("هنرمندان کاتالوگ", "Artists from the catalog"),
    "search.catalog.loading" to l10n("در حال جستجو در کاتالوگ‌ها…", "Searching open catalogs…"),
    "search.catalog.opening" to l10n("در حال بارگذاری جزئیات کامل…", "Loading complete details…"),
    "search.catalog_error" to l10n("بارگذاری نتایج کاتالوگ ناموفق بود", "Couldn't load catalog results"),
    "search.catalog_album_error" to l10n(
        "فهرست قطعات این آلبوم بارگذاری نشد. دوباره تلاش کنید.",
        "Couldn't load that album's tracklist. Try again.",
    ),
    "search.catalog_artist_error" to l10n(
        "اطلاعات این هنرمند بارگذاری نشد. دوباره تلاش کنید.",
        "Couldn't load that artist. Try again.",
    ),
    "search.catalog_track_error" to l10n(
        "این قطعه اضافه نشد. دوباره تلاش کنید.",
        "Couldn't add that track. Try again.",
    ),

    // Internet Archive results
    "search.section.archive" to l10n("از Internet Archive", "From the Internet Archive"),
    "search.archive.loading" to l10n("در حال جستجو در Internet Archive…", "Searching the Internet Archive…"),
    "search.archive_error" to l10n(
        "بارگذاری نتایج Internet Archive ناموفق بود",
        "Couldn't load Internet Archive results",
    ),
)
