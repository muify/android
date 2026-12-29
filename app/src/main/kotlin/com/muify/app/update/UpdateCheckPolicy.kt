package com.muify.app.update

/**
 * Pure throttling rules for automatic update checks.
 *
 * Successful checks are throttled to [intervalMs]; failed automatic attempts are retried after
 * [retryIntervalMs] instead of waiting a full day or hammering GitHub on every app resume.
 */
object UpdateCheckPolicy {
    const val FAILURE_RETRY_INTERVAL_MS: Long = 30L * 60L * 1000L

    fun isAutomaticCheckDue(
        now: Long,
        lastSuccessAt: Long,
        lastAttemptAt: Long,
        intervalMs: Long,
        retryIntervalMs: Long = FAILURE_RETRY_INTERVAL_MS,
    ): Boolean {
        if (lastSuccessAt > 0L) {
            val sinceSuccess = now - lastSuccessAt
            if (sinceSuccess >= 0L && sinceSuccess < intervalMs) return false
        }
        if (lastAttemptAt > 0L) {
            val sinceAttempt = now - lastAttemptAt
            if (sinceAttempt >= 0L && sinceAttempt < retryIntervalMs) return false
        }
        return true
    }
}
