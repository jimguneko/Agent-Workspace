package com.bubu.agentworkspace.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.bubu.agentworkspace.data.local.dao.JobQueueDao
import com.bubu.agentworkspace.data.local.dao.TicketDao
import com.bubu.agentworkspace.data.local.entity.JobQueueEntity
import androidx.hilt.work.HiltWorker
import com.bubu.agentworkspace.domain.model.JobQueueItem
import com.bubu.agentworkspace.domain.model.JobStatus
import com.bubu.agentworkspace.domain.model.TicketState
import com.bubu.agentworkspace.domain.usecase.AuditLogger
import com.bubu.agentworkspace.domain.usecase.TicketQueueUseCase
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * FIFO queue worker, Solo side (docs/04 §2.4).
 *
 * Runs inside the foreground OrchestratorService's WorkManager chain in the
 * full app — it deliberately does NOT touch OrchestratorService itself
 * (owned by the parallel Broadcast build). The [JobRunner] seam is how
 * the real adapter call is plugged in without this file depending on it.
 *
 * Flow per run: startup recovery (re-queue stale RUNNING once) -> take the
 * oldest due QUEUED job -> mark RUNNING -> run -> on success mark DONE
 * (ticket moves to DONE via the normal transition, by the caller) ->
 * on failure apply TicketQueueUseCase.onAttemptFailed: retry with
 * back-off, or EXHAUSTED -> ticket to BLOCKED + audit + WS ticket.blocked.
 *
 * NOTE (11 Des 2026, run 5): Room stores status as String
 * ([JobQueueEntity.status]), the domain model as [JobStatus] enum
 * ([JobQueueItem.status]). Convert at the DAO boundary — never pass an
 * Entity to [TicketQueueUseCase] or a String where a JobStatus is expected.
 */
fun interface JobRunner {
    /** Runs the ticket's adapter job. Returns null on success, an error code on failure. */
    suspend fun run(ticketId: String): String?
}

internal fun JobQueueEntity.toItem(): JobQueueItem = JobQueueItem(
    id = id,
    ticketId = ticketId,
    attempts = attempts,
    maxAttempts = maxAttempts,
    status = runCatching { JobStatus.valueOf(status) }.getOrDefault(JobStatus.QUEUED),
    nextRetryAtMillis = nextRetryAtMillis,
    lastError = lastError,
    createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis,
)

internal fun JobQueueItem.toEntity(): JobQueueEntity = JobQueueEntity(
    id = id,
    ticketId = ticketId,
    attempts = attempts,
    maxAttempts = maxAttempts,
    status = status.name,
    nextRetryAtMillis = nextRetryAtMillis,
    lastError = lastError,
    createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis,
)

/** Built by Hilt's WorkerFactory (see AgentWorkspaceApp) — DAOs are injected, not constructed here. */
@HiltWorker
class QueueWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val jobQueueDao: JobQueueDao,
    private val ticketDao: TicketDao,
    private val jobRunner: JobRunner,
    private val auditLogger: AuditLogger,
    private val queueUseCase: TicketQueueUseCase = TicketQueueUseCase(),
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val now = System.currentTimeMillis()
        // Startup recovery: stale RUNNING jobs (older than 5 min) re-queued once.
        jobQueueDao.requeueStaleRunning(now - 5 * 60 * 1000L, now)
        val jobEntity = jobQueueDao.nextDue(now) ?: return Result.success()
        val job = jobEntity.toItem()
        jobQueueDao.update(job.copy(status = JobStatus.RUNNING, updatedAtMillis = now).toEntity())
        val error = jobRunner.run(job.ticketId)
        if (error == null) {
            jobQueueDao.update(job.copy(status = JobStatus.DONE, updatedAtMillis = System.currentTimeMillis()).toEntity())
            return Result.success()
        }
        val outcome = queueUseCase.onAttemptFailed(
            job,
            error,
            System.currentTimeMillis(),
        )
        when (outcome) {
            is TicketQueueUseCase.AttemptResult.Retry -> {
                jobQueueDao.update(outcome.job.toEntity())
            }
            is TicketQueueUseCase.AttemptResult.Exhausted -> {
                jobQueueDao.update(outcome.job.copy(status = JobStatus.FAILED, updatedAtMillis = System.currentTimeMillis()).toEntity())
                auditLogger.log(
                    "ticket.queue_exhausted", "worker", job.ticketId, "ticket",
                    "attempts=${outcome.job.attempts} last_error=${outcome.job.lastError ?: ""}",
                )
                // Failed-after-retries -> ticket BLOCKED + audit + WS (docs/04 §2.4).
                // The audit row above is the Solo record; the WS emit is done
                // by the caller (OrchestratorService integration, docs/05 TODO).
                // Here we apply the state change through the guarded transition only.
                ticketDao.byId(job.ticketId)?.let { ticket ->
                    val from = runCatching { TicketState.valueOf(ticket.state) }.getOrNull()
                    if (from != null && TicketState.canTransition(from, TicketState.BLOCKED)) {
                        ticketDao.update(
                            ticket.copy(
                                state = TicketState.BLOCKED.name,
                                isQueued = false,
                                updatedAtMillis = System.currentTimeMillis(),
                            ),
                        )
                        auditLogger.log("ticket.transition", "worker", ticket.id, "ticket", "$from->BLOCKED")
                    }
                }
            }
            is TicketQueueUseCase.AttemptResult.Succeeded -> {
                jobQueueDao.update(job.copy(status = JobStatus.DONE, updatedAtMillis = System.currentTimeMillis()).toEntity())
            }
        }
        return Result.success()
    }
}
