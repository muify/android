package com.muify.app.i18n

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.LayoutDirection

/** Current UI strings, provided at the app root from the persisted language setting. */
val LocalStrings = compositionLocalOf { stringsFor(AppLanguage.DEFAULT) }

/** Current normalized language code (`fa` or `en`). */
val LocalAppLanguage = compositionLocalOf { AppLanguage.DEFAULT }

fun layoutDirectionFor(language: String?): LayoutDirection =
    if (AppLanguage.isRtl(language)) LayoutDirection.Rtl else LayoutDirection.Ltr
