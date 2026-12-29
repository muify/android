package com.muify.app.i18n.strings

/** Translation table for settings and downloads. Keys use the `settings.*` and `downloads.*` prefixes. */
internal val settingsStrings: Map<String, Pair<String, String>> = mapOf(
    // ----- Section labels ---------------------------------------------------------------
    "settings.section.account" to l10n("حساب", "Account"),
    "settings.section.preferences" to l10n("ترجیحات", "Preferences"),
    "settings.section.library" to l10n("کتابخانه", "Library"),
    "settings.section.playback" to l10n("پخش و دانلود", "Playback & downloads"),
    "settings.section.enrichment" to l10n("غنی‌سازی کتابخانه", "Library enrichment"),
    "settings.section.updates" to l10n("به‌روزرسانی نرم‌افزار", "Software updates"),
    "settings.section.about" to l10n("درباره", "About"),
    "settings.section.diagnostics" to l10n("عیب‌یابی", "Diagnostics"),

    // ----- Language picker --------------------------------------------------------------
    "settings.language_title" to l10n("زبان", "Language"),
    "settings.language_subtitle" to l10n(
        "زبان برنامه را انتخاب کنید. تغییر بلافاصله اعمال می‌شود.",
        "Choose the language for Muify. Changes apply immediately.",
    ),

    // ----- Hero card --------------------------------------------------------------------
    "settings.hero.tagline" to l10n("موسیقی خصوصی و محلی", "Private, local-first music"),
    "settings.hero.update_badge" to l10n("به‌روزرسانی", "Update"),
    "settings.hero.summary_with_storage" to l10n(
        "%1\$s • %2\$s روی این دستگاه",
        "%1\$s • %2\$s on this device",
    ),
    "settings.hero.tracks_on_device.one" to l10n(
        "%1\$d قطعه روی این دستگاه",
        "%1\$d track on this device",
    ),
    "settings.hero.tracks_on_device.many" to l10n(
        "%1\$d قطعه روی این دستگاه",
        "%1\$d tracks on this device",
    ),
    "settings.hero.empty" to l10n(
        "کتابخانهٔ شما خالی است — برای شروع موسیقی اضافه کنید",
        "Your library is empty — add music to get started",
    ),
    "settings.hero.update_available" to l10n(
        "نسخهٔ جدیدی موجود است — بخش «به‌روزرسانی نرم‌افزار» را در پایین ببینید.",
        "A new version is available — see Software updates below.",
    ),

    // ----- Account ----------------------------------------------------------------------
    "settings.account.title" to l10n("حساب", "Account"),
    "settings.account.signed_in" to l10n("وارد شده‌اید", "Signed in"),
    "settings.account.signed_in_subtitle" to l10n(
        "%1\$s · %2\$s",
        "%1\$s · %2\$s plan",
    ),
    "settings.account.checking_session" to l10n(
        "در حال بررسی نشست شما…",
        "Checking your session…",
    ),
    "settings.account.session_expired" to l10n(
        "نشست منقضی شد — دوباره وارد شوید",
        "Session expired — sign in again",
    ),
    "settings.account.sign_in_cloud" to l10n("ورود به Muify Cloud", "Sign in to Muify Cloud"),
    "settings.account.sign_in_or_create" to l10n(
        "وارد شوید یا حساب Muify Cloud بسازید",
        "Sign in or create a Muify Cloud account",
    ),

    // ----- Library ----------------------------------------------------------------------
    "settings.storage.title" to l10n("فضای ذخیره‌سازی", "Storage"),
    "settings.storage.calculating" to l10n(
        "در حال محاسبهٔ فضای ذخیره‌سازی…",
        "Calculating storage…",
    ),
    "settings.storage.subtitle.one" to l10n(
        "%1\$d قطعه • %2\$s به‌صورت خصوصی روی این دستگاه ذخیره شده",
        "%1\$d track • %2\$s stored privately on this device",
    ),
    "settings.storage.subtitle.many" to l10n(
        "%1\$d قطعه • %2\$s به‌صورت خصوصی روی این دستگاه ذخیره شده",
        "%1\$d tracks • %2\$s stored privately on this device",
    ),
    "settings.downloads_summary.active_and_failed" to l10n(
        "%1\$d فعال • %2\$d ناموفق",
        "%1\$d active • %2\$d failed",
    ),
    "settings.downloads_summary.active" to l10n("%1\$d فعال", "%1\$d active"),
    "settings.downloads_summary.none_active_failed" to l10n(
        "دانلود فعالی نیست • %1\$d ناموفق",
        "No active downloads • %1\$d failed",
    ),
    "settings.downloads_summary.none_active_completed" to l10n(
        "دانلود فعالی نیست • %1\$d تکمیل‌شده",
        "No active downloads • %1\$d completed",
    ),
    "settings.downloads_summary.none_active" to l10n(
        "دانلود فعالی نیست",
        "No active downloads",
    ),
    "settings.music_sources.title" to l10n("منابع موسیقی", "Music sources"),
    "settings.music_sources.subtitle" to l10n(
        "Internet Archive، فایل‌های محلی، پیوندهای مستقیم",
        "Internet Archive, local files, direct links",
    ),
    "settings.add_music.title" to l10n("افزودن یا ورود موسیقی", "Add or import music"),
    "settings.add_music.subtitle" to l10n(
        "فایل‌ها، خروجی Spotify یا یک پیوند مستقیم",
        "Files, Spotify export, or a direct link",
    ),

    // ----- Playback & downloads ---------------------------------------------------------
    "settings.wifi_only.title" to l10n("دانلود فقط با Wi-Fi", "Download using Wi-Fi only"),
    "settings.wifi_only.subtitle" to l10n(
        "دانلودها در دادهٔ همراه متوقف می‌شوند؛ پس از اتصال به Wi-Fi دوباره تلاش کنید",
        "Pause downloads on mobile data; tap retry after connecting to Wi-Fi",
    ),
    "settings.quality.title" to l10n("کیفیت دانلود", "Download quality"),
    "settings.quality.row_subtitle" to l10n(
        "وقتی منبعی چند کیفیت ارائه می‌دهد اعمال می‌شود؛ آیتم‌های Internet Archive از MP3 بارگذاری‌شدهٔ خود استفاده می‌کنند.",
        "Applies when a source offers multiple qualities; Internet Archive items use their uploaded MP3.",
    ),
    "settings.quality.dialog_subtitle" to l10n(
        "وقتی منبعی چند کیفیت ارائه می‌دهد اعمال می‌شود. آیتم‌های Internet Archive از MP3 بارگذاری‌شدهٔ خود استفاده می‌کنند.",
        "Applies when a source offers multiple qualities. Internet Archive items use their uploaded MP3.",
    ),
    "settings.quality.option_normal" to l10n("معمولی (128 kbps)", "Normal (128 kbps)"),
    "settings.quality.option_high" to l10n("بالا (160 kbps)", "High (160 kbps)"),
    "settings.quality.option_very_high" to l10n("خیلی بالا (320 kbps)", "Very high (320 kbps)"),
    "settings.lossless.title" to l10n("کیفیت صدای بی‌اتلاف", "Lossless audio quality"),
    "settings.lossless.on" to l10n(
        "روشن — صف‌های هم‌قالب نرخ نمونه‌برداری و عمق بیت اصلی را نگه می‌دارند؛ صف‌های ترکیبی به‌طور خودکار از زنجیرهٔ یکپارچهٔ 48 kHz استفاده می‌کنند.",
        "On — same-format queues keep native sample rate and bit depth; mixed-format queues automatically use the seamless 48 kHz medley chain.",
    ),
    "settings.lossless.off" to l10n(
        "خاموش — همهٔ صف‌ها از زنجیرهٔ یکپارچهٔ نرمال‌شدهٔ 48 kHz / 16-bit استریو استفاده می‌کنند.",
        "Off — every queue uses the normalized 48 kHz / 16-bit stereo seamless medley chain.",
    ),

    // ----- Library enrichment -----------------------------------------------------------
    "settings.enrichment.title" to l10n("غنی‌سازی کتابخانه", "Library enrichment"),
    "settings.enrichment.phase_fallback" to l10n(
        "در حال غنی‌سازی کتابخانه",
        "Enriching library",
    ),
    "settings.enrichment.processed" to l10n("%1\$d مورد پردازش شد", "%1\$d processed"),
    "settings.enrichment.description" to l10n(
        "جلدها، مدت‌ها، ژانرها، زندگی‌نامه‌ها و آلبوم‌نگاری‌ها از منابع عمومی",
        "Covers, durations, genres, bios and discographies from public sources",
    ),
    "settings.enrichment.last_run_prefix" to l10n("آخرین اجرا: ", "Last run: "),
    "settings.enrichment.images.one" to l10n("%1\$d تصویر", "%1\$d image"),
    "settings.enrichment.images.many" to l10n("%1\$d تصویر", "%1\$d images"),
    "settings.enrichment.elapsed" to l10n("%1\$s ثانیه", "%1\$ss"),
    "settings.enrich_missing.title" to l10n(
        "غنی‌سازی فراداده‌های ناقص",
        "Enrich missing metadata",
    ),
    "settings.enrich_missing.subtitle" to l10n(
        "پر کردن جلد، مدت و برچسب‌های ناقص در سراسر کتابخانه",
        "Fill missing artwork, durations and tags across your library",
    ),
    "settings.metadata_providers.title" to l10n("ارائه‌دهندگان فراداده", "Metadata providers"),
    "settings.metadata_providers.subtitle" to l10n(
        "MusicBrainz، Wikipedia، Deezer، iTunes، LRCLIB و بیشتر",
        "MusicBrainz, Wikipedia, Deezer, iTunes, LRCLIB and more",
    ),

    // ----- Software updates -------------------------------------------------------------
    "settings.update.checking" to l10n(
        "در حال بررسی GitHub Releases…",
        "Checking GitHub Releases…",
    ),
    "settings.update.downloading" to l10n(
        "در حال دانلود Muify %1\$s… %2\$d%%",
        "Downloading Muify %1\$s… %2\$d%%",
    ),
    "settings.update.ready" to l10n(
        "Muify %1\$s آمادهٔ نصب است",
        "Muify %1\$s is ready to install",
    ),
    "settings.update.available" to l10n(
        "Muify %1\$s موجود است",
        "Muify %1\$s is available",
    ),
    "settings.update.needs_permission_summary" to l10n(
        "به Muify اجازهٔ نصب بدهید، سپس «نصب به‌روزرسانی» را بزنید",
        "Allow installs from Muify, then tap Install update",
    ),
    "settings.update.up_to_date" to l10n(
        "از آخرین نسخه استفاده می‌کنید",
        "You're on the latest version",
    ),
    "settings.update.current_version" to l10n(
        "نسخهٔ %1\$s • آخرین APK را از GitHub Releases دریافت کنید",
        "Version %1\$s • get the latest APK from GitHub Releases",
    ),
    "settings.update.check_title" to l10n("بررسی به‌روزرسانی‌ها", "Check for updates"),
    "settings.update.version_label" to l10n("نسخهٔ %1\$s", "Version %1\$s"),
    "settings.update.downloading_update" to l10n(
        "در حال دانلود به‌روزرسانی… %1\$d%%",
        "Downloading update… %1\$d%%",
    ),
    "settings.update.install_permission_help" to l10n(
        "اندروید یک‌بار از شما اجازهٔ نصب از Muify را می‌خواهد. آن را در صفحهٔ سیستم فعال کنید، برگردید و «نصب به‌روزرسانی» را بزنید.",
        "Android asks you to allow installs from Muify once. Enable it in the system screen, come back and tap Install update.",
    ),
    "settings.update.install_button" to l10n("نصب به‌روزرسانی", "Install update"),
    "settings.update.download_button" to l10n("دانلود به‌روزرسانی", "Download update"),
    "settings.update.release_notes" to l10n("یادداشت‌های انتشار", "Release notes"),

    // ----- About & licences -------------------------------------------------------------
    "settings.about.app_version" to l10n("نسخهٔ برنامه", "App version"),
    "settings.about.source_code" to l10n("کد منبع", "Source code"),
    "settings.about.sample_licences" to l10n("مجوزهای موسیقی نمونه", "Sample music licences"),
    "settings.about.oss_licences" to l10n("مجوزهای متن‌باز", "Open-source licences"),
    "settings.sample_licences.line_1" to l10n(
        "کتابخانهٔ نمونهٔ همراه برنامه",
        "Bundled starter library",
    ),
    "settings.sample_licences.line_2" to l10n(
        "«The Run» از Kai Engel — Creative Commons Attribution 3.0 Unported (CC BY 3.0). منبع: archive.org/details/KaiEngelTheRun",
        "“The Run” by Kai Engel — Creative Commons Attribution 3.0 Unported (CC BY 3.0). Source: archive.org/details/KaiEngelTheRun",
    ),
    "settings.sample_licences.line_3" to l10n(
        "«Audionautix: Acoustic» از Jason Shaw (Audionautix) — Creative Commons Attribution 3.0 United States (CC BY 3.0 US). منبع: archive.org/details/Audionautix_Acoustic-9870",
        "“Audionautix: Acoustic” by Jason Shaw (Audionautix) — Creative Commons Attribution 3.0 United States (CC BY 3.0 US). Source: archive.org/details/Audionautix_Acoustic-9870",
    ),
    "settings.sample_licences.line_4" to l10n(
        "هر دو اثر برای کتابخانهٔ آفلاین نمونه به MP3 با نرخ 128 kbps بازرمزگذاری شده‌اند. اطلاعات انتساب همراه هر قطعه در برنامه و در assets/licenses/SAMPLE_MUSIC_LICENSES.md ذخیره شده است.",
        "Both releases were re-encoded to 128 kbps MP3 for the offline starter library. Attribution is stored with each track in the app and in assets/licenses/SAMPLE_MUSIC_LICENSES.md.",
    ),
    "settings.sample_licences.line_5" to l10n(
        "قطعه‌هایی که از Internet Archive دانلود می‌شوند فرادادهٔ مجوز خود را که بارگذاران ارائه می‌دهند حفظ می‌کنند. برای دیدن مجوز و اطلاعات انتساب، «اطلاعات قطعه» را برای هر قطعه باز کنید.",
        "Tracks downloaded from the Internet Archive keep their own licence metadata, which is supplied by uploaders. Open Track info on any track to see its licence and attribution.",
    ),
    "settings.oss_licences.line_1" to l10n(
        "قلم Figtree — پروانهٔ SIL Open Font License 1.1 (Erik Kennedy)",
        "Figtree font — SIL Open Font License 1.1 (Erik Kennedy)",
    ),
    "settings.oss_licences.line_1b" to l10n(
        "قلم وزیرمتن (Vazirmatn) — پروانهٔ SIL Open Font License 1.1 (Saber Rastikerdar)",
        "Vazirmatn font — SIL Open Font License 1.1 (Saber Rastikerdar)",
    ),
    "settings.oss_licences.line_2" to l10n(
        "Jetpack Compose، Media3 / ExoPlayer، AndroidX — Apache License 2.0",
        "Jetpack Compose, Media3 / ExoPlayer, AndroidX — Apache License 2.0",
    ),
    "settings.oss_licences.line_3" to l10n("OkHttp — Apache License 2.0", "OkHttp — Apache License 2.0"),
    "settings.oss_licences.line_4" to l10n("Coil — Apache License 2.0", "Coil — Apache License 2.0"),
    "settings.oss_licences.line_5" to l10n(
        "kotlinx.coroutines و kotlinx.serialization — Apache License 2.0",
        "kotlinx.coroutines & kotlinx.serialization — Apache License 2.0",
    ),
    "settings.oss_licences.line_6" to l10n(
        "libtorrent4j — پروانهٔ MIT (پشتیبانی اختیاری از تورنت)",
        "libtorrent4j — MIT License (optional torrent support)",
    ),
    "settings.oss_licences.line_7" to l10n(
        "متن ترانه‌ها از طریق lrclib.net ارائه می‌شود؛ شرایط را در lrclib.net ببینید.",
        "Lyrics are provided via lrclib.net; see lrclib.net for its terms.",
    ),

    // ----- Diagnostics ------------------------------------------------------------------
    "settings.debug_logging.title" to l10n("ثبت رویدادهای عیب‌یابی", "Debug logging"),
    "settings.debug_logging.on" to l10n(
        "روشن — رویدادهای خرابی، پخش و همگام‌سازی ابری را روی این دستگاه ثبت می‌کند. نظرسنجی پس‌زمینه‌ای ندارد؛ هر وقت لازم شد گزارش را به اشتراک بگذارید.",
        "On — records crash, playback and cloud sync events on this device. No background polling; share the log when needed.",
    ),
    "settings.debug_logging.off" to l10n(
        "خاموش — برای ذخیرهٔ گزارش‌های محلی خرابی، پخش و همگام‌سازی ابری جهت عیب‌یابی روشن کنید. مصرف باتری کم است.",
        "Off — turn on to save local crash, playback and cloud sync logs for troubleshooting. Low battery impact.",
    ),
    "settings.share_debug_log.title" to l10n(
        "اشتراک‌گذاری گزارش عیب‌یابی",
        "Share debug log",
    ),
    "settings.share_debug_log.subtitle" to l10n(
        "فایل muify-debug.log و آخرین گزارش خرابی را خروجی می‌گیرد. همچنین در Android/data/com.muify.app/files/debug-logs/",
        "Exports muify-debug.log and the last crash report. Also at Android/data/com.muify.app/files/debug-logs/",
    ),
    "settings.share_debug_log.failed" to l10n(
        "اشتراک‌گذاری گزارش عیب‌یابی ممکن نشد",
        "Couldn't share the debug log",
    ),

    // ----- Footer -----------------------------------------------------------------------
    "settings.footer" to l10n(
        "Muify یک پخش‌کنندهٔ موسیقی محلی است. کتابخانهٔ شما روی همین دستگاه می‌ماند. حساب Muify Cloud اختیاری است و همگام‌سازی آرشیو و پخش ابری را اضافه می‌کند — بدون تبلیغات، بدون ردیابی. Muify وابستگی‌ای به Spotify ندارد.",
        "Muify is a local-first music player. Your library stays on this device. A Muify Cloud account is optional and adds archive sync and cloud streaming — no ads, no telemetry. Muify is not affiliated with Spotify.",
    ),

    // ----- Downloads screen -------------------------------------------------------------
    "downloads.title" to l10n("دانلودها", "Downloads"),
    "downloads.empty.title" to l10n("هنوز دانلودی نیست", "No downloads yet"),
    "downloads.empty.subtitle" to l10n(
        "موسیقی Creative Commons را از Internet Archive دانلود کنید یا فایل‌های خودتان را اضافه کنید. دانلودها به‌صورت خصوصی روی این دستگاه می‌مانند.",
        "Download Creative Commons music from the Internet Archive or add your own files. Downloads stay private on this device.",
    ),
    "downloads.find_music" to l10n("پیدا کردن موسیقی", "Find music"),
    "downloads.add_music" to l10n("افزودن موسیقی", "Add music"),
    "downloads.section.downloading" to l10n("در حال دانلود", "Downloading"),
    "downloads.section.recently_downloaded" to l10n("اخیراً دانلودشده", "Recently downloaded"),
    "downloads.resume_all" to l10n("ادامهٔ همه", "Resume all"),
    "downloads.retry_all" to l10n("تلاش دوباره برای همه", "Retry all"),
    "downloads.footer" to l10n(
        "دانلودها تا وقتی Muify باز است انجام می‌شوند. «توقف موقت همه» فایل‌های نیمه‌کارهٔ HTTP و تورنت را نگه می‌دارد و دانلودهای هوشمند را متوقف می‌کند؛ «ادامهٔ همه» کارهای متوقف‌شده را ادامه می‌دهد. «توقف همه» دانلودهای فعال و متوقف را لغو می‌کند — موارد تکمیل‌شده و ناموفق تا حذف‌شدن در فهرست می‌مانند.",
        "Downloads run while Muify is open. Pause all keeps partial HTTP and torrent files and pauses smart downloads; Resume all continues paused work. Stop all cancels active and paused downloads — finished and failed items stay listed until removed.",
    ),
    "downloads.queue.title" to l10n("صف دانلود", "Download queue"),
    "downloads.queue.summary_active_paused" to l10n(
        "%1\$d فعال • %2\$d متوقف",
        "%1\$d active • %2\$d paused",
    ),
    "downloads.queue.summary_active" to l10n("%1\$d فعال", "%1\$d active"),
    "downloads.queue.summary_paused" to l10n("%1\$d متوقف", "%1\$d paused"),
    "downloads.queue.nothing" to l10n(
        "چیزی در حال دانلود نیست",
        "Nothing downloading",
    ),
    "downloads.queue.description" to l10n(
        "«توقف موقت همه» فایل‌های نیمه‌کاره را نگه می‌دارد و دانلودهای HTTP، تورنت و هوشمند را متوقف می‌کند. «ادامهٔ همه» آن‌ها را ادامه می‌دهد. «توقف همه» دانلودهای فعال و متوقف را لغو می‌کند.",
        "Pause all keeps partial files and pauses HTTP, torrent and smart downloads. Resume all continues them. Stop all cancels active and paused downloads.",
    ),
    "downloads.pause_all" to l10n("توقف موقت همه", "Pause all"),
    "downloads.stop_all" to l10n("توقف همه", "Stop all"),
    "downloads.storage.title" to l10n("روی این دستگاه", "On this device"),
    "downloads.storage.reading" to l10n(
        "در حال خواندن فضای ذخیره‌سازی…",
        "Reading storage…",
    ),
    "downloads.storage.used" to l10n(" استفاده‌شده", " used"),
    "downloads.storage.summary" to l10n(
        "%1\$d از %2\$d قطعه دانلود شده · صدا %3\$s · جلد %4\$s",
        "%1\$d of %2\$d tracks downloaded · Audio %3\$s · Artwork %4\$s",
    ),
    "downloads.storage.free_space" to l10n(
        "%1\$s آزاد از %2\$s روی این دستگاه",
        "%1\$s free of %2\$s on this device",
    ),
    "downloads.storage.low_warning" to l10n(
        "فضای کم — دانلودها دست‌کم به 80 MB فضای آزاد نیاز دارند.",
        "Low storage — downloads need at least 80 MB free.",
    ),
    "downloads.storage.privacy_note" to l10n(
        "دانلودها و ورودها در فضای ذخیره‌سازی خصوصی برنامهٔ Muify نگهداری می‌شوند و روی همین گوشی می‌مانند. دانلودهای نیمه‌کاره هنگام تلاش دوباره ادامه می‌یابند.",
        "Downloads and imports are stored in Muify's private app storage and stay on this phone. Partial downloads resume on retry.",
    ),
    "downloads.torrents.title" to l10n("تورنت‌ها", "Torrents"),
    "downloads.torrents.empty" to l10n("هنوز دانلود تورنتی نیست", "No torrent downloads yet"),
    "downloads.torrents.active" to l10n("%1\$d در حال دانلود", "%1\$d downloading"),
    "downloads.torrents.paused" to l10n("%1\$d متوقف", "%1\$d paused"),
    "downloads.torrents.paused_completed" to l10n(
        "%1\$d متوقف · %2\$d تکمیل‌شده",
        "%1\$d paused · %2\$d completed",
    ),
    "downloads.torrents.completed" to l10n("%1\$d تکمیل‌شده", "%1\$d completed"),
    "downloads.torrents.description" to l10n(
        "نتایج جستجوی تورنت، پیوندهای مگنت و دانلودهای .torrent. فایل‌های صوتی پس از تکمیل به «فایل‌های محلی» وارد می‌شوند.",
        "Torrent search results, magnet links and .torrent downloads. Audio files are imported into Local Files when complete.",
    ),
    "downloads.torrents.open" to l10n("باز کردن دانلودهای تورنت", "Open torrent downloads"),
    "downloads.action.cancel" to l10n("لغو دانلود", "Cancel download"),
    "downloads.action.resume" to l10n("ادامهٔ دانلود", "Resume download"),
    "downloads.action.remove_paused" to l10n("حذف دانلود متوقف‌شده", "Remove paused download"),
    "downloads.cancelled" to l10n("لغو شده", "Cancelled"),
    "downloads.failed" to l10n("دانلود ناموفق بود", "Download failed"),
    "downloads.action.remove_from_list" to l10n("حذف از فهرست", "Remove from list"),
)
