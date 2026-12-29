package com.muify.app.i18n.strings

/** Translation table for HomeScreen. Keys use the `home.*` prefix. */
internal val homeStrings: Map<String, Pair<String, String>> = mapOf(
    // Content filter chips
    "home.chip.all" to l10n("همه", "All"),
    "home.chip.music" to l10n("موسیقی", "Music"),
    "home.chip.playlists" to l10n("پلی‌لیست‌ها", "Playlists"),

    // Empty library
    "home.empty.title" to l10n("کتابخانه‌تان خالی است", "Your library is empty"),
    "home.empty.subtitle" to l10n(
        "فایل‌های صوتی خودتان را اضافه کنید یا موسیقی Creative Commons را از Internet Archive دانلود کنید.",
        "Add your own audio files or download Creative Commons music from the Internet Archive.",
    ),
    "home.empty.add_music" to l10n("افزودن موسیقی", "Add music"),
    "home.empty.search_archive" to l10n("جستجو در Internet Archive", "Search Internet Archive"),

    // Header actions
    "home.profile_open" to l10n("باز کردن پروفایل و تنظیمات", "Open profile and settings"),

    // Sections
    "home.section.jump_back_in" to l10n("ادامهٔ گوش دادن", "Jump back in"),
    "home.section.your_playlists" to l10n("پلی‌لیست‌های شما", "Your playlists"),
    "home.section.downloaded_albums" to l10n("آلبوم‌های دانلودشده", "Downloaded albums"),
    "home.section.recently_played" to l10n("اخیراً پخش‌شده", "Recently played"),
    "home.context.recent_plays" to l10n("پخش‌های اخیر", "Recent plays"),

    // Card titles and subtitles
    "home.card.album" to l10n("آلبوم • %1\$s", "Album • %1\$s"),
    "home.card.song" to l10n("ترانه • %1\$s", "Song • %1\$s"),
    "home.card.playlist" to l10n("پلی‌لیست • %1\$s", "Playlist • %1\$s"),
    "home.playlist.more_options" to l10n("گزینه‌های بیشتر برای %1\$s", "More options for %1\$s"),

    // Internet Archive discover card
    "home.archive.overline" to l10n("رایگان و Creative Commons", "FREE & CREATIVE COMMONS"),
    "home.archive.title" to l10n("چیز تازه‌ای پیدا کنید", "Find something new"),
    "home.archive.subtitle" to l10n(
        "موسیقی کامل را از Internet Archive دانلود کنید.",
        "Download full-length music from the Internet Archive.",
    ),
    "home.archive.search" to l10n("جستجو در آرشیو", "Search the Archive"),

    // Archive genre shortcuts (labels only; the English genre stays the search query)
    "home.genre.jazz" to l10n("جاز", "Jazz"),
    "home.genre.ambient" to l10n("امبینت", "Ambient"),
    "home.genre.electronic" to l10n("الکترونیک", "Electronic"),
    "home.genre.classical" to l10n("کلاسیک", "Classical"),
    "home.genre.piano" to l10n("پیانو", "Piano"),
    "home.genre.lofi" to l10n("لوفای", "Lo-fi"),
    "home.genre.folk" to l10n("فولک", "Folk"),
    "home.genre.rock" to l10n("راک", "Rock"),

    // Empty state under a filter chip
    "home.filtered_empty.music" to l10n("هنوز چیزی برای پخش دانلود نشده.", "Nothing downloaded to play yet."),
    "home.filtered_empty.playlists" to l10n("هنوز پلی‌لیستی برای نمایش نیست.", "No playlists to show yet."),
    "home.filtered_empty.show_all" to l10n("نمایش همه", "Show all"),
)
