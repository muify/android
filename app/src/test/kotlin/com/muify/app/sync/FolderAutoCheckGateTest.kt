package com.muify.app.sync

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderAutoCheckGateTest {
    @Test
    fun allowsFirstAttemptAndEnforcesCooldown() {
        var now = 100_000L
        val gate = FolderAutoCheckGate(cooldownMs = 2_500L) { now }
        assertTrue(gate.tryAcquire(hasFolders = true, alreadyRunning = false))
        now += 2_499L
        assertFalse(gate.tryAcquire(hasFolders = true, alreadyRunning = false))
        now += 1L
        assertTrue(gate.tryAcquire(hasFolders = true, alreadyRunning = false))
    }

    @Test
    fun skippedAttemptsDoNotConsumeCooldown() {
        var now = 100_000L
        val gate = FolderAutoCheckGate(cooldownMs = 2_500L) { now }
        assertFalse(gate.tryAcquire(hasFolders = false, alreadyRunning = false))
        assertFalse(gate.tryAcquire(hasFolders = true, alreadyRunning = true))
        assertTrue(gate.tryAcquire(hasFolders = true, alreadyRunning = false))
        now += 1_000L
        assertFalse(gate.tryAcquire(hasFolders = true, alreadyRunning = false))
    }
}
