package com.muify.app.cloud

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Foreground-only adaptive poller for cloud track status updates.
 *
 * Runs [check] on a schedule of [delaysMs] (each delay measured after the previous check) and
 * then repeats [REPEAT_DELAY_MS] while the app is foregrounded and work is pending. Backgrounding
 * or an empty pending set cancels the loop immediately (no timers, no network). Calling [update]
 * while the loop is already active with neither [immediate] nor [resetSchedule] is a no-op.
 */
class CloudTrackPoller(
    private val scope: CoroutineScope,
    private val delaysMs: LongArray = DEFAULT_DELAYS_MS,
    private val check: suspend () -> Unit,
) {
    private val lock = Any()
    private var job: Job? = null

    /**
     * Starts, keeps, restarts or stops the polling loop.
     *
     * @param isForeground whether the app is currently in the foreground.
     * @param hasPending whether any cloud status is still pending.
     * @param immediate when starting the loop, run [check] right away before the first delay.
     * @param resetSchedule restart the delay sequence from the first delay even if active.
     */
    fun update(
        isForeground: Boolean,
        hasPending: Boolean,
        immediate: Boolean = false,
        resetSchedule: Boolean = false,
    ) {
        synchronized(lock) {
            if (!isForeground || !hasPending) {
                job?.cancel()
                job = null
                return
            }
            val active = job?.isActive == true
            if (active && !resetSchedule) return
            if (active) {
                job?.cancel()
                job = null
            }
            job = scope.launch {
                if (immediate) runCheck()
                for (delayMs in delaysMs) {
                    delay(delayMs)
                    runCheck()
                }
                while (true) {
                    delay(REPEAT_DELAY_MS)
                    runCheck()
                }
            }
        }
    }

    /** Cancels any active loop; a later [update] with pending foreground work starts it again. */
    fun cancel() {
        synchronized(lock) {
            job?.cancel()
            job = null
        }
    }

    private suspend fun runCheck() {
        try {
            check()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            // Transient failures keep the schedule; the next tick retries.
        }
    }

    companion object {
        val DEFAULT_DELAYS_MS = longArrayOf(15_000L, 30_000L, 60_000L, 120_000L, 300_000L)
        const val REPEAT_DELAY_MS = 300_000L
    }
}
