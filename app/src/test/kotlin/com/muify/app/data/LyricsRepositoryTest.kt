package com.muify.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsRepositoryTest {
    @Test
    fun `parses lrc timestamps metadata and multiple timestamps per line`() {
        val lrc = """
            [ar:Artist]
            [ti:Song]
            [00:12.50]First line
            [00:05.00][00:20.00]Repeated chorus
            [01:02.345]Later line
            [00:30.1]Tenths
        """.trimIndent()
        val lines = LyricsRepository.parseLrc(lrc)
        assertEquals(5, lines.size)
        assertEquals(LyricLine(5_000, "Repeated chorus"), lines[0])
        assertEquals(LyricLine(12_500, "First line"), lines[1])
        assertEquals(LyricLine(20_000, "Repeated chorus"), lines[2])
        assertEquals(LyricLine(30_100, "Tenths"), lines[3])
        assertEquals(LyricLine(62_345, "Later line"), lines[4])
    }

    @Test
    fun `keeps blank interlude lines but drops untimed lines`() {
        val lrc = """
            Untimed intro text
            [00:01.00]Hello
            [00:05.00]
            [00:09.00]World
        """.trimIndent()
        val lines = LyricsRepository.parseLrc(lrc)
        assertEquals(3, lines.size)
        assertEquals("", lines[1].text)
        assertEquals(5_000, lines[1].timeMs)
    }

    @Test
    fun `empty or plain text returns no synced lines`() {
        assertTrue(LyricsRepository.parseLrc("").isEmpty())
        assertTrue(LyricsRepository.parseLrc("Just lyrics\nwithout timestamps").isEmpty())
    }
}
