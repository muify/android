package com.muify.app.debug

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DiagnosticsLogFileTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `appendDebugLog rotates the active file at the cap and keeps one backup`() {
        val log = File(tempFolder.root, "muify-debug.log")
        appendDebugLog(log, "a".repeat(100), maxBytes = 100)
        appendDebugLog(log, "b".repeat(40), maxBytes = 100)

        val backup = File(tempFolder.root, "muify-debug.log.1")
        assertEquals("a".repeat(100), backup.readText())
        assertEquals("b".repeat(40), log.readText())
        assertFalse("only one rotated file is kept", File(tempFolder.root, "muify-debug.log.2").exists())
    }

    @Test
    fun `appendDebugLog creates the directory and appends without rotating below the cap`() {
        val log = File(tempFolder.root, "nested/dir/muify-debug.log")
        appendDebugLog(log, "line one\n", maxBytes = 1024)
        appendDebugLog(log, "line two\n", maxBytes = 1024)

        assertTrue(log.isFile)
        assertEquals("line one\nline two\n", log.readText())
        assertFalse(File(log.parentFile, "muify-debug.log.1").exists())
    }
}
