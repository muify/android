package com.muify.app.cloud

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CloudTrackPollerTest {
    @Test
    fun `runs checks at each delay then repeats the last delay`() = runTest {
        val checkTimes = ArrayList<Long>()
        val poller = CloudTrackPoller(this) { checkTimes += testScheduler.currentTime }
        poller.update(isForeground = true, hasPending = true)
        runCurrent()
        assertTrue("no immediate check without immediate flag", checkTimes.isEmpty())

        val expected = listOf(15_000L, 45_000L, 105_000L, 225_000L, 525_000L, 825_000L, 1_125_000L)
        var now = 0L
        for ((index, target) in expected.withIndex()) {
            advanceTimeBy(target - now)
            now = target
            runCurrent()
            assertEquals("check count at +${target}ms", index + 1, checkTimes.size)
            assertEquals("check time", target, checkTimes.last())
        }
        poller.cancel()
    }

    @Test
    fun `immediate check runs at t0 then continues on the delay schedule`() = runTest {
        val checkTimes = ArrayList<Long>()
        val poller = CloudTrackPoller(this) { checkTimes += testScheduler.currentTime }
        poller.update(isForeground = true, hasPending = true, immediate = true)
        runCurrent()
        assertEquals(listOf(0L), checkTimes)

        advanceTimeBy(15_000)
        runCurrent()
        assertEquals(listOf(0L, 15_000L), checkTimes)

        advanceTimeBy(30_000)
        runCurrent()
        assertEquals(listOf(0L, 15_000L, 45_000L), checkTimes)

        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(listOf(0L, 15_000L, 45_000L, 105_000L), checkTimes)
        poller.cancel()
    }

    @Test
    fun `background cancels timers and foreground again starts a fresh schedule`() = runTest {
        var checks = 0
        val poller = CloudTrackPoller(this) { checks++ }
        poller.update(isForeground = true, hasPending = true)
        advanceTimeBy(15_000)
        runCurrent()
        assertEquals(1, checks)

        poller.update(isForeground = false, hasPending = true)
        advanceTimeBy(600_000)
        runCurrent()
        assertEquals("background must not check", 1, checks)

        poller.update(isForeground = true, hasPending = true)
        advanceTimeBy(14_999)
        runCurrent()
        assertEquals("no check before the first delay", 1, checks)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(2, checks)
        poller.cancel()
    }

    @Test
    fun `no pending or no foreground means no checks`() = runTest {
        var checks = 0
        val poller = CloudTrackPoller(this) { checks++ }
        poller.update(isForeground = true, hasPending = false)
        poller.update(isForeground = false, hasPending = true)
        advanceTimeBy(600_000)
        runCurrent()
        assertEquals(0, checks)
        poller.cancel()
    }

    @Test
    fun `update while active without flags is a no-op and resetSchedule restarts the sequence`() = runTest {
        val checkTimes = ArrayList<Long>()
        val poller = CloudTrackPoller(this) { checkTimes += testScheduler.currentTime }
        poller.update(isForeground = true, hasPending = true)
        advanceTimeBy(15_000)
        runCurrent()
        assertEquals(listOf(15_000L), checkTimes)

        // Mid-way through the 30s delay: a plain update must not change the schedule.
        advanceTimeBy(10_000)
        poller.update(isForeground = true, hasPending = true)
        advanceTimeBy(20_000)
        runCurrent()
        assertEquals(listOf(15_000L, 45_000L), checkTimes)

        // resetSchedule restarts at 15s from now (45s -> check at 60s).
        poller.update(isForeground = true, hasPending = true, resetSchedule = true)
        advanceTimeBy(14_999)
        runCurrent()
        assertEquals(2, checkTimes.size)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf(15_000L, 45_000L, 60_000L), checkTimes)

        // immediate + reset runs a check now, then the schedule from now.
        poller.update(isForeground = true, hasPending = true, immediate = true, resetSchedule = true)
        runCurrent()
        assertEquals(listOf(15_000L, 45_000L, 60_000L, 60_000L), checkTimes)
        advanceTimeBy(15_000)
        runCurrent()
        assertEquals(75_000L, checkTimes.last())
        poller.cancel()
    }

    @Test
    fun `throwing check keeps the loop alive for the next tick`() = runTest {
        var attempts = 0
        val poller = CloudTrackPoller(this) {
            attempts++
            if (attempts == 1) throw IllegalStateException("transient")
        }
        poller.update(isForeground = true, hasPending = true)
        advanceTimeBy(15_000)
        runCurrent()
        assertEquals(1, attempts)
        advanceTimeBy(30_000)
        runCurrent()
        assertEquals(2, attempts)
        poller.cancel()
    }
}
