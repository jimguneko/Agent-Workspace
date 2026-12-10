package com.bubu.agentworkspace.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.bubu.agentworkspace.data.local.dao.JobQueueDao
import com.bubu.agentworkspace.data.local.dao.TicketDao
import com.bubu.agentworkspace.data.local.entity.JobQueueEntity
import androidx.hilt.work.HiltWorker
import com.bubu.agentworkspace.domain.model.JobStatus
import com.bubu.agentworkspace.domain.model.TicketState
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
 */
fun interface JobRunner {
    /** Runs the ticket's adapter job. Returns null on success, an error code on failure. */
    suspend fun run(ticketId: String): String?
}

/** Built by Hilt's WorkerFactory (see AgentWorkspaceApp) — DAOs are injected, not constructed here. */
@HiltWorker
class QueueWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val jobQueueDao: JobQueueDao,
    private val ticketDao: TicketDao,
    private val jobRunner: JobRunner,
    private val queueUseCase: TicketQueueUseCase = TicketQueueUseCase(),
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val now = System.currentTimeMillis()
        // Startup recovery: stale RUNNING jobs (older than 5 min) re-queued once.
        jobQueueDao.requeueStaleRunning(now - 5 * 60 * 1000L, now)
        val job = jobQueueDao.nextDue(now) ?: return Result.success()
        jobQueueDao.update(job.copy(status = JobStatus.RUNNING.name, updatedAtMillis = now))
        val error = jobRunner.run(job.ticketId)
        if (error == null) {
            jobQueueDao.update(job.copy(status = JobStatus.DONE.name, updatedAtMillis = System.currentTimeMillis()))
            return Result.success()
        }
        val outcome = queueUseCase.onAttemptFailed(
            job.copy(status = JobStatus.FAILED.name),
            error,
            System.currentTimeMillis(),
        )
        when (outcome) {
            is TicketQueueUseCase.AttemptResult.Retry -> {
                jobQueueDao.update(
                    JobQueueEntity(
                        id = outcome.job.id, ticketId = outcome.job.ticketId,
                        attempts = outcome.job.attempts, maxAttempts = outcome.job.maxAttempts,
                        status = JobStatus.QUEUED.name, nextRetryAtMillis = outcome.nextRetryAtMillis,
                        lastError = outcome.job.lastError,
                        createdAtMillis = outcome.job.createdAtMillis,
                        updatedAtMillis = System.currentTimeMillis(),
                    ),
                )
            }
            is TicketQueueUseCase.AttemptResult.Exhausted -> {
                jobQueueDao.update(outcome.job.copy(status = JobStatus.FAILED.name, updatedAtMillis = System.currentTimeMillis()))
                // Failed-after-retries -> ticket BLOCKED + audit + WS (docs/04 §2.4).
                // The audit/WS emit is done by the caller (OrchestratorService
                // integration, docs/05 TODO); here we apply the state change
                // through the guarded transition only.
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
                    }
                }
            }
            is TicketQueueUseCase.AttemptResult.Succeeded -> {
                jobQueueDao.update(job.copy(status = JobStatus.DONE.name, updatedAtMillis = System.currentTimeMillis()))
            }
        }
        return Result.success()
    }
}
