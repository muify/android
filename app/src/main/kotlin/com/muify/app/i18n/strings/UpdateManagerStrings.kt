package com.muify.app.i18n.strings

/** Translation table used by background managers and notifications. */
internal val updateManagerStrings: Map<String, Pair<String, String>> = mapOf(
    "update_manager.checking_already" to l10n(
        "بررسی به‌روزرسانی از قبل در جریان است…",
        "Checking for updates already…",
    ),
    "update_manager.available" to l10n(
        "Muify %1\$s موجود است",
        "Muify %1\$s is available",
    ),
    "update_prompt.title" to l10n("به‌روزرسانی موجود است", "Update available"),
    "update_prompt.detail" to l10n("Muify نسخهٔ %1\$s موجود است", "Muify %1\$s is available"),
    "update_prompt.update" to l10n("به‌روزرسانی", "Update"),
    "update_prompt.dismiss" to l10n("بستن اعلان به‌روزرسانی", "Dismiss update prompt"),
    "update_manager.up_to_date" to l10n(
        "از آخرین نسخهٔ Muify استفاده می‌کنید",
        "You're on the latest version of Muify",
    ),
    "update_manager.no_release" to l10n(
        "هنوز هیچ نسخه‌ای از Muify منتشر نشده است",
        "No Muify release has been published yet",
    ),
    "update_manager.check_failed" to l10n(
        "بررسی به‌روزرسانی ممکن نشد. دوباره تلاش کنید.",
        "Couldn't check for updates. Try again.",
    ),
    "update_manager.check_http_error" to l10n(
        "بررسی به‌روزرسانی ممکن نشد (HTTP %1\$d).",
        "Couldn't check for updates (HTTP %1\$d).",
    ),
    "update_manager.server_no_data" to l10n(
        "سرور به‌روزرسانی هیچ داده‌ای برنگرداند.",
        "The update server returned no data.",
    ),
    "update_manager.no_storage" to l10n(
        "فضای ذخیره‌سازی کافی برای این به‌روزرسانی وجود ندارد.",
        "Not enough free storage for this update.",
    ),
    "update_manager.download_http_error" to l10n(
        "دانلود به‌روزرسانی ناموفق بود (HTTP %1\$d).",
        "Update download failed (HTTP %1\$d).",
    ),
    "update_manager.download_no_data" to l10n(
        "دانلود به‌روزرسانی هیچ داده‌ای برنگرداند.",
        "Update download returned no data.",
    ),
    "update_manager.download_empty" to l10n(
        "فایل به‌روزرسانی دانلودشده خالی بود.",
        "The downloaded update was empty.",
    ),
    "update_manager.download_incomplete" to l10n(
        "دانلود به‌روزرسانی ناقص بود (%1\$d از %2\$d بایت).",
        "The update download was incomplete (%1\$d of %2\$d bytes).",
    ),
    "update_manager.download_done" to l10n(
        "به‌روزرسانی دانلود شد — «نصب به‌روزرسانی» را بزنید",
        "Update downloaded — tap Install update",
    ),
    "update_manager.download_failed" to l10n(
        "دانلود به‌روزرسانی ممکن نشد. دوباره تلاش کنید.",
        "Couldn't download the update. Try again.",
    ),
    "update_manager.file_missing" to l10n(
        "فایل به‌روزرسانی وجود ندارد. آن را دوباره دانلود کنید.",
        "The update file is missing. Download it again.",
    ),
    "update_manager.allow_installs" to l10n(
        "به Muify اجازهٔ نصب بدهید، سپس دوباره «نصب به‌روزرسانی» را بزنید",
        "Allow installs from Muify, then tap Install update again",
    ),
    "update_manager.installer_failed" to l10n(
        "باز کردن نصب‌کننده ممکن نشد. دوباره تلاش کنید.",
        "Couldn't open the installer. Try again.",
    ),
    "update_manager.invalid_apk" to l10n(
        "فایل دانلودشده یک برنامهٔ معتبر Android نیست. به‌روزرسانی را دوباره دانلود کنید.",
        "The downloaded file isn't a valid Android app. Download the update again.",
    ),
    "update_manager.wrong_app" to l10n(
        "به‌روزرسانی دانلودشده متعلق به برنامهٔ دیگری است و نصب نشد.",
        "The downloaded update belongs to a different app and was not installed.",
    ),
    "update_manager.not_newer" to l10n(
        "این به‌روزرسانی از نسخهٔ نصب‌شده جدیدتر نیست، بنابراین نصب نشد.",
        "This update is not newer than the installed version, so it was not installed.",
    ),
)
