package com.muify.app.i18n.strings

/** Translation table for MuifyViewModel snackbars, validation messages, errors and actions. */
internal val viewModelStrings: Map<String, Pair<String, String>> = mapOf(
    // Generic actions
    "vm.undo" to l10n("واگرد", "Undo"),

    // Synced phone folders
    "vm.folder.phone_default" to l10n("پوشهٔ تلفن", "Phone folder"),
    "vm.folder.syncing" to l10n("در حال همگام‌سازی «%1\$s»…", "Syncing “%1\$s”…"),
    "vm.folder.sync_removed" to l10n("همگام‌سازی پوشه حذف شد", "Folder sync removed"),

    // Telegram bot inbox
    "vm.telegram.token_replace" to l10n(
        "برای جایگزینی توکن ذخیره‌شده، توکن جدید ربات را جای‌گذاری کنید.",
        "Paste a new bot token to replace the saved one.",
    ),
    "vm.telegram.token_paste" to l10n(
        "ابتدا توکن ربات BotFather خود را جای‌گذاری کنید.",
        "Paste your BotFather bot token first.",
    ),
    "vm.telegram.connect_failed" to l10n(
        "اتصال با این توکن ربات ممکن نشد. دوباره تلاش کنید.",
        "Couldn't connect that bot token. Try again.",
    ),

    // Cloud archive
    "vm.cloud.connect_failed" to l10n(
        "اتصال به آرشیو ابری ممکن نشد. دوباره تلاش کنید.",
        "Couldn't connect to the cloud archive. Try again.",
    ),

    // Playback & queue
    "vm.play.no_downloads" to l10n(
        "هنوز هیچ ترانهٔ دانلودشده‌ای اینجا نیست.",
        "No downloaded tracks here yet.",
    ),
    "vm.play.download_first" to l10n(
        "برای پخش این اثر ابتدا یک ترانه را دانلود کنید.",
        "Download a track first to play this release.",
    ),
    "vm.liked_songs" to l10n("ترانه‌های پسندیده", "Liked Songs"),
    "vm.queue.download_first" to l10n(
        "پیش از افزودن این ترانه به صف، آن را دانلود کنید.",
        "Download this track before adding it to the queue.",
    ),
    "vm.queue.added" to l10n("به صف اضافه شد", "Added to queue"),
    "vm.queue.add_failed" to l10n(
        "افزودن آن ترانه به صف ممکن نشد.",
        "Couldn't add that track to the queue.",
    ),
    "vm.queue.removed" to l10n("از صف حذف شد", "Removed from queue"),
    "vm.queue.cleared" to l10n("صف پاک شد", "Queue cleared"),

    // Likes & playlists
    "vm.like.added" to l10n("به ترانه‌های پسندیده اضافه شد", "Added to Liked Songs"),
    "vm.like.removed" to l10n("از ترانه‌های پسندیده حذف شد", "Removed from Liked Songs"),
    "vm.playlist.deleted" to l10n("«%1\$s» حذف شد", "Deleted “%1\$s”"),
    "vm.playlist.pin_limit" to l10n(
        "فقط می‌توانید حداکثر %1\$d مورد را سنجاق کنید. ابتدا یکی را از سنجاق خارج کنید.",
        "You can only pin up to %1\$d items. Unpin one first.",
    ),
    "vm.playlist.added_to" to l10n("به %1\$s اضافه شد", "Added to %1\$s"),
    "vm.playlist.removed_from" to l10n("از %1\$s حذف شد", "Removed from %1\$s"),
    "vm.track.deleted" to l10n("«%1\$s» حذف شد", "Deleted “%1\$s”"),

    // Downloads
    "vm.download.already_downloaded" to l10n("از قبل دانلود شده", "Already downloaded"),
    "vm.download.no_link" to l10n(
        "پیوند دانلودی برای این ترانه موجود نیست.",
        "No download link is available for this track.",
    ),
    "vm.download.started" to l10n("دانلود آغاز شد", "Download started"),
    "vm.download.nothing" to l10n("چیزی برای دانلود نیست.", "Nothing to download."),
    "vm.download.downloading_tracks.one" to l10n("در حال دانلود %1\$d ترانه", "Downloading %1\$d track"),
    "vm.download.downloading_tracks.many" to l10n("در حال دانلود %1\$d ترانه", "Downloading %1\$d tracks"),
    "vm.download.no_mp3" to l10n(
        "هیچ ترانهٔ MP3 قابل‌دانلودی در این اثر نیست.",
        "No downloadable MP3 tracks in this release.",
    ),
    "vm.download.pause_failed" to l10n("توقف دانلودها ممکن نشد.", "Couldn't pause downloads."),
    "vm.download.resume_failed" to l10n("ازسرگیری دانلودها ممکن نشد.", "Couldn't resume downloads."),
    "vm.download.stop_failed" to l10n("متوقف‌کردن دانلودها ممکن نشد.", "Couldn't stop downloads."),
    "vm.download.paused.one" to l10n("%1\$d دانلود موقتاً متوقف شد", "Paused %1\$d download"),
    "vm.download.paused.many" to l10n("%1\$d دانلود موقتاً متوقف شد", "Paused %1\$d downloads"),
    "vm.download.pause_none" to l10n("هیچ دانلود فعالی برای توقف نیست", "No active downloads to pause"),
    "vm.download.resumed.one" to l10n("%1\$d دانلود از سر گرفته شد", "Resumed %1\$d download"),
    "vm.download.resumed.many" to l10n("%1\$d دانلود از سر گرفته شد", "Resumed %1\$d downloads"),
    "vm.download.resume_wifi" to l10n(
        "ازسرگیری دانلودها ممکن نشد. به Wi-Fi وصل شوید یا گزینهٔ «دانلود فقط با Wi-Fi» را در تنظیمات خاموش کنید.",
        "Couldn't resume downloads. Connect to Wi-Fi or turn off Wi-Fi-only in Settings.",
    ),
    "vm.download.resume_none" to l10n("هیچ دانلود متوقفی برای ازسرگیری نیست", "No paused downloads to resume"),
    "vm.download.stopped.one" to l10n("%1\$d دانلود متوقف شد", "Stopped %1\$d download"),
    "vm.download.stopped.many" to l10n("%1\$d دانلود متوقف شد", "Stopped %1\$d downloads"),
    "vm.download.stop_none" to l10n("هیچ دانلود فعالی برای توقف نیست", "No active downloads to stop"),
    "vm.download.removed" to l10n("دانلود حذف شد", "Removed download"),

    // Direct links, source labels & fallback names
    "vm.url.invalid" to l10n("یک پیوند صوتی معتبر https:// وارد کنید.", "Enter a valid https:// audio link."),
    "vm.url.https_only" to l10n("فقط پیوندهای https:// پشتیبانی می‌شوند.", "Only https:// links are supported."),
    "vm.url.private_host" to l10n(
        "نشانی‌های شبکهٔ محلی و خصوصی مجاز نیستند.",
        "Local network and private addresses aren't allowed.",
    ),
    "vm.url.credentials" to l10n(
        "پیوندهای دارای اطلاعات ورود داخلی مجاز نیستند.",
        "Links with embedded credentials aren't allowed.",
    ),
    "vm.url.fallback_album" to l10n("تک‌آهنگ‌ها", "Singles"),
    "vm.url.fallback_title" to l10n("ترانهٔ بی‌نام", "Untitled Track"),
    "vm.source.archive" to l10n("Internet Archive", "Internet Archive"),
    "vm.source.direct" to l10n("پیوند مستقیم", "Direct link"),
    "vm.source.catalog" to l10n("کاتالوگ", "Catalog"),
    "vm.source.cloud" to l10n("Muify Cloud", "Muify Cloud"),
    "vm.source.download" to l10n("دانلود", "Download"),

    // Licensed sources (legal matching)
    "vm.sources.track_missing" to l10n("این ترانه دیگر در کتابخانه‌تان نیست.", "This track isn't in your library anymore."),
    "vm.sources.unreachable" to l10n(
        "دسترسی به منابع دارای مجوز ممکن نشد. اتصال خود را بررسی کنید و دوباره تلاش کنید.",
        "Couldn't reach the licensed sources. Check your connection and try again.",
    ),
    "vm.sources.already_local" to l10n("از قبل روی این دستگاه است", "Already on this device"),
    "vm.sources.not_exact" to l10n(
        "این گزینه تطابق دقیقی ندارد، بنابراین سنجاق نشد.",
        "This candidate is not an exact match, so it was not pinned.",
    ),
    "vm.sources.pinned_started" to l10n(
        "دانلود آغاز شد — تطابق دقیق سنجاق شد (%1\$d٪)",
        "Download started — exact match pinned (%1\$d%%)",
    ),

    // Metadata enrichment
    "vm.enrich.refreshing" to l10n("در حال تازه‌سازی فراداده…", "Refreshing metadata…"),
    "vm.enrich.finding" to l10n("در حال یافتن فراداده…", "Finding metadata…"),

    // Torrents
    "vm.torrent.enable_hint" to l10n(
        "تورنت‌ها خاموش هستند. برای استفاده از آن‌ها «فعال کردن تورنت‌ها» را در تنظیمات → منابع موسیقی روشن کنید.",
        "Torrents are off. Turn on “Enable torrents” in Settings → Music sources to use them.",
    ),
    "vm.torrent.origin.file" to l10n("فایل تورنت", "Torrent file"),
    "vm.torrent.origin.magnet" to l10n("پیوند مگنت", "Magnet link"),
    "vm.torrent.origin.link" to l10n("پیوند تورنت", "Torrent link"),
    "vm.torrent.preview.empty" to l10n(
        "ابتدا یک پیوند مگنت یا نشانی .torrent جای‌گذاری کنید.",
        "Paste a magnet link or .torrent URL first.",
    ),
    "vm.torrent.preview.bad_magnet" to l10n(
        "این پیوند مگنت شامل هش اطلاعاتی پشتیبانی‌شدهٔ BitTorrent v1 (urn:btih) نیست.",
        "That magnet link doesn't contain a supported BitTorrent v1 info hash (urn:btih).",
    ),
    "vm.torrent.preview.invalid_input" to l10n(
        "یک پیوند مگنت (magnet:?xt=urn:btih:…) یا یک پیوند https:// به فایل .torrent وارد کنید.",
        "Enter a magnet link (magnet:?xt=urn:btih:…) or an https:// link to a .torrent file.",
    ),
    "vm.torrent.missing_data" to l10n(
        "دادهٔ .torrent موجود نیست. فایل یا پیوند را دوباره انتخاب کنید.",
        "The .torrent data is missing. Choose the file or link again.",
    ),
    "vm.torrent.select_audio" to l10n("حداقل یک فایل صوتی انتخاب کنید.", "Select at least one audio file."),
    "vm.torrent.started" to l10n("دانلود تورنت آغاز شد", "Torrent download started"),
    "vm.torrent.start_failed" to l10n("شروع آن تورنت ممکن نشد.", "Couldn't start that torrent."),
    "vm.torrent.no_item_id" to l10n(
        "این تطابق شناسهٔ آیتم Internet Archive ندارد.",
        "This match has no Internet Archive item identifier.",
    ),
    "vm.torrent.archive_no_audio" to l10n(
        "تورنت Internet Archive هیچ فایل صوتی برای این اثر ندارد.",
        "The Internet Archive torrent has no audio files for this release.",
    ),
    "vm.torrent.started_pinned" to l10n(
        "دانلود تورنت آغاز شد — تطابق دقیق سنجاق شد",
        "Torrent download started — exact match pinned",
    ),
    "vm.torrent.archive_start_failed" to l10n(
        "شروع تورنت Internet Archive ممکن نشد.",
        "Couldn't start the Internet Archive torrent.",
    ),
    "vm.torrent.search.empty_query" to l10n(
        "برای جستجوی تورنت، نام هنرمند، آلبوم یا ترانه را بنویسید.",
        "Type an artist, album or track to search torrents.",
    ),
    "vm.torrent.search.failed" to l10n("جستجوی تورنت ناموفق بود.", "Torrent search failed."),
    "vm.torrent.search.in_library" to l10n(
        "این تورنت از قبل در کتابخانه‌تان است",
        "That torrent is already in your library",
    ),
    "vm.torrent.search.downloading" to l10n(
        "این تورنت از قبل در حال دانلود است",
        "That torrent is already downloading",
    ),
    "vm.torrent.search.paused" to l10n(
        "این تورنت متوقف شده — آن را در پایین از سر بگیرید",
        "That torrent is paused — resume it below",
    ),
    "vm.torrent.search.no_link" to l10n(
        "این نتیجه شامل پیوند مگنت یا .torrent نیست.",
        "This result doesn't include a magnet or .torrent link.",
    ),
    "vm.torrent.search.started_quality" to l10n(
        "دانلود تورنت آغاز شد · %1\$s",
        "Torrent download started · %1\$s",
    ),
    "vm.torrent.search.no_audio" to l10n("آن تورنت هیچ فایل صوتی ندارد.", "That torrent has no audio files."),
    "vm.torrent.pause_failed" to l10n("توقف آن تورنت ممکن نشد.", "Couldn't pause that torrent."),
    "vm.torrent.resume_failed" to l10n("ازسرگیری آن تورنت ممکن نشد.", "Couldn't resume that torrent."),
    "vm.torrent.retry_failed" to l10n("تلاش دوباره برای آن تورنت ممکن نشد.", "Couldn't retry that torrent."),
    "vm.torrent.pause_all_failed" to l10n("توقف تورنت‌ها ممکن نشد.", "Couldn't pause torrents."),
    "vm.torrent.paused.one" to l10n("%1\$d تورنت موقتاً متوقف شد", "Paused %1\$d torrent"),
    "vm.torrent.paused.many" to l10n("%1\$d تورنت موقتاً متوقف شد", "Paused %1\$d torrents"),
    "vm.torrent.pause_none" to l10n("هیچ تورنت فعالی برای توقف نیست", "No active torrents to pause"),
    "vm.torrent.resume_all_failed" to l10n("ازسرگیری تورنت‌ها ممکن نشد.", "Couldn't resume torrents."),
    "vm.torrent.resumed.one" to l10n("%1\$d تورنت از سر گرفته شد", "Resumed %1\$d torrent"),
    "vm.torrent.resumed.many" to l10n("%1\$d تورنت از سر گرفته شد", "Resumed %1\$d torrents"),
    "vm.torrent.resume_wifi" to l10n(
        "ازسرگیری تورنت‌ها ممکن نشد. به Wi-Fi وصل شوید یا گزینهٔ «دانلود فقط با Wi-Fi» را در تنظیمات خاموش کنید.",
        "Couldn't resume torrents. Connect to Wi-Fi or turn off Wi-Fi-only in Settings.",
    ),
    "vm.torrent.resume_none" to l10n("هیچ تورنت متوقفی برای ازسرگیری نیست", "No paused torrents to resume"),
    "vm.torrent.stop_all_failed" to l10n("متوقف‌کردن تورنت‌ها ممکن نشد.", "Couldn't stop torrents."),
    "vm.torrent.stopped.one" to l10n("%1\$d تورنت متوقف شد", "Stopped %1\$d torrent"),
    "vm.torrent.stopped.many" to l10n("%1\$d تورنت متوقف شد", "Stopped %1\$d torrents"),
    "vm.torrent.stop_none" to l10n("هیچ تورنت فعالی برای توقف نیست", "No active torrents to stop"),
    "vm.torrent.files_failed" to l10n("تغییر فایل‌های انتخاب‌شده ممکن نشد.", "Couldn't change the selected files."),
    "vm.torrent.file_open_failed" to l10n("باز کردن آن فایل ممکن نشد.", "Couldn't open that file."),
    "vm.torrent.url_invalid" to l10n("یک پیوند .torrent معتبر https:// وارد کنید.", "Enter a valid https:// .torrent link."),
    "vm.torrent.url_https_only" to l10n("فقط پیوندهای .torrent با https:// پشتیبانی می‌شوند.", "Only https:// .torrent links are supported."),
    "vm.torrent.fetch_http" to l10n(
        "دریافت آن پیوند .torrent ممکن نشد (HTTP %1\$d).",
        "Couldn't fetch that .torrent link (HTTP %1\$d).",
    ),
    "vm.torrent.fetch_html" to l10n("آن پیوند یک صفحهٔ وب است، نه فایل .torrent.", "That link is a web page, not a .torrent file."),
    "vm.torrent.fetch_empty" to l10n("سرور پاسخ خالی فرستاد.", "The server sent an empty response."),
    "vm.torrent.too_large" to l10n(
        "آن فایل .torrent بیش از حد بزرگ است (حداکثر %1\$d مگابایت).",
        "That .torrent file is too large (max %1\$d MB).",
    ),
    "vm.torrent.unreadable" to l10n("آن تورنت خوانده نشد.", "That torrent couldn't be read."),
    "vm.torrent.unreadable_retry" to l10n(
        "آن تورنت خوانده نشد. فایل یا پیوند را بررسی کنید و دوباره تلاش کنید.",
        "That torrent couldn't be read. Check the file or link and try again.",
    ),
    "vm.torrent.import.partial" to l10n(
        "از %2\$d فایل تورنت، %1\$d فایل وارد شد",
        "Torrent imported %1\$d of %2\$d files",
    ),
    "vm.torrent.import.complete.one" to l10n(
        "تورنت کامل شد — %1\$d قطعه به کتابخانه‌تان اضافه شد",
        "Torrent complete — added %1\$d track to your library",
    ),
    "vm.torrent.import.complete.many" to l10n(
        "تورنت کامل شد — %1\$d قطعه به کتابخانه‌تان اضافه شد",
        "Torrent complete — added %1\$d tracks to your library",
    ),
    "vm.torrent.import.failed" to l10n("فایل‌های تورنت به‌عنوان صدا خوانده نشدند", "Torrent files couldn't be read as audio"),
    "vm.torrent.import.already" to l10n(
        "تورنت کامل شد — از قبل در کتابخانه‌تان است",
        "Torrent complete — already in your library",
    ),

    // Imports
    "vm.import.running" to l10n("یک ورود دیگر هنوز در حال اجراست.", "Another import is still running."),
    "vm.import.unsupported" to l10n(
        "ورود آن فایل ممکن نشد. مطمئن شوید که یک بستهٔ Muify یا فایل JSON خروجی Spotify است.",
        "Couldn't import that file. Make sure it's a Muify bundle or Spotify export JSON.",
    ),
    "vm.import.failed" to l10n("ورود ناموفق بود.", "Import failed."),
    "vm.import.added.one" to l10n("%1\$d قطعه به فایل‌های محلی اضافه شد", "Added %1\$d track to Local Files"),
    "vm.import.added.many" to l10n("%1\$d قطعه به فایل‌های محلی اضافه شد", "Added %1\$d tracks to Local Files"),
    "vm.import.partial.one" to l10n(
        "%1\$d مورد اضافه شد، %2\$d فایل خوانده نشد",
        "Added %1\$d, couldn't read %2\$d file",
    ),
    "vm.import.partial.many" to l10n(
        "%1\$d مورد اضافه شد، %2\$d فایل خوانده نشد",
        "Added %1\$d, couldn't read %2\$d files",
    ),
    "vm.import.audio_failed" to l10n("آن فایل‌ها به‌عنوان صدا خوانده نشدند.", "Those files couldn't be read as audio."),
    "vm.import.files_failed" to l10n("ورود آن فایل‌ها ممکن نشد.", "Couldn't import those files."),
    "vm.import.nothing_new" to l10n("چیز جدیدی برای ورود نیست", "Nothing new to import"),
    "vm.import.summary.playlists_updated.one" to l10n("%1\$d پلی‌لیست به‌روزرسانی شد", "%1\$d playlist updated"),
    "vm.import.summary.playlists_updated.many" to l10n("%1\$d پلی‌لیست به‌روزرسانی شد", "%1\$d playlists updated"),
    "vm.import.summary.complete" to l10n("ورود کامل شد", "Import complete"),
    "vm.import.summary.imported" to l10n("وارد شد: %1\$s", "Imported %1\$s"),
    "vm.import.summary.join" to l10n(" و ", " and "),
)
