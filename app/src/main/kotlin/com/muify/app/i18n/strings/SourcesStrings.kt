package com.muify.app.i18n.strings

/** Translation table for the Music sources screen. Keys use the `sources.*` prefix. */
internal val sourcesStrings: Map<String, Pair<String, String>> = mapOf(
    // Screen
    "sources.title" to l10n("منابع موسیقی", "Music sources"),
    "sources.intro" to l10n(
        "Muify فقط صدای ذخیره‌شده روی همین دستگاه را پخش می‌کند. این‌ها منابع قانونی‌ای هستند که می‌توانید برای آوردن موسیقی به آن‌ها تکیه کنید.",
        "Muify plays only audio stored on this device. These are the legal sources you can use to bring music in.",
    ),
    "sources.registry_label" to l10n("فهرست ارائه‌دهندگان", "Provider registry"),
    "sources.footer" to l10n(
        "فرادادهٔ مجوزهای Internet Archive توسط بارگذارندگان ارائه می‌شود؛ پیش از اتکا به یک اثر، صفحهٔ منبع را بررسی کنید. Muify از DRM عبور نمی‌کند. موسیقی نمونه: Kai Engel (CC BY 3.0) و Jason Shaw / Audionautix (CC BY 3.0 US)؛ «تنظیمات ← مجوزهای موسیقی نمونه» را ببینید.",
        "Internet Archive licence metadata is supplied by uploaders; verify the source page before relying on a work. Muify does not bypass DRM. Sample music: Kai Engel (CC BY 3.0) and Jason Shaw / Audionautix (CC BY 3.0 US); see Settings → Sample music licences.",
    ),

    // Shared actions and statuses
    "sources.sync_now" to l10n("اکنون همگام‌سازی", "Sync now"),
    "sources.syncing" to l10n("در حال همگام‌سازی…", "Syncing…"),
    "sources.importing" to l10n("در حال واردکردن…", "Importing…"),
    "sources.connect" to l10n("اتصال", "Connect"),
    "sources.disconnect" to l10n("قطع اتصال", "Disconnect"),
    "sources.downloads" to l10n("دانلودها", "Downloads"),
    "sources.last_sync" to l10n("آخرین همگام‌سازی %1\$s — %2\$s", "Last sync %1\$s — %2\$s"),
    "sources.percent" to l10n("%1\$s٪", "%1\$s%%"),

    "sources.status.available" to l10n("در دسترس", "AVAILABLE"),
    "sources.status.ready" to l10n("آماده", "READY"),
    "sources.status.syncing" to l10n("در حال همگام‌سازی", "SYNCING"),
    "sources.status.verifying" to l10n("در حال بررسی", "VERIFYING"),
    "sources.status.not_set" to l10n("تنظیم‌نشده", "NOT SET"),
    "sources.status.connecting" to l10n("در حال اتصال", "CONNECTING"),
    "sources.status.connected" to l10n("متصل", "CONNECTED"),
    "sources.status.not_connected" to l10n("متصل نشده", "NOT CONNECTED"),
    "sources.status.enabled" to l10n("فعال", "ENABLED"),
    "sources.status.off_by_default" to l10n("پیش‌فرض خاموش", "OFF BY DEFAULT"),
    "sources.status.metadata_only" to l10n("فقط فراداده", "METADATA ONLY"),
    "sources.status.clearing" to l10n("در حال پاک‌سازی", "CLEARING"),
    "sources.status.streamed_audio" to l10n("استریم صوتی", "STREAMED AUDIO"),

    // Metadata enrichment
    "sources.enrich.title" to l10n("غنی‌سازی فراداده", "Metadata enrichment"),
    "sources.enrich.status_running" to l10n("در حال اجرا", "RUNNING"),
    "sources.enrich.status_last_run" to l10n("آخرین اجرا", "LAST RUN"),
    "sources.enrich.status_idle" to l10n("بی‌کار", "IDLE"),
    "sources.enrich.default_phase" to l10n("در حال غنی‌سازی کتابخانه", "Enriching library"),
    "sources.enrich.processed" to l10n("%1\$d پردازش‌شده", "%1\$d processed"),
    "sources.enrich.description" to l10n(
        "پوشش‌ها، مدت‌ها، سبک‌ها، زندگی‌نامه‌ها و دیسکوگرافی‌های جاافتاده را از پایگاه‌های دادهٔ عمومی پر می‌کند. هیچ صدایی دانلود نمی‌شود.",
        "Fills missing covers, durations, genres, biographies and discographies from public databases. No audio is downloaded.",
    ),
    "sources.enrich.action" to l10n("غنی‌سازی فراداده‌های جاافتاده", "Enrich missing metadata"),

    // Provider capabilities
    "sources.capability.metadata_only" to l10n("فقط فراداده", "Metadata only"),
    "sources.capability.artist_profile" to l10n("نمایهٔ هنرمند", "Artist profiles"),
    "sources.capability.discography" to l10n("دیسکوگرافی", "Discography"),
    "sources.capability.cover_art" to l10n("جلد آلبوم", "Cover art"),
    "sources.capability.genres" to l10n("سبک‌ها", "Genres"),
    "sources.capability.bio" to l10n("زندگی‌نامه‌ها", "Biographies"),
    "sources.capability.artist_image" to l10n("تصاویر هنرمند", "Artist images"),
    "sources.capability.album_profile" to l10n("نمایهٔ آلبوم", "Album profiles"),
    "sources.capability.track_metadata" to l10n("فرادادهٔ قطعه", "Track metadata"),
    "sources.capability.audio_search" to l10n("جستجوی صوتی", "Audio search"),
    "sources.capability.full_length_audio" to l10n("صدای کامل", "Full-length audio"),
    "sources.capability.torrent_download" to l10n("دانلود تورنت", "Torrent downloads"),
    "sources.capability.lyrics" to l10n("متن ترانه", "Lyrics"),

    // Provider readiness and flags
    "sources.readiness.ready" to l10n("آماده", "READY"),
    "sources.readiness.needs_key" to l10n("نیازمند کلید", "NEEDS KEY"),
    "sources.readiness.planned" to l10n("برنامه‌ریزی‌شده", "PLANNED"),
    "sources.readiness.rejected" to l10n("ردشده", "REJECTED"),
    "sources.readiness.unavailable" to l10n("ناموجود", "UNAVAILABLE"),
    "sources.provider.key_required" to l10n("کلید لازم است", "Key required"),
    "sources.provider.experimental" to l10n("آزمایشی", "Experimental"),

    // Internet Archive
    "sources.archive.description" to l10n(
        "انتشارهای Creative Commons و مالکیت عمومی را از مجموعهٔ netlabels در Internet Archive جستجو کنید و قطعه‌های کامل MP3 را روی دستگاه خود دانلود کنید. این فهرست از بارگذاری‌های جامعه ساخته شده است، نه انتشارهای شرکت‌های بزرگ موسیقی.",
        "Search Creative Commons and public-domain releases from the Internet Archive's netlabels collection and download full-length MP3 tracks to your device. The catalogue is built from community uploads, not major-label releases.",
    ),
    "sources.archive.downloads_in_progress.one" to l10n("%1\$d دانلود در حال انجام است", "%1\$d download in progress"),
    "sources.archive.downloads_in_progress.many" to l10n("%1\$d دانلود در حال انجام است", "%1\$d downloads in progress"),
    "sources.archive.permissive_title" to l10n("فقط مجوزهای باز", "Permissive licences only"),
    "sources.archive.permissive_description" to l10n(
        "موارد CC BY، BY-SA، CC0 و مالکیت عمومی نمایش داده می‌شوند. برای شامل شدن موارد NC و ND جهت استفادهٔ شخصی، آن را خاموش کنید.",
        "CC BY, BY-SA, CC0 and public-domain items are shown. Turn off to include NC and ND items for personal use.",
    ),

    // Torrents
    "sources.torrents.title" to l10n("تورنت‌ها و جستجوی موسیقی", "Torrents & music search"),
    "sources.torrents.description_on" to l10n(
        "Torrents-CSV، BT4G، Knaben و The Pirate Bay را برای انتشارهای Hi-Res و بی‌اتلاف جستجو کنید، یا یک فایل .torrent، نشانی یا پیوند مگنت اضافه کنید. Muify فقط فایل‌های صوتی را انتخاب و به «فایل‌های محلی» وارد می‌کند.",
        "Search Torrents-CSV, BT4G, Knaben and The Pirate Bay for Hi-Res and lossless releases, or add a .torrent file, URL or magnet link. Muify selects audio files only and imports them into Local Files.",
    ),
    "sources.torrents.description_off" to l10n(
        "جستجو و دانلود تورنت خاموش است مگر آن را فعال کنید. پس از فعال‌سازی، Muify فهرست‌های عمومی را برای انتشارهای Hi-Res و بی‌اتلاف جستجو می‌کند یا یک فایل .torrent، نشانی یا پیوند مگنت اضافه می‌کند و فقط فایل‌های صوتی را نگه می‌دارد.",
        "Torrent search and downloads are off unless you enable them. When enabled, Muify searches public indexes for Hi-Res and lossless releases or adds a .torrent, URL or magnet link, keeping audio files only.",
    ),
    "sources.torrents.toggle_title" to l10n("فعال‌سازی تورنت‌ها", "Enable torrents"),
    "sources.torrents.toggle_on_desc" to l10n(
        "تورنت‌ها برای این دستگاه روشن هستند. هر زمان بخواهید می‌توانید آن‌ها را خاموش کنید.",
        "Torrents are on for this device. Turn them off at any time.",
    ),
    "sources.torrents.toggle_off_desc" to l10n(
        "برای جستجو در فهرست‌های عمومی و دانلود تورنت روی این گوشی، این گزینه را روشن کنید. پیش از فعال شدن تورنت‌ها از شما تأیید گرفته می‌شود.",
        "Turn this on to search public indexes and download torrents on this phone. You confirm before torrents are enabled.",
    ),
    "sources.torrents.downloads_in_progress.one" to l10n(
        "%1\$d دانلود تورنت در حال انجام است",
        "%1\$d torrent download in progress",
    ),
    "sources.torrents.downloads_in_progress.many" to l10n(
        "%1\$d دانلود تورنت در حال انجام است",
        "%1\$d torrent downloads in progress",
    ),
    "sources.torrents.completed_summary" to l10n(
        "%1\$d تکمیل‌شده · ۴ نمایهٔ عمومی · BitTorrent v1 · انتخاب فقط صوتی",
        "%1\$d completed · 4 public indexes · BitTorrent v1 · audio-only selection",
    ),
    "sources.torrents.sources_line" to l10n(
        "منابع: Torrents-CSV · BT4G · Knaben · The Pirate Bay · فایل‌های .torrent · پیوندهای مگنت",
        "Sources: Torrents-CSV · BT4G · Knaben · The Pirate Bay · .torrent files · magnet links",
    ),
    "sources.torrents.search_add" to l10n("جستجو / افزودن تورنت", "Search / add torrents"),
    "sources.torrents.confirm_title" to l10n("فعال‌سازی تورنت‌ها؟", "Enable torrents?"),
    "sources.torrents.confirm_message" to l10n(
        "جستجوی تورنت از نمایه‌های عمومی و ترافیک همتا‌به‌همتا استفاده می‌کند. فقط محتوایی را دانلود کنید که حق استفاده از آن را دارید. هر زمان می‌توانید تورنت‌ها را دوباره خاموش کنید.",
        "Torrent search uses public indexes and peer-to-peer traffic. Only download material you have the right to use. You can switch torrents off again at any time.",
    ),
    "sources.torrents.toast_enabled" to l10n("تورنت‌ها فعال شدند", "Torrents enabled"),
    "sources.torrents.toast_disabled" to l10n("تورنت‌ها غیرفعال شدند", "Torrents disabled"),

    // Phone folders
    "sources.folders.title" to l10n("پوشه‌های گوشی", "Phone folders"),
    "sources.folders.description" to l10n(
        "پوشه‌های موسیقی این گوشی را در Muify بازتاب دهید. همگام‌سازی هنگام تغییر محتوای پوشه‌ها، باز شدن برنامه یا بازگشت به پیش‌زمینه و به‌صورت دوره‌ای در حالی که برنامه باز است به‌طور خودکار اجرا می‌شود. فایل‌های تازه و تغییرکرده وارد می‌شوند؛ فایل‌هایی که از پوشه‌های همگام‌شده حذف شوند از کتابخانه حذف می‌شوند.",
        "Mirror music folders on this phone into Muify. Sync runs automatically when folder contents change, when the app opens or returns to the foreground, and periodically while open. New and changed files are imported; files removed from synced folders are removed from the library.",
    ),
    "sources.folders.scanning" to l10n("در حال اسکن «%1\$s»…", "Scanning “%1\$s”…"),
    "sources.folders.verifying_progress" to l10n(
        "در حال بررسی «%1\$s» · %2\$d/%3\$d",
        "Verifying “%1\$s” · %2\$d/%3\$d",
    ),
    "sources.folders.syncing_progress" to l10n(
        "در حال همگام‌سازی «%1\$s» · %2\$d/%3\$d",
        "Syncing “%1\$s” · %2\$d/%3\$d",
    ),
    "sources.folders.empty" to l10n("هنوز پوشه‌ای همگام نشده است", "No folders are synced yet"),
    "sources.folders.folder.one" to l10n("%1\$d پوشه", "%1\$d folder"),
    "sources.folders.folder.many" to l10n("%1\$d پوشه", "%1\$d folders"),
    "sources.folders.audio_tracked.one" to l10n("%1\$d فایل صوتی ردیابی‌شده", "%1\$d audio file tracked"),
    "sources.folders.audio_tracked.many" to l10n("%1\$d فایل صوتی ردیابی‌شده", "%1\$d audio files tracked"),
    "sources.folders.summary" to l10n("%1\$s · %2\$s", "%1\$s · %2\$s"),
    "sources.folders.manage" to l10n("مدیریت پوشه‌ها", "Manage folders"),
    "sources.folders.verifying" to l10n("در حال بررسی…", "Verifying…"),
    "sources.folders.syncing" to l10n("در حال همگام‌سازی…", "Syncing…"),
    "sources.folders.sync_all" to l10n("همگام‌سازی همه", "Sync all"),

    // Local files
    "sources.local.title" to l10n("فایل‌های محلی", "Local files"),
    "sources.local.description" to l10n(
        "صداهای ذخیره‌شده روی این دستگاه: فایل‌هایی که با انتخابگر سیستم وارد می‌کنید و پوشه‌های همگام‌شدهٔ گوشی. پوشه‌های همگام‌شده هنگام تغییر محتوا، در شروع یا بازگشت به برنامه و به‌صورت دوره‌ای بررسی می‌شوند؛ برای بررسی فوری «اکنون همگام‌سازی» را بزنید.",
        "Audio stored on this device: files you import through the system picker and synced phone folders. Synced folders are checked automatically when their content changes, on startup/foreground and periodically; tap Sync now to check immediately.",
    ),
    "sources.local.formats" to l10n(
        "MP3، M4A/AAC، FLAC، OGG/Opus، WAV و WebM",
        "MP3, M4A/AAC, FLAC, OGG/Opus, WAV and WebM",
    ),
    "sources.local.formats_no_folders" to l10n(
        "%1\$s • هنوز پوشهٔ همگام‌شده‌ای وجود ندارد",
        "%1\$s • no synced folders yet",
    ),
    "sources.local.formats_with_folders" to l10n("%1\$s • %2\$s", "%1\$s • %2\$s"),
    "sources.local.synced_folder.one" to l10n("%1\$d پوشهٔ همگام‌شده", "%1\$d synced folder"),
    "sources.local.synced_folder.many" to l10n("%1\$d پوشهٔ همگام‌شده", "%1\$d synced folders"),
    "sources.local.import_button" to l10n("وارد کردن فایل‌های صوتی", "Import audio files"),

    // Direct link
    "sources.direct.title" to l10n("پیوند مستقیم", "Direct link"),
    "sources.direct.description" to l10n(
        "نشانی HTTPS مستقیم صوتی را که حق استفاده از آن را دارید پیوست کنید. Muify نشانی‌های محلی و شبکهٔ خصوصی را رد می‌کند و پیش از پذیرش پیوند از شما اجازه می‌گیرد.",
        "Attach a direct HTTPS audio URL that you have the rights to use. Muify rejects local and private network addresses, and you confirm permission before the link is accepted.",
    ),
    "sources.direct.note" to l10n(
        "پیوندها باید مستقیماً به یک فایل صوتی اشاره کنند؛ صفحه‌های پخش جریانی و سرویس‌های دارای DRM پشتیبانی نمی‌شوند.",
        "Links must point straight to an audio file; streaming pages and DRM-protected services aren't supported.",
    ),
    "sources.direct.add_button" to l10n("افزودن از پیوند", "Add from link"),

    // Spotify import
    "sources.spotify.title" to l10n("ورود کتابخانهٔ Spotify", "Spotify library import"),
    "sources.spotify.description" to l10n(
        "پلی‌لیست‌ها، ترانه‌های پسندیده‌شده و فرادادهٔ قطعه‌ها را از خروجی Spotify یا بستهٔ تبدیل‌شدهٔ Muify وارد کنید. هیچ صدایی همراه نیست: Spotify هیچ API دانلودی ارائه نمی‌دهد، بنابراین قطعه‌های واردشده فقط فراداده می‌مانند تا فایل یا پیوند محلی به آن‌ها پیوست کنید.",
        "Import playlists, liked songs and track metadata from a Spotify export or a converted Muify bundle. No audio is included: Spotify offers no download API, so imported tracks stay metadata-only until you attach local files or links.",
    ),
    "sources.spotify.note" to l10n(
        "فایل‌های Playlist1.json، YourLibrary.json یا بستهٔ muify-import-v1 را می‌پذیرد.",
        "Accepts Playlist1.json, YourLibrary.json or a muify-import-v1 bundle.",
    ),
    "sources.spotify.import_button" to l10n("وارد کردن داده", "Import data"),

    // Telegram bot inbox
    "sources.telegram.title" to l10n("صندوق ورودی ربات Telegram", "Telegram bot inbox"),
    "sources.telegram.description" to l10n(
        "ربات رسمی خودتان از @BotFather را به‌عنوان صندوق ورودی خصوصی به کار ببرید. ربات را به یک کانال یا گروه اضافه کنید؛ فایل‌های صوتی و موسیقی که پس از عضویت ربات ارسال شده‌اند در «فایل‌های Telegram» دانلود می‌شوند. مانند همگام‌سازی پوشه به‌طور خودکار همگام می‌شود و «اکنون همگام‌سازی» فوراً بررسی می‌کند.",
        "Use your own official @BotFather bot as a private inbox. Add the bot to a channel or group; audio and music files posted after it joined are downloaded into Telegram Files. Syncs automatically like folder sync, and Sync now checks immediately.",
    ),
    "sources.telegram.instructions" to l10n(
        "با @BotFather یک ربات بسازید، توکن آن را کپی کنید و در پایین بچسبانید. ربات را به‌عنوان مدیر به یک کانال یا گروه اضافه کنید (یا در @BotFather حریم خصوصی گروه را خاموش کنید) تا بتواند پست‌های موسیقی را ببیند. فقط فایل‌هایی که پس از عضویت ربات ارسال شده‌اند همگام می‌شوند؛ سایر رسانه‌ها نادیده گرفته می‌شوند.",
        "Create a bot with @BotFather, copy its token and paste it below. Add it to a channel or group as admin (or disable group privacy in @BotFather) so it can see music posts. Only files posted after it joined are synced; other media is ignored.",
    ),
    "sources.telegram.connected" to l10n("متصل", "Connected"),
    "sources.telegram.connected_as" to l10n("متصل به‌عنوان %1\$s", "Connected as %1\$s"),
    "sources.telegram.active_chat.one" to l10n("%1\$d گفت‌وگوی فعال", "%1\$d active chat"),
    "sources.telegram.active_chat.many" to l10n("%1\$d گفت‌وگوی فعال", "%1\$d active chats"),
    "sources.telegram.token_placeholder_saved" to l10n(
        "توکن ذخیره شده — برای جایگزینی، توکن تازه را بچسبانید",
        "Token saved — paste a new token to replace it",
    ),
    "sources.telegram.token_placeholder" to l10n(
        "توکن ربات از @BotFather (123456789:AA…)",
        "Bot token from @BotFather (123456789:AA…)",
    ),
    "sources.telegram.checking_token" to l10n("در حال بررسی توکن با Telegram…", "Checking the token with Telegram…"),
    "sources.telegram.save_token" to l10n("ذخیرهٔ توکن", "Save token"),
    "sources.telegram.large_title" to l10n("فایل‌های بزرگ و سرور محلی Bot API", "Large files & local Bot API server"),
    "sources.telegram.large_cloud_desc" to l10n(
        "از API ابری رسمی Telegram استفاده می‌شود که دانلودها را به ۲۰ مگابایت محدود می‌کند. فایل‌های بزرگ‌تر در انتظار می‌مانند و رد نمی‌شوند. Muify را به سرور محلی Bot API خودتان (telegram-bot-api) اشاره دهید تا فایل‌ها تا ۲ گیگابایت دانلود شوند.",
        "Using the official Telegram cloud API, which caps downloads at 20 MB. Larger files are kept pending, not skipped. Point Muify at your own local Bot API server (telegram-bot-api) to download files up to 2 GB.",
    ),
    "sources.telegram.large_local_desc" to l10n(
        "از سرور محلی Bot API در %1\$s استفاده می‌شود (تا ۲ گیگابایت برای هر فایل). فایل‌های بزرگ‌تر از این حد در انتظار می‌مانند.",
        "Using local Bot API server %1\$s (up to 2 GB per file). Files above that limit stay pending.",
    ),
    "sources.telegram.pending_cloud.one" to l10n(
        "%1\$d فایل بیش از ۲۰ مگابایت در انتظار است — برای دانلود آن یک سرور محلی Bot API در پایین اضافه کنید.",
        "%1\$d file is over 20 MB waiting — add a local Bot API server below to download it.",
    ),
    "sources.telegram.pending_cloud.many" to l10n(
        "%1\$d فایل بیش از ۲۰ مگابایت در انتظار است — برای دانلود آن‌ها یک سرور محلی Bot API در پایین اضافه کنید.",
        "%1\$d files are over 20 MB waiting — add a local Bot API server below to download them.",
    ),
    "sources.telegram.pending_local.one" to l10n(
        "%1\$d فایل هنوز در انتظار است (بیشتر از حد ۲ گیگابایتی Bot API یا دانلود ناموفق).",
        "%1\$d file is still pending (above the 2 GB Bot API limit or failed to download).",
    ),
    "sources.telegram.pending_local.many" to l10n(
        "%1\$d فایل هنوز در انتظار است (بیشتر از حد ۲ گیگابایتی Bot API یا دانلود ناموفق).",
        "%1\$d files are still pending (above the 2 GB Bot API limit or failed to download).",
    ),
    "sources.telegram.server_placeholder" to l10n(
        "نشانی سرور محلی Bot API (اختیاری، مثلاً http://192.168.1.10:8081)",
        "Local Bot API server URL (optional, e.g. http://192.168.1.10:8081)",
    ),
    "sources.telegram.save_server" to l10n("ذخیرهٔ سرور", "Save server"),
    "sources.telegram.use_cloud" to l10n("استفاده از API ابری", "Use cloud API"),
    "sources.telegram.privacy_note" to l10n(
        "هیچ ربات دانلودر شخص ثالثی استفاده نمی‌شود. توکن شما فقط در داده‌های خصوصی برنامهٔ Muify ذخیره و فقط به سرور Bot API پیکربندی‌شده ارسال می‌شود.",
        "Third-party downloader bots aren't used. Your token is stored only in Muify's private app data and sent only to the configured Bot API server.",
    ),
    "sources.telegram.syncing_fallback" to l10n("در حال همگام‌سازی Telegram…", "Syncing Telegram…"),
    "sources.telegram.progress.chats.one" to l10n("%1\$d گفت‌وگو", "%1\$d chat"),
    "sources.telegram.progress.chats.many" to l10n("%1\$d گفت‌وگو", "%1\$d chats"),
    "sources.telegram.progress.summary" to l10n(
        "%1\$s · %2\$d یافت‌شده · %3\$d واردشده · %4\$d در انتظار · %5\$d ناموفق",
        "%1\$s · %2\$d found · %3\$d imported · %4\$d pending · %5\$d failed",
    ),
    "sources.telegram.not_synced_hint" to l10n(
        "هنوز همگام‌سازی نشده — به‌طور خودکار همگام می‌شود، یا برای بررسی فایل‌های تازه «اکنون همگام‌سازی» را بزنید.",
        "Not synced yet — syncs automatically, or tap Sync now to check for new files.",
    ),
    "sources.telegram.no_bot_hint" to l10n(
        "هنوز رباتی متصل نیست. برای شروع توکن @BotFather را بچسبانید.",
        "No bot connected yet. Paste a token from @BotFather to start.",
    ),

    // Stream cache
    "sources.stream.title" to l10n("حافظهٔ نهان پخش", "Stream cache"),
    "sources.stream.description" to l10n(
        "ترانه‌های ابری که آنلاین پخش می‌کنید به‌طور موقت اینجا ذخیره می‌شوند تا پخش دوبارهٔ آن‌ها فوری باشد. این حافظه تا ۵۱۲ مگابایت جا دارد و صداهایی را که دیرتر از همه استفاده شده‌اند به‌طور خودکار حذف می‌کند. دانلودهای آفلاین جداگانه ذخیره می‌شوند و هرگز اینجا پاک نمی‌شوند.",
        "Cloud tracks you play online are cached here temporarily so replaying them is instant. The cache holds up to 512 MB and evicts the least recently used audio automatically. Offline downloads are stored separately and are never cleared here.",
    ),

    // Cloud archive
    "sources.cloud.title" to l10n("آرشیو ابری", "Cloud archive"),
    "sources.cloud.description" to l10n(
        "آرشیو Muify Cloud خود را با این گوشی ادغام کنید. هنرمندان، آلبوم‌ها و قطعه‌های ابری به کتابخانهٔ شما اضافه می‌شوند؛ وقتی مدخلی ابری با مدخلی محلی مطابقت داشته باشد، فرادادهٔ ابری مقدم می‌شود. فایل‌ها، پلی‌لیست‌ها، پسندها و تاریخچهٔ خودتان هرگز حذف نمی‌شوند.",
        "Merge your Muify Cloud archive into this phone. Cloud artists, albums and tracks are added to your library; when a cloud entry matches a local one, the cloud metadata wins. Your own files, playlists, likes and history are never removed.",
    ),
    "sources.cloud.account_fallback" to l10n("حساب Muify Cloud", "Muify Cloud account"),
    "sources.cloud.manage" to l10n("مدیریت", "Manage"),
    "sources.cloud.signed_out" to l10n(
        "برای همگام‌سازی آرشیو و پخش صدای ابری وارد Muify Cloud شوید.",
        "Sign in to Muify Cloud to sync your archive and stream cloud audio.",
    ),
    "sources.cloud.sign_in" to l10n("ورود یا ساخت حساب", "Sign in or create account"),
    "sources.cloud.connected_to" to l10n("متصل به %1\$s", "Connected to %1\$s"),
    "sources.cloud.linked_tracks.one" to l10n("%1\$s ترانهٔ ابری پیوند داده شد", "%1\$s cloud track linked"),
    "sources.cloud.linked_tracks.many" to l10n("%1\$s ترانهٔ ابری پیوند داده شد", "%1\$s cloud tracks linked"),
    "sources.cloud.toggle_title" to l10n("استفاده از ابر برای دانلودهای جاافتاده", "Use cloud for missing downloads"),
    "sources.cloud.toggle_desc" to l10n(
        "دکمه‌های دانلود، صدای ابری را با بالاترین اولویت درخواست می‌کنند؛ فقط ترانه‌ها، آلبوم‌ها و هنرمندانی که درخواست می‌کنید روی این گوشی دانلود می‌شوند. قطعه‌های جاافتاده ابتدا Muify Cloud را امتحان می‌کنند و سپس به منابع قانونی برمی‌گردند.",
        "Download buttons request cloud audio with top priority; only the songs, albums and artists you ask for are downloaded to this phone. Missing tracks try Muify Cloud first, then fall back to the legal sources.",
    ),
    "sources.cloud.usage.today" to l10n("امروز: %1\$s پخش · %2\$s دانلود", "Today: %1\$s streams · %2\$s downloads"),
    "sources.cloud.usage.downloads_data" to l10n("%1\$s دانلود", "%1\$s downloads"),
    "sources.cloud.hide_advanced" to l10n("بستن بخش پیشرفته", "Hide advanced"),
    "sources.cloud.advanced" to l10n("پیشرفته", "Advanced"),
    "sources.cloud.manual_key" to l10n("کلید دستی API", "Manual API key"),
    "sources.cloud.server_placeholder" to l10n("نشانی سرور ابری", "Cloud server URL"),
    "sources.cloud.key_placeholder_saved" to l10n(
        "کلید دستی ذخیره شده — برای جایگزینی، کلید تازه را بچسبانید",
        "Manual key saved — paste a new key to replace it",
    ),
    "sources.cloud.key_placeholder" to l10n("کلید دستی API آرشیو ابری", "Manual cloud archive API key"),
    "sources.cloud.key_storage_note" to l10n(
        "کلید دستی API در حافظهٔ خصوصی رمزگذاری‌شدهٔ برنامه (AndroidKeyStore) نگه داشته می‌شود، نه در library.json یا sync_state.json، و فقط به سرور ابری بالا ارسال می‌شود. نصب‌های موجود با کلید ذخیره‌شدهٔ خود همچنان کار می‌کنند.",
        "The manual API key is kept in encrypted app-private storage (AndroidKeyStore), never in library.json or sync_state.json, and is sent only to the cloud server above. Existing installs keep working with their saved key.",
    ),
    "sources.cloud.existing_keys_note" to l10n(
        "کلیدهای دستی API موجود در بخش پیشرفته در دسترس می‌مانند. اعتبارنامه‌ها فقط در حافظهٔ خصوصی رمزگذاری‌شدهٔ برنامه ذخیره می‌شوند.",
        "Existing manual API keys stay available under Advanced. Credentials are stored only in encrypted app-private storage.",
    ),
    "sources.cloud.syncing_fallback" to l10n("در حال همگام‌سازی آرشیو ابری…", "Syncing cloud archive…"),
    "sources.cloud.progress.counts" to l10n("%1\$s · %2\$s · %3\$s", "%1\$s · %2\$s · %3\$s"),
    "sources.cloud.progress.added_updated" to l10n(
        "%1\$d تازه، %2\$d به‌روزرسانی‌شده",
        "+%1\$d new, %2\$d updated",
    ),
    "sources.cloud.progress.audio" to l10n("صدا %1\$d از %2\$d", "audio %1\$d/%2\$d"),
    "sources.cloud.progress.bytes" to l10n("%1\$s / %2\$s", "%1\$s / %2\$s"),
    "sources.cloud.last_connected_hint" to l10n(
        "متصل است — وقتی دانلودهای ابری فعال باشند به‌طور خودکار همگام می‌شود، یا «اکنون همگام‌سازی» را بزنید.",
        "Connected — syncs automatically while cloud downloads are enabled, or tap Sync now.",
    ),
    "sources.cloud.last_not_connected_hint" to l10n(
        "هنوز متصل نشده است. در بالا وارد شوید، یا در بخش پیشرفته یک کلید دستی API اضافه کنید.",
        "Not connected yet. Sign in above, or add a manual API key under Advanced.",
    ),
    "sources.cloud.stats.title" to l10n("آمار آرشیو", "Archive statistics"),
    "sources.cloud.stats.title_last_known" to l10n(
        "آمار آرشیو · آخرین وضعیت شناخته‌شده",
        "Archive statistics · last known",
    ),
    "sources.cloud.stats.empty_connected" to l10n(
        "هنوز آمار آرشیوی نیست — برای بارگذاری آمار تکمیل و صدا «اکنون همگام‌سازی» را بزنید.",
        "No archive statistics yet — tap Sync now to load completion and audio statistics.",
    ),
    "sources.cloud.stats.empty_disconnected" to l10n(
        "هنوز آمار آرشیوی نیست. برای دیدن تکمیل آرشیو ابری و پیشرفت صدا وصل شوید.",
        "No archive statistics yet. Connect to see cloud archive completion and audio progress.",
    ),
    "sources.cloud.stats.metadata_progress" to l10n("پیشرفت فراداده", "Metadata progress"),
    "sources.cloud.stats.metadata_detail" to l10n(
        "%1\$s از %2\$s هنرمند خزش‌شده",
        "%1\$s of %2\$s artists crawled",
    ),
    "sources.cloud.stats.audio_progress" to l10n("پیشرفت صدا", "Audio progress"),
    "sources.cloud.stats.audio_detail" to l10n(
        "%1\$s از %2\$s قطعه دارای صدا",
        "%1\$s of %2\$s tracks with audio",
    ),
    "sources.cloud.stats.artists" to l10n("هنرمندان", "Artists"),
    "sources.cloud.stats.artists_value" to l10n(
        "%1\$s · %2\$s فرادادهٔ تکمیل‌شده",
        "%1\$s · %2\$s metadata done",
    ),
    "sources.cloud.stats.albums" to l10n("آلبوم‌ها", "Albums"),
    "sources.cloud.stats.tracks" to l10n("قطعه‌ها", "Tracks"),
    "sources.cloud.stats.tracks_value" to l10n("%1\$s · %2\$s دارای صدا", "%1\$s · %2\$s with audio"),
    "sources.cloud.stats.audio_queue" to l10n("صف صدا", "Audio queue"),
    "sources.cloud.stats.audio_queue_value" to l10n(
        "%1\$d در صف · %2\$d در حال دانلود · %3\$d نیازمند منبع · %4\$d ناموفق",
        "%1\$d queued · %2\$d downloading · %3\$d needs source · %4\$d failed",
    ),
    "sources.cloud.stats.cloud_storage" to l10n("فضای ذخیره‌سازی ابری", "Cloud storage"),
    "sources.cloud.stats.cloud_storage_value" to l10n(
        "%1\$s صدا · %2\$d کار در صف · %3\$d در حال اجرا · %4\$d ناموفق",
        "%1\$s audio · %2\$d jobs queued · %3\$d running · %4\$d failed",
    ),
)
