package com.bubu.agentworkspace.domain.model

/**
 * Morning Briefing (docs/04 §3). Deterministic summary ONLY in MVP —
 * no LLM call, no invented numbers. The briefing is posted as a system
 * message (senderType = "system"), never attributed to a human.
 */
data class BriefingSchedule(
    val roomId: String,
    val enabled: Boolean = false,
    /** HH:mm in WIB (Asia/Jakarta). Default 08:00. */
    val timeWib: String = "08:00",
    val timezone: String = "Asia/Jakarta",
    val lastRunAtMillis: Long? = null,
)

data class BriefingData(
    val roomId: String,
    val generatedAtMillis: Long,
    val pendingByState: Map<TicketState, Int>,
    val oldestBlockedOrReview: List<Ticket>,
    val agentCounts: Map<AgentStatus, Int>,
    val agentNamesByStatus: Map<AgentStatus, List<String>>,
    val recentActivity: List<String>, // last 10 audit entries (24h), text only, no secrets
    val ticketsDoneYesterday: Int,
    val approvalsWaiting: Int,
    val oldestApprovalTicketId: String? = null,
) {
    /** Rendered deterministically; the renderer must not add numbers. */
    fun render(): String = buildString {
        appendLine("☀️ Morning Briefing")
        appendLine("Pending tasks:")
        TicketState.entries.forEach { state ->
            appendLine("- ${state.name}: ${pendingByState[state] ?: 0}")
        }
        if (oldestBlockedOrReview.isNotEmpty()) {
            appendLine("Oldest blocked / in review:")
            oldestBlockedOrReview.take(5).forEach { ticket ->
                appendLine("- [${ticket.state.name}] ${ticket.title}")
            }
        }
        appendLine("Agents:")
        AgentStatus.entries.forEach { status ->
            val count = agentCounts[status] ?: 0
            if (count > 0) appendLine("- ${status.name}: $count")
        }
        appendLine("Tickets done yesterday: $ticketsDoneYesterday")
        appendLine("Approvals waiting: $approvalsWaiting")
        if (recentActivity.isNotEmpty()) {
            appendLine("Recent activity:")
            recentActivity.take(10).forEach { appendLine("- $it") }
        }
    }
}
