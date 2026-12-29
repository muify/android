package com.muify.app.i18n

import androidx.compose.ui.unit.LayoutDirection
import com.muify.app.ui.util.formatLongDuration
import com.muify.app.ui.util.formatTrackCount
import com.muify.app.ui.util.greetingForHour
import com.muify.app.ui.util.relativeTime
import com.muify.app.ui.theme.Figtree
import com.muify.app.ui.theme.Vazirmatn
import com.muify.app.ui.theme.muifyFontFamily
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LocalizationTest {
    private val placeholder = Regex("%(?:\\d+\\$)?[a-zA-Z]")

    @Test
    fun `translation tables have identical keys and no blank entries`() {
        assertEquals(StringsFa.keys, StringsEn.keys)
        assertTrue(StringsFa.isNotEmpty())
        for (key in StringsFa.keys) {
            assertTrue("blank fa entry for $key", StringsFa.getValue(key).isNotBlank())
            assertTrue("blank en entry for $key", StringsEn.getValue(key).isNotBlank())
        }
    }

    @Test
    fun `translation tables contain no duplicate keys across domains`() {
        val seen = HashMap<String, Int>()
        allStringTables.forEachIndexed { tableIndex, table ->
            for (key in table.keys) {
                val previous = seen.put(key, tableIndex)
                assertEquals("duplicate key $key in tables $previous and $tableIndex", null, previous)
            }
        }
    }

    @Test
    fun `format placeholders match between Persian and English templates`() {
        for (key in StringsFa.keys) {
            val fa = placeholder.findAll(StringsFa.getValue(key)).map { it.value }.toSet()
            val en = placeholder.findAll(StringsEn.getValue(key)).map { it.value }.toSet()
            assertEquals("placeholder mismatch for $key", en, fa)
        }
    }

    @Test
    fun `stringsFor defaults to Persian and supports English`() {
        assertEquals(AppLanguage.FA, stringsFor(null).language)
        assertEquals(AppLanguage.FA, stringsFor("").language)
        assertEquals(AppLanguage.FA, stringsFor("de").language)
        assertEquals(AppLanguage.FA, stringsFor("fa").language)
        assertEquals(AppLanguage.EN, stringsFor("en").language)
        assertEquals(AppLanguage.FA, stringsFor("FA_IR").language)
        assertEquals(AppLanguage.EN, stringsFor("en-US").language)
        assertEquals("خانه", stringsFor("fa")["nav.home"])
        assertEquals("Home", stringsFor("en")["nav.home"])
    }

    @Test
    fun `language normalizes and reports direction and native names`() {
        assertEquals("fa", AppLanguage.normalize(null))
        assertEquals("fa", AppLanguage.normalize("unknown"))
        assertEquals("en", AppLanguage.normalize(" EN "))
        assertEquals("fa", AppLanguage.normalize("fa-IR"))
        assertTrue(AppLanguage.isRtl("fa"))
        assertFalse(AppLanguage.isRtl("en"))
        assertEquals("فارسی", AppLanguage.displayName("fa"))
        assertEquals("English", AppLanguage.displayName("en"))
        assertEquals(LayoutDirection.Rtl, layoutDirectionFor("fa"))
        assertEquals(LayoutDirection.Ltr, layoutDirectionFor("en"))
        assertEquals(LayoutDirection.Rtl, layoutDirectionFor(null))
    }

    @Test
    fun `Persian uses Vazirmatn and English uses Figtree`() {
        assertSame(Vazirmatn, muifyFontFamily("fa"))
        assertSame(Vazirmatn, muifyFontFamily(null))
        assertSame(Vazirmatn, muifyFontFamily("fa-IR"))
        assertSame(Figtree, muifyFontFamily("en"))
        assertSame(Figtree, muifyFontFamily("en-US"))
    }

    @Test
    fun `AppStrings format and plural resolve localized templates`() {
        val fa = stringsFor("fa")
        val en = stringsFor("en")
        assertEquals("5 min ago", en.format("common.time.minutes_ago", 5))
        assertEquals("5 دقیقه پیش", fa.format("common.time.minutes_ago", 5))
        assertEquals("1 song", en.plural(1, "common.count.song.one", "common.count.song.many"))
        assertEquals("2 songs", en.plural(2, "common.count.song.one", "common.count.song.many"))
        assertEquals("1 ترانه", fa.plural(1, "common.count.song.one", "common.count.song.many"))
        assertEquals("2 ترانه", fa.plural(2, "common.count.song.one", "common.count.song.many"))
        assertEquals("missing.key", en["missing.key"])
        assertTrue(en.has("nav.home"))
    }

    @Test
    fun `formatting helpers produce localized durations counts dates and greetings`() {
        val fa = stringsFor("fa")
        val en = stringsFor("en")

        assertEquals("2 hr 14 min", formatLongDuration((2 * 60 + 14) * 60_000L, en))
        assertEquals("2 ساعت و 14 دقیقه", formatLongDuration((2 * 60 + 14) * 60_000L, fa))
        assertEquals("45 min", formatLongDuration(45 * 60_000L, en))
        assertEquals("45 دقیقه", formatLongDuration(45 * 60_000L, fa))
        assertEquals("1 min", formatLongDuration(1L, en))

        assertEquals("1 song", formatTrackCount(1, en))
        assertEquals("42 songs", formatTrackCount(42, en))
        assertEquals("1 ترانه", formatTrackCount(1, fa))
        assertEquals("42 ترانه", formatTrackCount(42, fa))

        val now = 1_700_000_000_000L
        assertEquals("Just now", relativeTime(now - 30_000L, now, en))
        assertEquals("همین الان", relativeTime(now - 30_000L, now, fa))
        assertEquals("5 min ago", relativeTime(now - 5 * 60_000L, now, en))
        assertEquals("5 دقیقه پیش", relativeTime(now - 5 * 60_000L, now, fa))
        assertEquals("2 hr ago", relativeTime(now - 2 * 3_600_000L, now, en))
        assertEquals("2 ساعت پیش", relativeTime(now - 2 * 3_600_000L, now, fa))
        assertEquals("1 day ago", relativeTime(now - 86_400_000L, now, en))
        assertEquals("3 days ago", relativeTime(now - 3 * 86_400_000L, now, en))
        assertEquals("1 week ago", relativeTime(now - 7 * 86_400_000L, now, en))
        assertEquals("2 weeks ago", relativeTime(now - 14 * 86_400_000L, now, en))
        val old = now - 45 * 86_400_000L
        assertEquals(
            SimpleDateFormat("d MMM yyyy", Locale.US).format(Date(old)),
            relativeTime(old, now, en),
        )
        assertEquals("", relativeTime(0L, now, en))

        assertEquals("Good morning", greetingForHour(8, en))
        assertEquals("Good afternoon", greetingForHour(14, en))
        assertEquals("Good evening", greetingForHour(22, en))
        assertEquals("صبح بخیر", greetingForHour(8, fa))
        assertEquals("بعدازظهر بخیر", greetingForHour(14, fa))
        assertEquals("شب بخیر", greetingForHour(22, fa))
    }
}
