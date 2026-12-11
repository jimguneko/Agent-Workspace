package com.bubu.agentworkspace.domain.usecase

import com.bubu.agentworkspace.domain.model.ApprovalPolicy
import com.bubu.agentworkspace.domain.model.JobQueueItem
import com.bubu.agentworkspace.domain.model.JobStatus
import com.bubu.agentworkspace.domain.model.Ticket
import com.bubu.agentworkspace.domain.model.TicketState
import com.bubu.agentworkspace.domain.model.canApprove
import javax.inject.Inject

/**
 * Ticket queue + approval logic, Solo side (docs/04 §2).
 * Pure logic — the Room DAO calls and the FIFO worker live in
 * QueueWorker / the backend queue_worker; this class is the single
 * place the guard lives so UI, worker and server cannot diverge.
 *
 * Rules enforced here:
 * 1. State transitions use TicketState.ALLOWED only (no bypass, incl. Task Board drag).
 * 2. Queueing requires state REVIEW or IN_PROGRESS and, when the room
 *    requires approval, an approval (or a delegated approver) — see canQueue.
 * 3. 4-eyes: see canApprove in Ticket.kt.
 * 4. Retry: max 3 attempts, back-off 1m/5m/15m. After the last failure the
 *    ticket goes to BLOCKED (caller performs the transition + audit +
 *    WebSocket ticket.blocked; this function only computes the outcome).
 */
class TicketQueueUseCase @Inject constructor() {

    sealed interface QueueResult {
        data class Queued(val ticket: Ticket, val job: JobQueueItem) : QueueResult
        data class Rejected(val reason: String) : QueueResult
    }

    fun canQueue(
        ticket: Ticket,
        policy: ApprovalPolicy,
        isApproved: Boolean,
        isDelegatedApprover: Boolean,
        nowMillis: Long,
    ): QueueResult {
        if (ticket.state != TicketState.REVIEW && ticket.state != TicketState.IN_PROGRESS) {
            return QueueResult.Rejected("Only REVIEW or IN_PROGRESS tickets can be queued (state=${ticket.state})")
        }
        if (ticket.isQueued) return QueueResult.Rejected("Ticket is already queued")
        if (policy.roomRequiresApproval && !isApproved && !isDelegatedApprover) {
            return QueueResult.Rejected("Ticket needs approval before queueing")
        }
        val queued = ticket.copy(isQueued = true, queuedAtMillis = nowMillis, updatedAtMillis = nowMillis)
        val job = JobQueueItem(
            id = "job-${ticket.id}-$nowMillis",
            ticketId = ticket.id,
            createdAtMillis = nowMillis,
            updatedAtMillis = nowMillis,
        )
        return QueueResult.Queued(queued, job)
    }

    sealed interface AttemptResult {
        /** Job finished — ticket may move to DONE via the normal transition. */
        data class Succeeded(val job: JobQueueItem) : AttemptResult
        /** Schedule another attempt with back-off. */
        data class Retry(val job: JobQueueItem, val nextRetryAtMillis: Long) : AttemptResult
        /** No attempts left — caller must move ticket to BLOCKED + audit + WS. */
        data class Exhausted(val job: JobQueueItem) : AttemptResult
    }

    fun onAttemptFailed(job: JobQueueItem, errorCode: String, nowMillis: Long): AttemptResult {
        val failed = job.copy(
            attempts = job.attempts + 1,
            status = JobStatus.FAILED,
            lastError = errorCode.take(120),
            updatedAtMillis = nowMillis,
        )
        return if (failed.canRetry) {
            val next = failed.nextBackoffMillis(nowMillis)
            AttemptResult.Retry(failed.copy(status = JobStatus.QUEUED, nextRetryAtMillis = next), next)
        } else {
            AttemptResult.Exhausted(failed)
        }
    }

    fun onAttemptSucceeded(job: JobQueueItem, nowMillis: Long): AttemptResult =
        AttemptResult.Succeeded(job.copy(status = JobStatus.DONE, updatedAtMillis = nowMillis))

    /** Approval check for the review -> done transition (4-eyes). */
    fun canApproveTransition(ticket: Ticket, approverId: String, policy: ApprovalPolicy): Boolean =
        ticket.state == TicketState.REVIEW && canApprove(ticket, approverId, policy)

    /** Owner anti-lockout: an agent may never deactivate the room Owner. */
    fun canDeactivate(requesterIsAgent: Boolean, targetIsRoomOwner: Boolean): Boolean =
        !(requesterIsAgent && targetIsRoomOwner)
}
