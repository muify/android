package com.muify.app.i18n

import com.muify.app.i18n.strings.accountStrings
import com.muify.app.i18n.strings.archiveStrings
import com.muify.app.i18n.strings.artistStrings
import com.muify.app.i18n.strings.cloudManagerStrings
import com.muify.app.i18n.strings.commonStrings
import com.muify.app.i18n.strings.dataStrings
import com.muify.app.i18n.strings.downloadManagerStrings
import com.muify.app.i18n.strings.detailStrings
import com.muify.app.i18n.strings.homeStrings
import com.muify.app.i18n.strings.libraryStrings
import com.muify.app.i18n.strings.playbackManagerStrings
import com.muify.app.i18n.strings.playerStrings
import com.muify.app.i18n.strings.providerStrings
import com.muify.app.i18n.strings.searchStrings
import com.muify.app.i18n.strings.serviceStrings
import com.muify.app.i18n.strings.settingsStrings
import com.muify.app.i18n.strings.sheetStrings
import com.muify.app.i18n.strings.sourcesStrings
import com.muify.app.i18n.strings.syncManagerStrings
import com.muify.app.i18n.strings.toolSheetStrings
import com.muify.app.i18n.strings.torrentManagerStrings
import com.muify.app.i18n.strings.updateManagerStrings
import com.muify.app.i18n.strings.viewModelStrings

/**
 * All translation tables, one per feature area. Every entry is `key to (fa to en)` so both
 * languages always stay in sync at the definition site.
 */
internal val allStringTables: List<Map<String, Pair<String, String>>> = listOf(
    commonStrings,
    homeStrings,
    searchStrings,
    libraryStrings,
    detailStrings,
    artistStrings,
    archiveStrings,
    playerStrings,
    settingsStrings,
    sourcesStrings,
    accountStrings,
    sheetStrings,
    toolSheetStrings,
    viewModelStrings,
    serviceStrings,
    cloudManagerStrings,
    syncManagerStrings,
    downloadManagerStrings,
    playbackManagerStrings,
    updateManagerStrings,
    dataStrings,
    providerStrings,
    torrentManagerStrings,
)

private fun buildLanguageMap(pick: (Pair<String, String>) -> String): Map<String, String> = buildMap {
    for (table in allStringTables) {
        for ((key, value) in table) put(key, pick(value))
    }
}

val StringsFa: Map<String, String> = buildLanguageMap { it.first }
val StringsEn: Map<String, String> = buildLanguageMap { it.second }

private val AppStringsFa = AppStrings(AppLanguage.FA, StringsFa)
private val AppStringsEn = AppStrings(AppLanguage.EN, StringsEn)

/** Returns the cached [AppStrings] instance for [language]; missing/unknown values default to fa. */
fun stringsFor(language: String?): AppStrings = when (AppLanguage.normalize(language)) {
    AppLanguage.EN -> AppStringsEn
    else -> AppStringsFa
}
