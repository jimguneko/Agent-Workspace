package com.bubu.agentworkspace.domain.model

/**
 * Ticket state machine (core spec, unchanged by the KontenHub merge).
 *
 *   open -> claimed -> in_progress -> blocked -> review -> done -> stamped
 *
 * KontenHub mapping (docs/04 §2.1): Draft = open, Pending Approval = review,
 * Queued = review/in_progress + isQueued=true (a FLAG, not a state),
 * Posted = done. No new top-level state was added.
 */
enum class TicketState {
    OPEN, CLAIMED, IN_PROGRESS, BLOCKED, REVIEW, DONE, STAMPED;

    companion object {
        /** The only legal transitions. Everything else is rejected + audited. */
        val ALLOWED: Map<TicketState, Set<TicketState>> = mapOf(
            OPEN to setOf(CLAIMED, BLOCKED),
            CLAIMED to setOf(IN_PROGRESS, BLOCKED, OPEN),
            IN_PROGRESS to setOf(BLOCKED, REVIEW, OPEN),
            BLOCKED to setOf(CLAIMED, IN_PROGRESS, OPEN),
            REVIEW to setOf(DONE, IN_PROGRESS, BLOCKED),
            DONE to setOf(STAMPED, REVIEW),
            STAMPED to emptySet(), // immutable
        )

        fun canTransition(from: TicketState, to: TicketState): Boolean =
            ALLOWED[from]?.contains(to) == true
    }
}

data class Ticket(
    val id: String,
    val roomId: String,
    val title: String,
    val description: String = "",
    val state: TicketState = TicketState.OPEN,
    val assigneeId: String? = null, // agent or human id
    val assigneeType: String? = null, // "agent" | "human"
    val createdById: String,
    /** KontenHub "Queued": approved work waiting for the FIFO worker. Flag only. */
    val isQueued: Boolean = false,
    val queuedAtMillis: Long? = null,
    /** Set when the ticket first reaches DONE (v1.2: avg open→done stats). Null until then. */
    val completedAtMillis: Long? = null,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
) {
    fun canTransitionTo(to: TicketState): Boolean = TicketState.canTransition(state, to)
}

/**
 * Approval delegation (docs/04 §2.2–2.3).
 *
 * 4-eyes rule: when [canSelfApprove] is false, an approver may only approve
 * tickets assigned to *another* agent/human. When true, self-approval is
 * allowed only if the room does not require approval, or an Admin explicitly
 * enabled self-approve for that room. Default is the strict rule.
 * There is no hidden owner bypass; the room Owner cannot be deactivated
 * by an agent (anti-lockout).
 */
data class ApprovalPolicy(
    val roomRequiresApproval: Boolean = true,
    val roomAllowsSelfApprove: Boolean = false,
    val approverCanSelfApprove: Boolean = false,
)

fun canApprove(
    ticket: Ticket,
    approverId: String,
    policy: ApprovalPolicy,
): Boolean {
    val isSelf = ticket.assigneeId == approverId
    if (!isSelf) return true
    if (!policy.approverCanSelfApprove) return false
    return !policy.roomRequiresApproval || policy.roomAllowsSelfApprove
}

/** KontenHub workflow labels (docs/04 §2.1) mapped onto the ticket machine.
 *  Queued is a FLAG, never a state: REVIEW+queued = "Pending Approval · Queued",
 *  IN_PROGRESS+queued = "In progress · Queued". */
fun TicketState.workflowLabel(isQueued: Boolean = false): String = when (this) {
    TicketState.OPEN -> "Draft"
    TicketState.CLAIMED -> "Claimed"
    TicketState.IN_PROGRESS -> if (isQueued) "In progress · Queued" else "In progress"
    TicketState.BLOCKED -> "Blocked"
    TicketState.REVIEW -> if (isQueued) "Pending Approval · Queued" else "Pending Approval"
    TicketState.DONE -> "Posted"
    TicketState.STAMPED -> "Stamped"
}

data class TicketApprover(
    val ticketId: String,
    val approverId: String,
    val grantedById: String,
    val grantedAtMillis: Long,
)

data class RoomApprover(
    val roomId: String,
    val userOrAgentId: String,
    val scope: String = "ticket", // "ticket" | "broadcast" | "all"
    val grantedById: String,
    val grantedAtMillis: Long,
)
