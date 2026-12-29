package com.muify.app.i18n

import java.util.Locale

/**
 * Accessor for the localized UI string table. Keys are dotted identifiers such as
 * `settings.title`; both Persian and English tables are required to contain every key with a
 * non-blank value (enforced by unit tests).
 *
 * Formatting templates use [String.format] placeholders (`%1$s`, `%2$d`, ...) so Persian copy can
 * reorder arguments naturally. Use [format] / [plural] instead of raw string concatenation.
 */
class AppStrings internal constructor(
    val language: String,
    private val values: Map<String, String>,
) {
    val isRtl: Boolean get() = AppLanguage.isRtl(language)

    val keyCount: Int get() = values.size

    fun keys(): Set<String> = values.keys

    operator fun get(key: String): String = values[key] ?: key

    fun has(key: String): Boolean = key in values

    /** Formats the template stored under [key] with [args]; never throws on malformed templates. */
    fun format(key: String, vararg args: Any?): String {
        val template = get(key)
        if (args.isEmpty()) return template
        return runCatching { String.format(Locale.ROOT, template, *args) }.getOrElse { template }
    }

    /**
     * Chooses the singular/plural key for [count] and formats it with the count as the first
     * argument. Persian tables can point both keys at the same template.
     */
    fun plural(count: Long, oneKey: String, otherKey: String, vararg args: Any?): String =
        format(if (count == 1L) oneKey else otherKey, count, *args)

    fun plural(count: Int, oneKey: String, otherKey: String, vararg args: Any?): String =
        plural(count.toLong(), oneKey, otherKey, *args)

    companion object {
        fun of(language: String): AppStrings = stringsFor(language)
    }
}
