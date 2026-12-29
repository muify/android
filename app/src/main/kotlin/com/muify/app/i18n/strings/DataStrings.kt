package com.muify.app.i18n.strings

/** Translation table used by background managers and notifications. */
internal val dataStrings: Map<String, Pair<String, String>> = mapOf(
    // ImportParser and LibraryRepository backup import errors
    "data.import.too_large" to l10n(
        "حجم این فایل %1\$d مگابایت است. برای پشتیبان‌های بزرگ اسپاتیفای، اسکریپت tools/spotify_to_muify.py را روی یک رایانه اجرا کنید و فایل کوچک‌ترِ ساخته‌شده را وارد کنید.",
        "This file is %1\$d MB. For large Spotify backups, run tools/spotify_to_muify.py on a computer and import the smaller generated file.",
    ),
    "data.import.malformed_muify" to l10n(
        "فایل کتابخانهٔ Muify نامعتبر است: %1\$s",
        "The Muify library file is malformed: %1\$s",
    ),
    "data.import.invalid_json" to l10n(
        "این فایل JSON معتبر نیست.",
        "That file isn't valid JSON.",
    ),
    "data.import.unrecognized_format" to l10n(
        "قالب پشتیبان شناسایی نشد.",
        "Unrecognized backup format.",
    ),
    "data.import.unrecognized_format_in" to l10n(
        "قالب پشتیبان در %1\$s شناسایی نشد.",
        "Unrecognized backup format in %1\$s.",
    ),
    "data.import.no_files_selected" to l10n(
        "هیچ فایلی انتخاب نشده است.",
        "No files selected.",
    ),
    "data.import.open_failed" to l10n(
        "باز کردن فایل انتخاب‌شده ممکن نشد.",
        "Couldn't open the selected file.",
    ),
    "data.import.open_one_failed" to l10n(
        "باز کردن یکی از فایل‌های انتخاب‌شده ممکن نشد.",
        "Couldn't open one of the selected files.",
    ),
    "data.import.backup_too_large" to l10n(
        "این پشتیبان برای وارد کردن مستقیم بیش از حد بزرگ است. ابتدا با tools/spotify_to_muify.py یک فایل فشرده بسازید.",
        "That backup is too large to import directly. Use tools/spotify_to_muify.py to create a compact file first.",
    ),

    // LocalFileImporter failures and fallback labels
    "data.local_import.audio_file" to l10n("فایل صوتی", "audio file"),
    "data.local_import.fail.duration_mismatch" to l10n(
        "عدم تطابق مدت‌زمان",
        "duration mismatch",
    ),
    "data.local_import.fail.target_missing" to l10n(
        "ترک مقصد یافت نشد",
        "target track missing",
    ),
    "data.local_import.fail.single_file" to l10n(
        "دقیقاً یک فایل صوتی انتظار می‌رفت",
        "expected exactly one audio file",
    ),
)
