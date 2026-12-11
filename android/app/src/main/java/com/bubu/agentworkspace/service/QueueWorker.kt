package com.bubu.agentworkspace.service

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.bubu.agentworkspace.data.local.dao.AuditLogDao
import com.bubu.agentworkspace.data.local.dao.JobQueueDao
import com.bubu.agentworkspace.data.local.dao.TicketDao
import com.bubu.agentworkspace.data.local.entity.AuditLogEntity
import com.bubu.agentworkspace.data.local.entity.JobQueueEntity
import com.bubu.agentworkspace.domain.model.JobQueueItem
import com.bubu.agentworkspace.domain.model.JobStatus
import com.bubu.agentworkspace.domain.model.TicketState
import com.bubu.agentworkspace.domain.usecase.AuditLogger
import com.bubu.agentworkspace.domain.usecase.TicketQueueUseCase
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * FIFO queue worker, Solo side (docs/04 §2.4).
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
    private val auditLogDao: AuditLogDao,
    private val jobRunner: JobRunner,
    private val auditLogger: AuditLogger,
    private val queueUseCase: TicketQueueUseCase = TicketQueueUseCase(),
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val now = System.currentTimeMillis()
        jobQueueDao.requeueStaleRunning(now - 5 * 60 * 1000L, now)
        val jobEntity = jobQueueDao.nextDue(now) ?: return Result.success()
        val job = jobEntity.toItem()
        jobQueueDao.update(job.copy(status = JobStatus.RUNNING, updatedAtMillis = now).toEntity())
        val error = jobRunner.run(job.ticketId)
        if (error == null) {
            jobQueueDao.update(job.copy(status = JobStatus.DONE, updatedAtMillis = System.currentTimeMillis()).toEntity())
            // Drain any remaining due FIFO items sequentially
            if (jobQueueDao.nextDue(System.currentTimeMillis()) != null) {
                enqueueNow(applicationContext)
            }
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
                val delayMs = (outcome.nextRetryAtMillis - System.currentTimeMillis()).coerceAtLeast(5_000L)
                enqueueDelayed(applicationContext, delayMs)
            }
            is TicketQueueUseCase.AttemptResult.Exhausted -> {
                val failedAt = System.currentTimeMillis()
                jobQueueDao.update(outcome.job.copy(status = JobStatus.FAILED, updatedAtMillis = failedAt).toEntity())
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
                                updatedAtMillis = failedAt,
                            ),
                        )
                        auditLogDao.insert(
                            AuditLogEntity(
                                id = UUID.randomUUID().toString(),
                                action = "ticket.blocked",
                                actorId = ticket.assigneeId ?: "QueueWorker",
                                targetId = ticket.id,
                                targetType = "ticket",
                                detail = "Tiket '${ticket.title.take(50)}' dipindah ke BLOCKED setelah 3x gagal ($error)",
                                createdAtMillis = failedAt,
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

    companion object {
        private const val UNIQUE_WORK_NAME = "agent_workspace_fifo_queue"

        fun enqueueNow(context: Context) {
            val request = OneTimeWorkRequestBuilder<QueueWorker>().build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request,
            )
        }

        fun enqueueDelayed(context: Context, delayMillis: Long) {
            val request = OneTimeWorkRequestBuilder<QueueWorker>()
                .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "$UNIQUE_WORK_NAME-retry",
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }
    }
}
