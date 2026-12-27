package com.muify.app.telegram

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TelegramAutoSyncGateTest {
    @Test
    fun allowsFirstAttemptAndEnforcesCooldown() {
        var now = 200_000L
        val gate = TelegramAutoSyncGate(cooldownMs = 2_500L) { now }
        assertTrue(gate.tryAcquire(hasToken = true, alreadyRunning = false))
        now += 2_499L
        assertFalse(gate.tryAcquire(hasToken = true, alreadyRunning = false))
        now += 1L
        assertTrue(gate.tryAcquire(hasToken = true, alreadyRunning = false))
    }

    @Test
    fun skipsWithoutTokenOrWhileRunningWithoutConsumingCooldown() {
        var now = 200_000L
        val gate = TelegramAutoSyncGate(cooldownMs = 2_500L) { now }
        assertFalse(gate.tryAcquire(hasToken = false, alreadyRunning = false))
        assertFalse(gate.tryAcquire(hasToken = true, alreadyRunning = true))
        assertTrue(gate.tryAcquire(hasToken = true, alreadyRunning = false))
        now += 1_000L
        assertFalse(gate.tryAcquire(hasToken = true, alreadyRunning = false))
    }

    @Test
    fun resetAllowsImmediateAttempt() {
        var now = 500_000L
        val gate = TelegramAutoSyncGate(cooldownMs = 2_500L) { now }
        assertTrue(gate.tryAcquire(hasToken = true, alreadyRunning = false))
        assertFalse(gate.tryAcquire(hasToken = true, alreadyRunning = false))
        gate.reset()
        assertTrue(gate.tryAcquire(hasToken = true, alreadyRunning = false))
    }
}
