package com.bubu.agentworkspace.domain.model

/**
 * FIFO job queue (docs/04 §2.4). One row per queued ticket.
 * maxAttempts = 3 total attempts including the first try (KontenHub retries
 * 2x after the first failure; same thing, stated explicitly here).
 * Back-off between attempts: 1m, 5m, 15m.
 */
enum class JobStatus { QUEUED, RUNNING, FAILED, DONE }

data class JobQueueItem(
    val id: String,
    val ticketId: String,
    val attempts: Int = 0,
    val maxAttempts: Int = 3,
    val status: JobStatus = JobStatus.QUEUED,
    val nextRetryAtMillis: Long? = null,
    val lastError: String? = null, // short code only, never a key or message body
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
) {
    companion object {
        /** Back-off delay (millis) before attempt number [attempt] (1-based, after a failure). */
        fun backoffMillis(attempt: Int): Long = when (attempt) {
            1 -> 60_000L // 1m
            2 -> 300_000L // 5m
            else -> 900_000L // 15m
        }

        const val MAX_ATTEMPTS: Int = 3
    }

    val canRetry: Boolean get() = attempts < maxAttempts
    fun nextBackoffMillis(nowMillis: Long): Long =
        nowMillis + backoffMillis(attempts.coerceAtLeast(1))
}
