package com.muify.app.sync

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class FolderContentHasherTest {
    @Test
    fun matchesKnownSha256Vectors() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            FolderContentHasher.sha256Hex(byteArrayOf()),
        )
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            FolderContentHasher.sha256Hex("abc"),
        )
    }

    @Test
    fun streamingHashMatchesByteArrayHashAcrossChunks() {
        val payload = ByteArray(200_000) { (it % 251).toByte() }
        var chunks = 0
        val streamed = FolderContentHasher.sha256Hex(ByteArrayInputStream(payload)) { chunks += 1 }
        assertEquals(FolderContentHasher.sha256Hex(payload), streamed)
        assertTrue("expected multiple 64 KiB chunks, got $chunks", chunks >= 3)
    }

    @Test
    fun copyAndHashCopiesAllBytesInOnePass() {
        val payload = ByteArray(150_000) { ((it * 31) % 256).toByte() }
        val output = ByteArrayOutputStream()
        var chunks = 0
        val hash = FolderContentHasher.copyAndHash(ByteArrayInputStream(payload), output) { chunks += 1 }
        assertArrayEquals(payload, output.toByteArray())
        assertEquals(FolderContentHasher.sha256Hex(payload), hash)
        assertTrue(chunks >= 2)
    }
}
