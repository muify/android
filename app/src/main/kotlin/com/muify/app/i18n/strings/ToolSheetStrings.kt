package com.muify.app.i18n.strings

/** Translation table for TorrentSheet, FolderSyncSheet and LegalSourceSheet (`torrent.*`, `folder.*`, `legal.*`). */
internal val toolSheetStrings: Map<String, Pair<String, String>> = mapOf(
    // TorrentSheet — sheet header, search and direct add
    "torrent.title" to l10n("جستجو و دانلود تورنت", "Torrent search & downloads"),
    "torrent.intro" to l10n(
        "در Torrents-CSV، BT4G، Knaben و The Pirate Bay موسیقی جستجو کنید؛ نتایج با انتشارهای Hi-Res و بی‌اتلاف در اولویت نمایش داده می‌شوند. می‌توانید هر فایل تورنت، نشانی تورنت یا پیوند مگنت را هم اضافه کنید. Muify فقط فایل‌های صوتی را انتخاب و در «فایل‌های محلی» وارد می‌کند.",
        "Search Torrents-CSV, BT4G, Knaben and The Pirate Bay for music, ranked with Hi-Res and lossless releases first. You can also add any .torrent file, .torrent URL or magnet link. Muify selects audio files only and imports them into Local Files.",
    ),
    "torrent.search.placeholder" to l10n(
        "هنرمند، آلبوم یا قطعه — مثلاً Kai Engel FLAC",
        "Artist, album or track — e.g. Kai Engel FLAC",
    ),
    "torrent.search.searching" to l10n("در حال جستجو…", "Searching…"),
    "torrent.search.action" to l10n("جستجوی تورنت‌ها", "Search torrents"),
    "torrent.add_directly" to l10n("یا تورنت را مستقیم اضافه کنید", "Or add a torrent directly"),
    "torrent.choose_file" to l10n("انتخاب فایل تورنت", "Choose .torrent"),
    "torrent.hide_link" to l10n("پنهان کردن فیلد پیوند", "Hide link field"),
    "torrent.magnet_url" to l10n("مگنت / URL", "Magnet / URL"),
    "torrent.link.placeholder" to l10n(
        "magnet:?xt=urn:btih:… یا https://archive.org/…_archive.torrent",
        "magnet:?xt=urn:btih:… or https://archive.org/…_archive.torrent",
    ),
    "torrent.link.reading" to l10n("در حال خواندن…", "Reading…"),
    "torrent.link.check" to l10n("بررسی پیوند", "Check link"),
    "torrent.reading_details" to l10n("در حال خواندن جزئیات تورنت…", "Reading torrent details…"),

    // TorrentSheet — task list
    "torrent.your_torrents" to l10n("تورنت‌های شما", "Your torrents"),
    "torrent.clear_finished" to l10n("پاک کردن تمام‌شده‌ها", "Clear finished"),
    "torrent.active_count" to l10n("%1\$d فعال", "%1\$d active"),
    "torrent.paused_count" to l10n("%1\$d متوقف‌شده", "%1\$d paused"),
    "torrent.pause_all" to l10n("توقف موقت همه", "Pause all"),
    "torrent.resume_all" to l10n("ازسرگیری همه", "Resume all"),
    "torrent.stop_all" to l10n("توقف همه", "Stop all"),
    "torrent.empty" to l10n(
        "هنوز تورنتی دانلود نشده است. در بالا یک فایل تورنت، نشانی تورنت Internet Archive یا پیوند مگنت اضافه کنید. صداهای تکمیل‌شده در «فایل‌های محلی» و کتابخانه شما نمایش داده می‌شوند.",
        "No torrent downloads yet. Add a .torrent file, an Internet Archive torrent URL, or a magnet link above. Completed audio appears in Local Files and in your Library.",
    ),
    "torrent.disclaimer" to l10n(
        "BitTorrent هنگام دانلود، قطعه‌ها را با همتاهای دیگر به اشتراک می‌گذارد. Muify انتخاب را به فایل‌های صوتی محدود می‌کند، هنگام لغو متوقف می‌شود و هرگز هنگام روشن‌شدن دستگاه شروع نمی‌شود. نتایج جستجو از فهرست‌های عمومی شخص ثالث (Torrents-CSV، BT4G، Knaben و The Pirate Bay) می‌آید؛ Muify هیچ فهرستی را میزبانی یا همراه خود ندارد.",
        "BitTorrent shares pieces with other peers while downloading. Muify limits selection to audio files, pauses when you cancel, and never starts at boot. Search results come from third-party public indexes (Torrents-CSV, BT4G, Knaben and The Pirate Bay); Muify doesn't host or bundle any catalogue.",
    ),

    // TorrentSheet — preview card
    "torrent.preview.selected_audio.one" to l10n("%1\$d از %2\$d فایل صوتی", "%1\$d of %2\$d audio file"),
    "torrent.preview.selected_audio.many" to l10n("%1\$d از %2\$d فایل صوتی", "%1\$d of %2\$d audio files"),
    "torrent.preview.non_audio_ignored.one" to l10n("%1\$d فایل غیرصوتی نادیده گرفته شد", "%1\$d non-audio file ignored"),
    "torrent.preview.non_audio_ignored.many" to l10n("%1\$d فایل غیرصوتی نادیده گرفته شد", "%1\$d non-audio files ignored"),
    "torrent.preview.magnet_link" to l10n("پیوند مگنت", "Magnet link"),
    "torrent.preview.files_later" to l10n(
        "فایل‌ها پس از بارگذاری جزئیات تورنت نمایش داده می‌شوند",
        "Files appear after torrent details load",
    ),
    "torrent.preview.licence" to l10n("مجوز: %1\$s", "Licence: %1\$s"),
    "torrent.preview.no_audio" to l10n(
        "این تورنت هیچ فایل صوتی پشتیبانی‌شده‌ای ندارد (MP3، M4A، FLAC، OGG/Opus، WAV، WebM).",
        "This torrent doesn't contain any supported audio files (MP3, M4A, FLAC, OGG/Opus, WAV, WebM).",
    ),
    "torrent.preview.select_audio" to l10n("انتخاب فایل‌های صوتی", "Select audio files"),
    "torrent.preview.more_audio" to l10n(
        "+%1\$d فایل صوتی دیگر (همه به‌طور پیش‌فرض قابل انتخاب‌اند)",
        "+%1\$d more audio files (all are selectable by default)",
    ),
    "torrent.preview.fetch_first" to l10n(
        "Muify ابتدا فهرست فایل‌ها را دریافت می‌کند، همه فایل‌های صوتی را خودکار انتخاب می‌کند و فایل‌های غیرصوتی را نادیده می‌گیرد. هنگام دانلود می‌توانید انتخاب را در پایین تغییر دهید.",
        "Muify will fetch the file list first, select every audio file automatically, and ignore non-audio files. You can adjust the selection below while it downloads.",
    ),
    "torrent.action.select_audio" to l10n("فایل‌های صوتی را انتخاب کنید", "Select audio files"),
    "torrent.action.download_audio.one" to l10n("دانلود %1\$d فایل صوتی · %2\$s", "Download %1\$d audio file · %2\$s"),
    "torrent.action.download_audio.many" to l10n("دانلود %1\$d فایل صوتی · %2\$s", "Download %1\$d audio files · %2\$s"),
    "torrent.action.fetch_download" to l10n("دریافت جزئیات و دانلود صدا", "Fetch details and download audio"),

    // TorrentSheet — search results
    "torrent.search.scanning" to l10n(
        "جستجو در ۴ فهرست موسیقی — اولویت با بی‌اتلاف‌ها…",
        "Searching 4 music indexes — ranking lossless first…",
    ),
    "torrent.search.results" to l10n("نتایج جستجو", "Search results"),
    "torrent.search.results_count" to l10n("نتایج جستجو · %1\$d", "Search results · %1\$d"),
    "torrent.search.no_matches" to l10n("نتیجه‌ای نیست", "No matches"),
    "torrent.search.quality_ranked" to l10n("مرتب‌شده بر اساس کیفیت", "Quality-ranked"),
    "torrent.search.no_results" to l10n(
        "هیچ تورنتی برای «%1\$s» پیدا نشد. نام ساده‌تری از هنرمند یا آلبوم را امتحان کنید، یا در پایین یک فایل تورنت یا پیوند مگنت اضافه کنید.",
        "No torrents found for “%1\$s”. Try a simpler artist/album name, or add a .torrent or magnet below.",
    ),
    "torrent.search.some_unavailable" to l10n(" برخی منابع در دسترس نبودند.", " Some sources were unavailable."),
    "torrent.search.more_results" to l10n(
        "+%1\$d نتیجه دیگر — برای محدودتر کردن، FLAC، 24bit یا نام آلبوم را اضافه کنید.",
        "+%1\$d more results — add FLAC, 24bit or the album name to narrow it down.",
    ),
    "torrent.search.errors_prefix" to l10n(
        "برخی منابع در دسترس نبودند: %1\$s",
        "Some sources were unavailable: %1\$s",
    ),

    // TorrentSheet — search hit card and quality pills
    "torrent.hit.seeding" to l10n("%1\$d سیدر", "%1\$d seeding"),
    "torrent.hit.no_seeders" to l10n("بدون سیدر", "no seeders"),
    "torrent.hit.leeching" to l10n("%1\$d لیچر", "%1\$d leeching"),
    "torrent.hit.seeder_count" to l10n("تعداد سیدر", "seeder count"),
    "torrent.quality.hi_res" to l10n("Hi-Res", "Hi-Res"),
    "torrent.quality.lossless" to l10n("بی‌اتلاف", "Lossless"),
    "torrent.quality.high" to l10n("بیت‌ریت بالا", "High bitrate"),
    "torrent.quality.mp3" to l10n("MP3", "MP3"),
    "torrent.quality.other" to l10n("سایر", "Other"),
    "torrent.quality.unknown" to l10n("نامشخص", "Unknown"),

    // TorrentSheet — task status lines and actions
    "torrent.status.fetching" to l10n("در حال دریافت جزئیات تورنت…", "Fetching torrent details…"),
    "torrent.status.checking" to l10n("بررسی فایل‌ها… %1\$d٪", "Checking files… %1\$d%%"),
    "torrent.status.percent" to l10n("%1\$d٪", "%1\$d%%"),
    "torrent.status.downloaded_of" to l10n("%1\$s از %2\$s", "%1\$s of %2\$s"),
    "torrent.status.rate" to l10n("%1\$s در ثانیه", "%1\$s/s"),
    "torrent.status.peers.one" to l10n("%1\$d همتا", "%1\$d peer"),
    "torrent.status.peers.many" to l10n("%1\$d همتا", "%1\$d peers"),
    "torrent.status.importing" to l10n("در حال افزودن صدا به کتابخانه شما…", "Adding audio to your library…"),
    "torrent.status.imported_partial" to l10n(
        "%1\$d از %2\$d فایل وارد شد · %3\$d فایل خوانده نشد",
        "Imported %1\$d of %2\$d files · %3\$d couldn't be read",
    ),
    "torrent.status.added.one" to l10n("%1\$d قطعه به کتابخانه شما اضافه شد", "Added %1\$d track to your library"),
    "torrent.status.added.many" to l10n("%1\$d قطعه به کتابخانه شما اضافه شد", "Added %1\$d tracks to your library"),
    "torrent.status.unreadable" to l10n(
        "فایل‌های دانلودشده به‌عنوان صدا خوانده نشدند",
        "The downloaded files couldn't be read as audio",
    ),
    "torrent.status.complete_in_library" to l10n(
        "تکمیل شد — از قبل در کتابخانه شماست",
        "Complete — already in your library",
    ),
    "torrent.status.failed" to l10n("دانلود تورنت ناموفق بود", "Torrent download failed"),
    "torrent.status.cancelled" to l10n("لغو شد", "Cancelled"),
    "torrent.origin.default" to l10n("تورنت", "Torrent"),
    "torrent.audio_count.one" to l10n("%1\$d فایل صوتی", "%1\$d audio file"),
    "torrent.audio_count.many" to l10n("%1\$d فایل صوتی", "%1\$d audio files"),
    "torrent.task.audio_selected" to l10n("%1\$d/%2\$d صوتی انتخاب شده", "%1\$d/%2\$d audio selected"),
    "torrent.task.hide_files" to l10n("پنهان کردن فایل‌ها", "Hide files"),
    "torrent.task.files_summary" to l10n("فایل‌ها (%1\$d از %2\$d صوتی)", "Files (%1\$d of %2\$d audio)"),
    "torrent.task.more_audio" to l10n("+%1\$d فایل صوتی دیگر", "+%1\$d more audio files"),
    "torrent.task.ignored.one" to l10n(
        "%1\$d فایل غیرصوتی نادیده گرفته می‌شود و هرگز دانلود نمی‌شود.",
        "%1\$d non-audio file is ignored and never downloaded.",
    ),
    "torrent.task.ignored.many" to l10n(
        "%1\$d فایل غیرصوتی نادیده گرفته می‌شوند و هرگز دانلود نمی‌شوند.",
        "%1\$d non-audio files are ignored and never downloaded.",
    ),
    "torrent.task.unreadable" to l10n("خوانده‌نشدنی: %1\$s", "Unreadable: %1\$s"),
    "torrent.action.resume" to l10n("ازسرگیری", "Resume"),
    "torrent.action.remove_from_list" to l10n("حذف از فهرست", "Remove from list"),

    // FolderSyncSheet
    "folder.title" to l10n("پوشه‌های تلفن", "Phone folders"),
    "folder.intro" to l10n(
        "پوشه‌های موسیقی روی این تلفن را انتخاب کنید. Muify آن‌ها را خودکار آینه می‌کند: هر بار که پوشه تغییر کند، برنامه باز شود یا به پیش‌زمینه برگردد و به‌طور دوره‌ای هنگام باز بودن، دوباره بررسی می‌کند — صداهای جدید وارد می‌شوند، فایل‌های تغییریافته به‌روز می‌شوند و ترانه‌های حذف‌شده از پوشه پاک می‌شوند. ترانه‌های همگام‌شده در «فایل‌های محلی» و کتابخانه شما نمایش داده می‌شوند.",
        "Choose music folders on this phone. Muify mirrors them automatically: it rescans when a folder changes, when the app opens or returns to the foreground, and every so often while open — importing new audio, updating changed files, and removing songs deleted from the folder. Synced songs appear in Local Files and in your Library.",
    ),
    "folder.choose" to l10n("انتخاب پوشه", "Choose folder"),
    "folder.verifying" to l10n("در حال بررسی…", "Verifying…"),
    "folder.syncing" to l10n("در حال همگام‌سازی…", "Syncing…"),
    "folder.sync_all" to l10n("همگام‌سازی همه", "Sync all"),
    "folder.verify_help" to l10n(
        "همگام‌سازی نام‌ها، اندازه‌ها و تاریخ‌ها را خودکار بررسی می‌کند. «بررسی محتوا» همه فایل‌ها را می‌خواند تا ویرایش‌های خاموش را تشخیص دهد.",
        "Sync checks names, sizes and dates automatically. Verify contents reads every file to catch silent edits.",
    ),
    "folder.verify_contents" to l10n("بررسی محتوا", "Verify contents"),
    "folder.synced_heading" to l10n("پوشه‌های همگام‌شده", "Synced folders"),
    "folder.synced_heading_count" to l10n("پوشه‌های همگام‌شده · %1\$d", "Synced folders · %1\$d"),
    "folder.empty" to l10n(
        "هنوز هیچ پوشه‌ای همگام نشده است. «انتخاب پوشه» را بزنید تا پوشه‌ای روی این تلفن که موسیقی دارد (مثلاً Download یا Music) انتخاب کنید.",
        "No folders are synced yet. Tap Choose folder to pick a folder on this phone that contains music (for example Download or Music).",
    ),
    "folder.remove.title" to l10n("همگام‌سازی پوشه حذف شود؟", "Remove folder sync?"),
    "folder.remove.message" to l10n(
        "همگام‌سازی «%1\$s» متوقف می‌شود. ترانه‌هایی که قبلاً در Muify وارد شده‌اند در کتابخانه شما باقی می‌مانند.",
        "“%1\$s” will stop syncing. Songs already imported into Muify stay in your library.",
    ),
    "folder.footer" to l10n(
        "پوشه‌ها از طریق انتخابگر سیستمی Android خوانده می‌شوند؛ Muify هنگام همگام‌سازی صدا را در فضای ذخیره‌سازی خصوصی خود کپی می‌کند و مجوز پوشه را روی همین دستگاه نگه می‌دارد. حذف یک پوشه همگام‌شده هرگز فایل‌های تلفن شما را پاک نمی‌کند.",
        "Folders are read through Android's system picker; Muify copies audio into its private storage while syncing and keeps the folder permission on this device. Removing a synced folder never deletes files from your phone.",
    ),
    "folder.progress.scanning" to l10n("در حال پیمایش «%1\$s»…", "Scanning “%1\$s”…"),
    "folder.progress.verifying" to l10n("در حال بررسی «%1\$s»…", "Verifying “%1\$s”…"),
    "folder.progress.syncing" to l10n("در حال همگام‌سازی «%1\$s»", "Syncing “%1\$s”"),
    "folder.file_count.one" to l10n("%1\$d فایل صوتی", "%1\$d audio file"),
    "folder.file_count.many" to l10n("%1\$d فایل صوتی", "%1\$d audio files"),
    "folder.never_synced" to l10n("هرگز همگام نشده", "Never synced"),
    "folder.last_synced" to l10n("آخرین همگام‌سازی: %1\$s", "Last synced: %1\$s"),
    "folder.verify" to l10n("بررسی", "Verify"),
    "folder.sync_now" to l10n("همگام‌سازی فوری", "Sync now"),

    // LegalSourceSheet
    "legal.title" to l10n("یافتن منبع مجاز دقیق", "Find exact licensed source"),
    "legal.intro" to l10n(
        "Muify عنوان، هنرمند اصلی، آلبوم، مدت، سال و برچسب‌های نسخه را فقط با منابع مجاز تطبیق می‌دهد. ریمیکس‌ها، اجرای زنده، آکوستیک، دمو، کاورها و مغایرت‌های ریمستر رد می‌شوند. هیچ چیزی از ربات‌های غیررسمی یا استخراج‌کننده‌های پخش جستجو نمی‌شود.",
        "Muify matches title, primary artist, album, duration, year and version tags against licensed sources only. Remixes, live, acoustic, demo, covers and remaster mismatches are rejected. Nothing from unofficial bots or streaming rippers is searched.",
    ),
    "legal.footer" to l10n(
        "دانلود فقط از منابع مجاز. ضبط‌های تجاری ممکن است تطبیق قانونی نداشته باشند؛ Muify هرگز این خلأ را از منابع غیررسمی پر نمی‌کند.",
        "Only downloads from licensed sources. Commercial recordings may have no legal match; Muify never fills that gap from unofficial sources.",
    ),
    "legal.searching" to l10n("در حال مقایسه فراداده‌ها در منابع مجاز…", "Comparing metadata on licensed sources…"),
    "legal.searching.track" to l10n("«%1\$s» از %2\$s", "“%1\$s” by %2\$s"),
    "legal.error.title" to l10n("جستجو در منابع مجاز انجام نشد", "Couldn't search licensed sources"),
    "legal.nomatch.title" to l10n("هیچ تطبیق دقیق مجازی پیدا نشد", "No licensed exact match found"),
    "legal.nomatch.body" to l10n(
        "فهرست‌های Creative Commons / مالکیت عمومی که Muify می‌تواند قانوناً از آن‌ها دانلود کند نسخه‌ای ندارند که به‌اندازه کافی با این ضبط مطابقت داشته باشد. همه ترانه‌ها در پلی‌لیست‌های شما قابل مشاهده می‌مانند؛ همچنان می‌توانید صدا را از فایل یا پیوندی که خودتان دارید پیوست کنید.",
        "The Creative Commons / public-domain catalogues Muify can legally download from don't contain a version that matches this recording closely enough. All songs stay visible in your playlists; you can still attach audio from a file or link you own.",
    ),
    "legal.section.exact" to l10n("تطبیق‌های دقیق", "Exact matches"),
    "legal.section.possible" to l10n("تطبیق‌های احتمالی — سنجاق‌نشده", "Possible matches — not pinned"),
    "legal.match_percent" to l10n("%1\$d٪ تطابق", "%1\$d%% match"),
    "legal.view_source" to l10n("مشاهده صفحه منبع", "View source page"),
    "legal.download_exact" to l10n("دانلود تطبیق دقیق", "Download exact match"),
    "legal.torrent.fetching" to l10n("در حال دریافت تورنت آیتم…", "Fetching item torrent…"),
    "legal.torrent.download" to l10n("دانلود از طریق تورنت Internet Archive", "Download via Internet Archive torrent"),
    "legal.torrent.help" to l10n(
        "فایل دقیقِ مطابق را به‌جای HTTP مستقیم، از فایل تورنت منتشرشدهٔ آیتم آرشیو دانلود می‌کند. فقط همان فایل صوتی انتخاب می‌شود.",
        "Downloads the exact matched file from the archive item's published .torrent instead of direct HTTP. Only that audio file is selected.",
    ),
    "legal.pill.possible" to l10n("احتمالی — سنجاق‌نشده", "Possible — not pinned"),
    "legal.pill.exact" to l10n("تطبیق دقیق", "Exact match"),
    "legal.pill.strong" to l10n("تطبیق قوی", "Strong match"),
    "legal.not_pinned" to l10n(
        "سنجاق‌نشده — فراداده‌ها به‌اندازه کافی دقیق نیستند.",
        "Not pinned — metadata isn't exact enough.",
    ),
)
