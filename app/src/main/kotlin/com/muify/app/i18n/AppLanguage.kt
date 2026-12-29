package com.muify.app.i18n

/**
 * Supported UI languages. Persian is the default when no language has been stored yet
 * (including libraries written by builds that predate localization).
 */
object AppLanguage {
    const val FA = "fa"
    const val EN = "en"
    const val DEFAULT = FA

    val supported: List<String> = listOf(FA, EN)

    /** Normalizes persisted/raw language tags to a supported code; unknown values fall back to fa. */
    fun normalize(raw: String?): String {
        val tag = raw?.trim()?.lowercase()?.replace('_', '-').orEmpty()
        return when {
            tag == EN || tag.startsWith("en-") -> EN
            tag == FA || tag.startsWith("fa-") -> FA
            else -> DEFAULT
        }
    }

    fun isSupported(raw: String?): Boolean {
        val tag = raw?.trim()?.lowercase()?.replace('_', '-').orEmpty()
        return tag == FA || tag == EN || tag.startsWith("fa-") || tag.startsWith("en-")
    }

    fun isRtl(raw: String?): Boolean = normalize(raw) == FA

    /** Native display name for the language picker ("فارسی" / "English"). */
    fun displayName(raw: String?): String = when (normalize(raw)) {
        FA -> "فارسی"
        else -> "English"
    }
}
