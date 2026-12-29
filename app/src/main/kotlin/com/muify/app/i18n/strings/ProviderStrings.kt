package com.muify.app.i18n.strings

/** Localized names, descriptions and legal notes for the provider registry cards. */
internal val providerStrings: Map<String, Pair<String, String>> = mapOf(
    // Internet Archive
    "provider.internet_archive.name" to l10n("Internet Archive", "Internet Archive"),
    "provider.internet_archive.description" to l10n(
        "انتشارهای Creative Commons و مالکیت عمومی از نت‌لیبل‌ها؛ دانلود کامل MP3 بدون نیاز به کلید.",
        "Creative Commons and public-domain netlabel releases. Keyless, full-length MP3 downloads.",
    ),
    "provider.internet_archive.legal_note" to l10n(
        "مجوزها را بارگذارندگان ارائه می‌کنند. Muify وجود نشانی صریح مجوز CC/PD را الزامی می‌کند، به‌طور پیش‌فرض موارد NC/ND را فیلتر می‌کند و همراه هر دانلود اطلاعات ارجاع را ذخیره می‌کند.",
        "Licences are supplied by uploaders. Muify requires an explicit CC/PD licence URL, filters NC/ND by default, and stores attribution with every download.",
    ),

    // Torrent
    "provider.torrent.name" to l10n("جستجو و دانلود BitTorrent", "BitTorrent search & downloads"),
    "provider.torrent.description" to l10n(
        "در نمایه‌های عمومی تورنت موسیقی (Torrents-CSV، BT4G، Knaben و The Pirate Bay) جستجو کنید؛ انتشارهای Hi-Res و بی‌اتلاف در اولویت قرار می‌گیرند. یا هر فایل .torrent، نشانی یا پیوند مگنت را اضافه کنید. فقط فایل‌های صوتی دانلود و به «فایل‌های محلی» وارد می‌شوند.",
        "Search public music torrent indexes (Torrents-CSV, BT4G, Knaben and The Pirate Bay) with Hi-Res and lossless releases ranked first, or add any .torrent file, URL or magnet link. Only audio files are downloaded and imported into Local Files.",
    ),
    "provider.torrent.legal_note" to l10n(
        "Muify خودش تورنتی میزبانی یا نمایه‌سازی نمی‌کند؛ جستجوها فقط به درخواست شما به نمایه‌های عمومی شخص ثالث فرستاده می‌شوند. نتایج از نمایه‌ها و DHT می‌آیند و ممکن است شامل مطالبی باشند که دانلود قانونی آن‌ها در حوزهٔ قضایی شما مجاز نیست — مسئولانه دانلود و اشتراک‌گذاری کنید.",
        "Muify does not host or index torrents itself; searches go to third-party public indexes when you ask. Results come from DHT/torrent indexes and may include material you cannot lawfully download in your jurisdiction — download and share responsibly.",
    ),

    // Torrents-CSV
    "provider.torrents_csv.name" to l10n("Torrents-CSV", "Torrents-CSV"),
    "provider.torrents_csv.description" to l10n(
        "نمایهٔ جستجوی باز تورنت با نتایج JSON، شمارندهٔ seeder/leecher و نام انتشارهایی که تشخیص نسخه‌های FLAC، 24-bit و hi-res را آسان می‌کنند.",
        "Open torrent search index with JSON results, seeder/leecher counts and release names that make FLAC, 24-bit and hi-res editions easy to spot.",
    ),
    "provider.torrents_csv.legal_note" to l10n(
        "نمایهٔ عمومی DHT که در لحظهٔ درخواست پرس‌وجو می‌شود؛ Muify فقط متن جستجوی شما را می‌فرستد و پیوندهای مگنت را از info hashهای برگشتی می‌سازد.",
        "Public DHT index queried on demand; Muify sends only your search text and constructs magnet links from returned info hashes.",
    ),

    // BT4G
    "provider.bt4g.name" to l10n("BT4G", "BT4G"),
    "provider.bt4g.description" to l10n(
        "جستجوی تورنت مبتنی بر DHT با نتایج RSS، پیوندهای مگنت و فرادادهٔ حجم/دسته‌بندی. در جستجوی موسیقی مبتنی بر کیفیت با Torrents-CSV ادغام می‌شود.",
        "DHT-based torrent search with RSS results, magnet links and size/category metadata. Merged with Torrents-CSV in the quality-ranked music search.",
    ),
    "provider.bt4g.legal_note" to l10n(
        "نمایهٔ عمومی DHT که در لحظهٔ درخواست پرس‌وجو می‌شود؛ نتایج فهرست‌های شخص ثالث هستند و Muify هیچ فایلی میزبانی نمی‌کند.",
        "Public DHT index queried on demand; results are third-party listings and Muify doesn't host any files.",
    ),

    // Knaben
    "provider.knaben.name" to l10n("Knaben", "Knaben"),
    "provider.knaben.description" to l10n(
        "جستجوی فراگیر در چندین تراکر عمومی با پیوندهای مگنت، شمارندهٔ seeder و دسته‌بندی‌های Audio/Lossless. در جستجوی موسیقی مبتنی بر کیفیت Muify ادغام می‌شود.",
        "Meta-search across several public trackers with magnet links, seeder counts and Audio/Lossless categories. Merged into Muify's quality-ranked music search.",
    ),
    "provider.knaben.legal_note" to l10n(
        "نمایهٔ عمومی جستجوی فراگیر که در لحظهٔ درخواست پرس‌وجو می‌شود؛ نتایج فهرست‌های شخص ثالث هستند و Muify هیچ فایلی میزبانی نمی‌کند.",
        "Public meta-search queried on demand; results are third-party listings and Muify doesn't host any files.",
    ),

    // The Pirate Bay
    "provider.thepiratebay.name" to l10n("The Pirate Bay (apibay)", "The Pirate Bay (apibay)"),
    "provider.thepiratebay.description" to l10n(
        "API جیسون بدون کلید apibay.org که در دستهٔ Audio پرس‌وجو می‌شود، با شمارندهٔ seeder/leecher و info hashها. در جستجوی موسیقی مبتنی بر کیفیت ادغام می‌شود.",
        "Keyless apibay.org JSON API queried in the Audio category, with seeder/leecher counts and info hashes. Merged into the quality-ranked music search.",
    ),
    "provider.thepiratebay.legal_note" to l10n(
        "API عمومی تراکر که در لحظهٔ درخواست پرس‌وجو می‌شود؛ نتایج فهرست‌های شخص ثالث هستند و Muify هیچ فایلی میزبانی نمی‌کند.",
        "Public tracker API queried on demand; results are third-party listings and Muify doesn't host any files.",
    ),

    // Redacted
    "provider.redacted.name" to l10n("Redacted (RED)", "Redacted (RED)"),
    "provider.redacted.description" to l10n(
        "تراکر موسیقی بی‌اتلاف فقط با دعوت که به‌خاطر انتشارهای FLAC، 24-bit، وینیل و WEB با گزینش سخت‌گیرانه شناخته می‌شود. به حساب کاربری و دسترسی API خودتان (Gazelle) نیاز دارد.",
        "Invite-only lossless music tracker known for FLAC, 24-bit, vinyl and WEB releases with strict curation. Requires your own account and API access (Gazelle).",
    ),
    "provider.redacted.legal_note" to l10n(
        "تراکر خصوصی: Muify دعوت‌نامه، ورود یا قواعد نسبت (ratio) را دور نمی‌زند. در این نسخه به‌طور خودکار پرس‌وجو نمی‌شود؛ یک آداپتور اختیاری API مربوط به Gazelle با اعتبارنامه‌های خود شما در برنامه است.",
        "Private tracker: Muify does not bypass invites, login or ratio rules. Not queried automatically in this build; an optional Gazelle API adapter using your own credentials is planned.",
    ),

    // Orpheus
    "provider.orpheus.name" to l10n("Orpheus (OPS)", "Orpheus (OPS)"),
    "provider.orpheus.description" to l10n(
        "تراکر موسیقی مبتنی بر Gazelle و فقط با دعوت، با کاتالوگ بزرگ بی‌اتلاف و گزینش قوی FLAC/24-bit. به حساب کاربری و دسترسی API خودتان نیاز دارد.",
        "Invite-only Gazelle-based music tracker with a large lossless catalogue and strong FLAC/24-bit selection. Requires your own account and API access.",
    ),
    "provider.orpheus.legal_note" to l10n(
        "تراکر خصوصی: Muify دعوت‌نامه، ورود یا قواعد نسبت (ratio) را دور نمی‌زند. در این نسخه به‌طور خودکار پرس‌وجو نمی‌شود؛ یک آداپتور اختیاری API مربوط به Gazelle با اعتبارنامه‌های خود شما در برنامه است.",
        "Private tracker: Muify does not bypass invites, login or ratio rules. Not queried automatically in this build; an optional Gazelle API adapter using your own credentials is planned.",
    ),

    // RuTracker
    "provider.rutracker.name" to l10n("RuTracker", "RuTracker"),
    "provider.rutracker.description" to l10n(
        "کاتالوگ بسیار بزرگ موسیقی بی‌اتلاف و MP3 با پیوندهای مگنت و انتشارهای سبک انجمن. نیازمند ورود به حساب و کپچا است؛ API عمومی ندارد.",
        "Very large lossless and MP3 music catalogue with magnet links and forum-style releases. Requires account login and captcha; no public API.",
    ),
    "provider.rutracker.legal_note" to l10n(
        "یکپارچه نشده است: ورود و کپچای خودکار شکننده است و خلاف شرایط سایت است. دسترسی با حساب خصوصی به یک جریان صریح و کاربرمحور نیاز دارد.",
        "Not integrated: automated login/captcha is brittle and against the site's terms. Private account access would need an explicit user-driven flow.",
    ),

    // MusicBrainz
    "provider.musicbrainz.name" to l10n("MusicBrainz", "MusicBrainz"),
    "provider.musicbrainz.description" to l10n(
        "دانشنامهٔ باز موسیقی: ضبط‌های مرجع، گروه‌های انتشار، هنرمندان، سبک‌ها، MBIDها و ISRCها.",
        "Open music encyclopedia: canonical recordings, release groups, artists, genres, MBIDs and ISRCs.",
    ),
    "provider.musicbrainz.legal_note" to l10n(
        "داده‌های اصلی CC0 هستند؛ استفاده از API نیازمند User-Agent توصیفی و حداکثر ۱ درخواست در ثانیه است.",
        "Core data is CC0; API usage requires a descriptive User-Agent and at most 1 request per second.",
    ),

    // Cover Art Archive
    "provider.cover_art_archive.name" to l10n("Cover Art Archive", "Cover Art Archive"),
    "provider.cover_art_archive.description" to l10n(
        "جلدهای رویی برای گروه‌های انتشار MusicBrainz.",
        "Front covers for MusicBrainz release groups.",
    ),
    "provider.cover_art_archive.legal_note" to l10n(
        "اثر هنری متعلق به صاحبان آن است و فقط برای نمایش کتابخانهٔ خود کاربر به‌صورت محلی کش می‌شود.",
        "Artwork remains the property of its owners and is cached locally only to display the user's own library.",
    ),

    // Wikipedia / Wikimedia
    "provider.wikipedia.name" to l10n("Wikipedia / Wikimedia", "Wikipedia / Wikimedia"),
    "provider.wikipedia.description" to l10n(
        "زندگی‌نامه‌های هنرمندان و تصاویر اصلی از Wikipedia/Wikimedia Commons.",
        "Artist biographies and lead images from Wikipedia/Wikimedia Commons.",
    ),
    "provider.wikipedia.legal_note" to l10n(
        "متن با مجوز CC BY-SA است؛ تصاویر مجوزها و الزامات ارجاع خودشان را دارند. Muify نشانی منبع را روی نمایه ذخیره می‌کند.",
        "Text is CC BY-SA; images carry their own licences and attribution requirements. Muify stores the source URL on the profile.",
    ),

    // Deezer metadata
    "provider.deezer_metadata.name" to l10n("Deezer (فقط فراداده)", "Deezer (metadata only)"),
    "provider.deezer_metadata.description" to l10n(
        "فراداده و آثار هنری آلبوم، هنرمند و قطعه. فقط برای پر کردن فیلدهای جاافتادهٔ کتابخانه استفاده می‌شود.",
        "Album, artist and track metadata plus artwork. Used only to fill missing library fields.",
    ),
    "provider.deezer_metadata.legal_note" to l10n(
        "فقط جستجوی فراداده و آثار هنری. پیش‌نمایش‌های صوتی و قطعه‌های کامل Deezer هرگز دانلود نمی‌شوند؛ هیچ پایگاه دادهٔ موسیقی جداگانه‌ای توزیع نمی‌شود.",
        "Metadata/artwork lookups only. Deezer audio previews and full tracks are never downloaded; no separate music database is distributed.",
    ),

    // iTunes metadata
    "provider.itunes_metadata.name" to l10n("iTunes Search (فقط فراداده)", "iTunes Search (metadata only)"),
    "provider.itunes_metadata.description" to l10n(
        "فرادادهٔ جایگزین کاتالوگ و آثار هنری با کیفیت بالا برای فیلدهای جاافتاده.",
        "Fallback catalogue metadata and high-resolution artwork for missing fields.",
    ),
    "provider.itunes_metadata.legal_note" to l10n(
        "فقط فراداده و آثار هنری؛ پیش‌نمایش‌ها و صدا هرگز دانلود نمی‌شوند. درخواست‌ها با فاصلهٔ محافظه‌کارانه ارسال می‌شوند.",
        "Metadata/artwork only; previews and audio are never downloaded. Requests are paced conservatively.",
    ),

    // LRCLIB
    "provider.lrclib.name" to l10n("LRCLIB", "LRCLIB"),
    "provider.lrclib.description" to l10n(
        "پایگاه دادهٔ اجتماعی متن ترانه بدون نیاز به کلید، شامل متن‌های همگام LRC و متن ساده.",
        "Keyless community lyrics database with synced LRC and plain lyrics.",
    ),
    "provider.lrclib.legal_note" to l10n(
        "فقط عنوان قطعه، هنرمند، آلبوم و مدت ارسال می‌شود. متن ترانه‌ها فقط برای پخش شخصی به کاربر نشان داده می‌شود و بازتوزیع نمی‌گردد.",
        "Only track title, artist, album and duration are sent. Lyrics are shown to the user for personal playback and not redistributed.",
    ),

    // Spotify export
    "provider.spotify_export.name" to l10n("خروجی Spotify شما", "Your Spotify export"),
    "provider.spotify_export.description" to l10n(
        "پلی‌لیست‌ها، آهنگ‌های پسندیده‌شده، آلبوم‌ها و هنرمندانی که از خروجی دادهٔ Spotify خودتان وارد کرده‌اید.",
        "Playlists, Liked Songs, albums and artists you imported from your own Spotify data export.",
    ),
    "provider.spotify_export.legal_note" to l10n(
        "فقط فراداده؛ بدون صدا و بدون دسترسی به حساب Spotify. به‌صورت محلی پردازش می‌شود و هرگز بارگذاری نمی‌شود.",
        "Metadata only; no audio and no Spotify account access. Processed locally and never uploaded.",
    ),

    // Wikimedia Commons
    "provider.wikimedia_commons.name" to l10n("صدای Wikimedia Commons", "Wikimedia Commons audio"),
    "provider.wikimedia_commons.description" to l10n(
        "ضبط‌های کامل Ogg/FLAC/WAV/MP3 بدون نیاز به کلید.",
        "Keyless full-length Ogg/FLAC/WAV/MP3 recordings.",
    ),
    "provider.wikimedia_commons.legal_note" to l10n(
        "فرادادهٔ مجوز برای هر فایل جداست؛ پیش از فعال‌سازی به ارجاع دقیق و مدیریت تلاش دوبارهٔ جستجو نیاز دارد.",
        "Per-file licence metadata; needs careful attribution and search retry handling before enabling.",
    ),

    // Openverse
    "provider.openverse.name" to l10n("Openverse Audio", "Openverse Audio"),
    "provider.openverse.description" to l10n(
        "صدای تجمیع‌شدهٔ CC (Jamendo، Wikimedia، Freesound). سهمیهٔ ناشناس فقط حدود ۱۰ جستجو در روز است.",
        "Aggregated CC audio (Jamendo, Wikimedia, Freesound). Anonymous quota is only ~10 searches/day.",
    ),
    "provider.openverse.legal_note" to l10n(
        "استفادهٔ عملیاتی به یک کلاینت رایگان OAuth و یک پراکسی بک‌اند نیاز دارد؛ رمزهای کلاینت هرگز نباید داخل APK قرار بگیرند.",
        "Production use needs a free OAuth client and a backend proxy; client secrets must never ship in the APK.",
    ),

    // Jamendo
    "provider.jamendo.name" to l10n("Jamendo", "Jamendo"),
    "provider.jamendo.description" to l10n(
        "کاتالوگ هنرمندان مستقل با دانلود کامل قطعه‌ها وقتی audiodownload_allowed برابر true باشد.",
        "Independent artist catalogue with full-length downloads when audiodownload_allowed is true.",
    ),
    "provider.jamendo.legal_note" to l10n(
        "نیازمند client_id رایگان و رعایت مجوز CC هر هنرمند و شرایط Jamendo است.",
        "Requires a free client_id and respect for each artist's CC licence and Jamendo terms.",
    ),

    // Incompetech
    "provider.incompetech.name" to l10n("Incompetech (Kevin MacLeod)", "Incompetech (Kevin MacLeod)"),
    "provider.incompetech.description" to l10n(
        "کاتالوگ گزینش‌شدهٔ CC BY 4.0 (حدود ۱٬۴۴۳ قطعه) از طریق یک خوراک JSON ایستای مستندنشده.",
        "Curated CC BY 4.0 catalogue (~1,443 tracks) via an undocumented static JSON feed.",
    ),
    "provider.incompetech.legal_note" to l10n(
        "مجوز CC BY 4.0 که ارجاع را الزامی می‌کند؛ API دارای SLA نیست، بنابراین یک آداپتور اختیاری گزینش‌شده خواهد بود.",
        "Attribution-required CC BY 4.0; no API SLA, so it would be an optional curated adapter.",
    ),

    // Telegram own bot
    "provider.telegram_own_bot.name" to l10n("ربات Telegram خودتان", "Your own Telegram bot"),
    "provider.telegram_own_bot.description" to l10n(
        "ربات @BotFather خودتان را متصل کنید و آن را به یک کانال یا گروه اضافه کنید. فایل‌های صوتی و موسیقی که پس از پیوستن ربات منتشر می‌شوند، در «فایل‌های Telegram» دانلود می‌شوند.",
        "Connect your own @BotFather bot and add it to a channel or group. Audio and music files posted after the bot joined are downloaded into Telegram Files.",
    ),
    "provider.telegram_own_bot.legal_note" to l10n(
        "فقط API رسمی Bot؛ توکن ربات شما در حافظهٔ خصوصی برنامه می‌ماند و فقط به api.telegram.org فرستاده می‌شود. محدودیت Cloud getFile برای هر فایل ۲۰ مگابایت است. فقط فایل‌هایی را همگام کنید که حق استفاده از آن‌ها را دارید؛ ربات‌های دانلودر شخص ثالث پشتیبانی نمی‌شوند.",
        "Official Bot API only; your bot token stays in app-private storage and is sent only to api.telegram.org. Cloud getFile is capped at 20 MB per file. Sync only files you have the right to use; third-party downloader bots remain unsupported.",
    ),

    // Telegram third-party bots
    "provider.telegram_third_party_bots.name" to l10n(
        "ربات‌های دانلودر شخص ثالث Telegram",
        "Third-party Telegram downloader bots",
    ),
    "provider.telegram_third_party_bots.description" to l10n(
        "ربات‌هایی مانند @DeezerMusicBot و @ahangifybot. عمداً یکپارچه نشده‌اند.",
        "Bots such as @DeezerMusicBot and @ahangifybot. Deliberately not integrated.",
    ),
    "provider.telegram_third_party_bots.legal_note" to l10n(
        "API عمومی ندارند، فرمان‌های تعاملی‌شان شکننده است، احتمالاً نسخه‌های غیرمجاز موسیقی دارای حق نشر ارائه می‌دهند و خطر حساب کاربری/نقض شرایط استفاده وجود دارد.",
        "No public API, brittle interactive commands, likely unauthorised copies of copyrighted music, and account/ToS risk.",
    ),

    // Unavailable sources
    "provider.freemusicarchive.name" to l10n("Free Music Archive API", "Free Music Archive API"),
    "provider.freemusicarchive.description" to l10n(
        "API قدیمی آفلاین است؛ سایت دیگر API عمومی JSON ارائه نمی‌دهد.",
        "Legacy API is offline; the site no longer offers a public JSON API.",
    ),
    "provider.freemusicarchive.legal_note" to l10n("از Muify کنار گذاشته شده است.", "Excluded from Muify."),

    "provider.ccmixter.name" to l10n("ccMixter API", "ccMixter API"),
    "provider.ccmixter.description" to l10n(
        "نشانی‌های قدیمی به صفحهٔ اصلی هدایت می‌شوند.",
        "Legacy endpoints redirect to the homepage.",
    ),
    "provider.ccmixter.legal_note" to l10n("از Muify کنار گذاشته شده است.", "Excluded from Muify."),

    "provider.pixabay_music.name" to l10n("Pixabay Music", "Pixabay Music"),
    "provider.pixabay_music.description" to l10n(
        "API مستند موسیقی ندارد؛ دانلودها پشت Cloudflare قرار دارند.",
        "No documented music API; downloads sit behind Cloudflare.",
    ),
    "provider.pixabay_music.legal_note" to l10n("از Muify کنار گذاشته شده است.", "Excluded from Muify."),
)
