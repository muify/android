package com.muify.app.i18n.strings

/** Translation table for sheet. Keys use the `sheet.*` prefix (or a feature prefix). */
internal val sheetStrings: Map<String, Pair<String, String>> = mapOf(
    // Shared sheet actions
    "sheet.action.add_to_playlist" to l10n("افزودن به پلی‌لیست", "Add to playlist"),
    "sheet.action.search_archive" to l10n("جستجو در Internet Archive", "Search Internet Archive"),
    "sheet.action.import_files" to l10n("درون‌ریزی فایل‌های صوتی", "Import audio files"),
    "sheet.action.add_from_link" to l10n("افزودن از پیوند", "Add from link"),
    "sheet.liked_songs" to l10n("آهنگ‌های پسندیده", "Liked Songs"),

    // Track context menu
    "sheet.track.not_on_device" to l10n("روی این دستگاه نیست", "Not on this device"),
    "sheet.track.play_next" to l10n("پخش بعدی", "Play next"),
    "sheet.track.add_to_queue" to l10n("افزودن به صف پخش", "Add to queue"),
    "sheet.track.download_cloud_hint" to l10n(
        "ذخیرهٔ نسخهٔ آفلاین — در صورت نیاز ابتدا در فضای ابری در صف قرار می‌گیرد",
        "Save an offline copy — queues it in the cloud first if needed",
    ),
    "sheet.track.download_device_hint" to l10n(
        "ذخیرهٔ نسخهٔ آفلاین روی این دستگاه",
        "Save an offline copy to this device",
    ),
    "sheet.track.remove_from_liked" to l10n("حذف از آهنگ‌های پسندیده", "Remove from Liked Songs"),
    "sheet.track.add_to_liked" to l10n("افزودن به آهنگ‌های پسندیده", "Add to Liked Songs"),
    "sheet.track.go_to_playlist" to l10n("رفتن به پلی‌لیست", "Go to playlist"),
    "sheet.track.go_to_album" to l10n("رفتن به آلبوم", "Go to album"),
    "sheet.track.go_to_artist" to l10n("رفتن به هنرمند", "Go to artist"),
    "sheet.track.remove_from_playlist" to l10n("حذف از این پلی‌لیست", "Remove from this playlist"),
    "sheet.track.remove_download" to l10n("حذف دانلود", "Remove download"),
    "sheet.track.delete_from_device" to l10n("حذف از دستگاه", "Delete from device"),
    "sheet.track.delete_title" to l10n("حذف از دستگاه؟", "Delete from device?"),
    "sheet.track.delete_message" to l10n(
        "«%1\$s» از Muify حذف می‌شود و فایل صوتی آن پاک خواهد شد.",
        "“%1\$s” will be removed from Muify and its audio file will be deleted.",
    ),
    "sheet.track.source_manually" to l10n("منبع‌یابی دستی", "SOURCE MANUALLY"),
    "sheet.track.find_source" to l10n("یافتن منبع دقیق دارای مجوز", "Find exact licensed source"),
    "sheet.track.find_source_subtitle" to l10n(
        "نسخه‌ای قابل دانلود را بر اساس عنوان، هنرمند، مدت و نسخه ثبت کنید",
        "Pin a downloadable version by title, artist, duration and version",
    ),
    "sheet.track.search_torrents" to l10n("جستجوی تورنت‌ها", "Search torrents"),
    "sheet.track.search_torrents_subtitle" to l10n(
        "جستجوی رتبه‌بندی‌شده بر اساس کیفیت، با «%1\$s» از پیش واردشده",
        "Quality-ranked search with “%1\$s” pre-filled",
    ),
    "sheet.track.search_archive_subtitle" to l10n(
        "جستجوی «%1\$s» از %2\$s",
        "Look for “%1\$s” by %2\$s",
    ),
    "sheet.track.attach_from_link" to l10n("افزودن صدا از طریق پیوند", "Attach audio from a link"),
    "sheet.track.attach_from_link_subtitle" to l10n(
        "نشانی https مستقیم برای این قطعه",
        "Direct https URL for this track",
    ),
    "sheet.track.import_files_subtitle" to l10n(
        "فایل‌ها را به «فایل‌های محلی» روی این دستگاه اضافه می‌کند",
        "Adds files to Local Files on this device",
    ),
    "sheet.track.refresh_metadata" to l10n("تازه‌سازی فراداده", "Refresh metadata"),
    "sheet.track.refresh_metadata_subtitle" to l10n(
        "جستجوی طرح جلد، سبک‌ها و جزئیات این قطعه",
        "Look up artwork, genres and details for this track",
    ),
    "sheet.track.share_text" to l10n(
        "در حال گوش دادن به «%1\$s» از %2\$s در Muify",
        "Listening to %1\$s by %2\$s on Muify",
    ),
    "sheet.track.hide_info" to l10n("پنهان کردن اطلاعات قطعه", "Hide track info"),
    "sheet.track.show_info" to l10n("اطلاعات قطعه", "Track info"),

    // Track info block
    "sheet.info.musicbrainz_id" to l10n("شناسهٔ MusicBrainz", "MusicBrainz ID"),
    "sheet.info.isrc" to l10n("ISRC", "ISRC"),
    "sheet.info.genres" to l10n("سبک‌ها", "Genres"),
    "sheet.info.tags" to l10n("برچسب‌ها", "Tags"),
    "sheet.info.label" to l10n("ناشر", "Label"),
    "sheet.info.release_date" to l10n("تاریخ انتشار", "Release date"),
    "sheet.info.album_type" to l10n("نوع آلبوم", "Album type"),
    "sheet.info.metadata_sources" to l10n("منابع فراداده", "Metadata sources"),
    "sheet.info.last_enriched" to l10n("آخرین به‌روزرسانی", "Last enriched"),
    "sheet.info.list_separator" to l10n("، ", ", "),
    "sheet.info.on_device" to l10n("روی این دستگاه", "On this device"),
    "sheet.info.yes" to l10n("بله", "Yes"),
    "sheet.info.no" to l10n("خیر", "No"),
    "sheet.info.duration" to l10n("مدت", "Duration"),
    "sheet.info.source" to l10n("منبع", "Source"),
    "sheet.info.licence" to l10n("مجوز", "Licence"),
    "sheet.info.not_specified" to l10n("مشخص نشده", "Not specified"),
    "sheet.info.attribution" to l10n("انتساب", "Attribution"),
    "sheet.info.source_page" to l10n("صفحهٔ منبع", "Source page"),
    "sheet.info.open_source_page" to l10n("باز کردن صفحهٔ منبع", "Open source page"),
    "sheet.info.unknown_source" to l10n("نامشخص", "Unknown"),
    "sheet.info.source_archive" to l10n("Internet Archive", "Internet Archive"),
    "sheet.info.source_direct" to l10n("پیوند مستقیم", "Direct link"),
    "sheet.info.source_import" to l10n("درون‌ریزی‌شده از این دستگاه", "Imported from this device"),
    "sheet.info.source_sample" to l10n("کتابخانهٔ نمونهٔ Muify", "Muify sample library"),
    "sheet.info.source_spotify" to l10n("خروجی Spotify (فقط فراداده)", "Spotify export (metadata only)"),
    "sheet.info.source_catalog" to l10n("کاتالوگ باز (فقط فراداده)", "Open catalog (metadata only)"),
    "sheet.info.source_cloud" to l10n("آرشیو Muify Cloud", "Muify Cloud archive"),
    "sheet.info.source_preview" to l10n("پیش‌نمایش", "Preview"),
    "sheet.info.meta_bundled" to l10n("داده‌های همراه Muify", "Muify bundled data"),
    "sheet.info.meta_spotify_export" to l10n("خروجی Spotify", "Spotify export"),
    "sheet.info.meta_file_tags" to l10n("برچسب‌های فایل", "File tags"),

    // Add to playlist sheet
    "sheet.add_to_playlist.search_placeholder" to l10n("جستجوی پلی‌لیست‌ها", "Search playlists"),
    "sheet.add_to_playlist.playlist_subtitle" to l10n("پلی‌لیست • %1\$s", "Playlist • %1\$s"),
    "sheet.add_to_playlist.added_liked" to l10n("به آهنگ‌های پسندیده اضافه شد", "Added to Liked Songs"),
    "sheet.add_to_playlist.added_to" to l10n("به «%1\$s» اضافه شد", "Added to %1\$s"),
    "sheet.add_to_playlist.no_matches" to l10n(
        "هیچ پلی‌لیستی با «%1\$s» پیدا نشد.",
        "No playlists match “%1\$s”.",
    ),

    // Create / edit / manage playlist
    "sheet.playlist.new" to l10n("پلی‌لیست جدید", "New playlist"),
    "sheet.playlist.name_placeholder" to l10n("نام پلی‌لیست", "Playlist name"),
    "sheet.playlist.description_placeholder" to l10n("توضیح اختیاری اضافه کنید", "Add an optional description"),
    "sheet.playlist.create" to l10n("ایجاد", "Create"),
    "sheet.playlist.edit_details" to l10n("ویرایش جزئیات", "Edit details"),
    "sheet.playlist.pin" to l10n("سنجاق کردن به کتابخانه", "Pin to library"),
    "sheet.playlist.unpin" to l10n("برداشتن سنجاق از کتابخانه", "Unpin from library"),
    "sheet.playlist.download_all" to l10n("دانلود همه", "Download all"),
    "sheet.playlist.not_on_device_one" to l10n(
        "%1\$d قطعه روی این دستگاه نیست",
        "%1\$d track not on this device",
    ),
    "sheet.playlist.not_on_device_many" to l10n(
        "%1\$d قطعه روی این دستگاه نیستند",
        "%1\$d tracks not on this device",
    ),
    "sheet.playlist.share_text" to l10n(
        "به «%1\$s» (%2\$d ترانه) در Muify سر بزنید",
        "Check out %1\$s (%2\$d songs) on Muify",
    ),
    "sheet.playlist.delete" to l10n("حذف پلی‌لیست", "Delete playlist"),
    "sheet.playlist.delete_title" to l10n("حذف پلی‌لیست؟", "Delete playlist?"),
    "sheet.playlist.delete_message" to l10n(
        "«%1\$s» حذف خواهد شد. این کار قابل بازگشت نیست.",
        "“%1\$s” will be deleted. This can't be undone.",
    ),

    // Profile sheet
    "sheet.profile.cloud_account" to l10n("حساب Muify Cloud", "Muify Cloud account"),
    "sheet.profile.local_listener" to l10n("شنوندهٔ محلی", "Local listener"),
    "sheet.profile.local_subtitle" to l10n(
        "موسیقی شما روی همین دستگاه می‌ماند.",
        "Your music lives on this device.",
    ),
    "sheet.profile.account_with_plan" to l10n("حساب %1\$s", "%1\$s account"),
    "sheet.profile.stats_tracks_one" to l10n("%1\$s قطعه", "%1\$s track"),
    "sheet.profile.stats_tracks_many" to l10n("%1\$s قطعه", "%1\$s tracks"),
    "sheet.profile.stats_downloaded" to l10n("%1\$s دانلودشده", "%1\$s downloaded"),
    "sheet.profile.stats_on_device" to l10n("%1\$s روی دستگاه", "%1\$s on device"),
    "sheet.profile.sign_in" to l10n("ورود به Muify Cloud", "Sign in to Muify Cloud"),
    "sheet.profile.account_subtitle" to l10n(
        "%1\$s · مصرف و تنظیمات همگام‌سازی",
        "%1\$s plan · Usage and sync settings",
    ),
    "sheet.profile.sign_in_subtitle" to l10n(
        "کتابخانه‌تان را همگام‌سازی کنید و از پخش ابری استفاده کنید",
        "Sync your library and use cloud streaming",
    ),
    "sheet.profile.settings_privacy" to l10n("تنظیمات و حریم خصوصی", "Settings and privacy"),
    "sheet.profile.downloads" to l10n("دانلودها", "Downloads"),
    "sheet.profile.sources" to l10n("منابع موسیقی", "Music sources"),
    "sheet.profile.about" to l10n("دربارهٔ Muify", "About Muify"),
    "sheet.profile.about_subtitle" to l10n(
        "نسخهٔ %1\$s • پخش‌کنندهٔ آفلاین محلی",
        "Version %1\$s • Local-first offline player",
    ),
    "sheet.profile.about_body" to l10n(
        "Muify یک پخش‌کنندهٔ موسیقی محلی‌محور است. صدا فقط از پرونده‌های ذخیره‌شده روی همین دستگاه پخش می‌شود — هیچ چیزی پخش آنلاین، بارگذاری یا ردیابی نمی‌شود. دانلودهای Internet Archive ضبط‌های دارای مجوز Creative Commons یا مالکیت عمومی هستند و هر قطعه مجوز و انتساب خود را نشان می‌دهد. خروجی‌های Spotify فقط برای ساختن کتابخانه روی این دستگاه استفاده می‌شوند.",
        "Muify is a local-first music player. Audio plays only from files stored on this device — nothing is streamed, uploaded, or tracked. Internet Archive downloads are Creative Commons or public-domain recordings, and each track lists its licence and attribution. Spotify exports are used only to build your library on this device.",
    ),

    // Add music sheet
    "sheet.add_music.title" to l10n("افزودن موسیقی", "Add music"),
    "sheet.add_music.intro" to l10n(
        "Muify صداهای ذخیره‌شده روی این دستگاه را پخش می‌کند. انتخاب کنید قطعهٔ بعدی‌تان از کجا بیاید.",
        "Muify plays audio stored on this device. Choose where your next track comes from.",
    ),
    "sheet.add_music.archive_subtitle" to l10n(
        "انتشارات رایگان Creative Commons و مالکیت عمومی",
        "Free Creative Commons and public-domain releases",
    ),
    "sheet.add_music.import_subtitle" to l10n(
        "MP3، M4A، FLAC، OGG، WAV از این دستگاه",
        "MP3, M4A, FLAC, OGG, WAV from this device",
    ),
    "sheet.add_music.sync_folders" to l10n("همگام‌سازی پوشه‌های گوشی", "Sync phone folders"),
    "sheet.add_music.sync_folders_subtitle" to l10n(
        "پوشه‌های انتخاب‌شده روی این گوشی را با Muify همگام نگه دارید",
        "Keep chosen folders on this phone mirrored into Muify",
    ),
    "sheet.add_music.import_spotify" to l10n("درون‌ریزی کتابخانهٔ Spotify", "Import Spotify library"),
    "sheet.add_music.import_spotify_subtitle" to l10n(
        "Playlist1.json، YourLibrary.json یا خروجی Muify — فقط فراداده",
        "Playlist1.json, YourLibrary.json, or a Muify export — metadata only",
    ),
    "sheet.add_music.add_from_link_subtitle" to l10n(
        "نشانی https مستقیم فایل صوتی که حق استفاده از آن را دارید",
        "Direct https audio URL you have rights to",
    ),
    "sheet.add_music.torrents" to l10n("جستجو یا افزودن تورنت", "Search or add torrents"),
    "sheet.add_music.torrents_subtitle" to l10n(
        "جستجوی بی‌اتلاف‌محور در Torrents-CSV، BT4G، Knaben و TPB، یا افزودن مگنت / .torrent",
        "Lossless-first search on Torrents-CSV, BT4G, Knaben & TPB, or add a magnet / .torrent",
    ),
    "sheet.add_music.footer" to l10n(
        "دانلودها به‌صورت خصوصی در فضای ذخیره‌سازی برنامهٔ Muify نگهداری می‌شوند. هیچ‌چیز از کتابخانهٔ شما بارگذاری نمی‌شود.",
        "Downloads are stored privately in Muify's app storage. Nothing from your library is uploaded.",
    ),

    // Direct URL sheet
    "sheet.direct_url.title_attach" to l10n("افزودن صدا برای قطعه", "Add audio for track"),
    "sheet.direct_url.attach_note" to l10n(
        "صدا به این قطعه پیوست می‌شود.",
        "Audio will be attached to this track.",
    ),
    "sheet.direct_url.title_placeholder" to l10n("عنوان (اختیاری)", "Title (optional)"),
    "sheet.direct_url.artist_placeholder" to l10n("هنرمند (اختیاری)", "Artist (optional)"),
    "sheet.direct_url.album_placeholder" to l10n("آلبوم (اختیاری)", "Album (optional)"),
    "sheet.direct_url.audio_link" to l10n("پیوند صدا", "AUDIO LINK"),
    "sheet.direct_url.rights" to l10n(
        "حق دانلود این صدا را دارم و از دور زدن DRM استفاده نمی‌کنم.",
        "I have the right to download this audio and I'm not bypassing DRM.",
    ),
    "sheet.direct_url.footer" to l10n(
        "فقط پیوندهای عمومی https پذیرفته می‌شوند. Muify بررسی می‌کند که پاسخ، فایل صوتی باشد.",
        "Only public https links are accepted. Muify validates the response is audio.",
    ),
)
