package com.bubu.agentworkspace.domain.model

/**
 * Agent Detail & Performance Recap (docs/04 §5).
 * Aggregates only — no message content, no tokens, no secrets.
 * The Bearer token itself is NEVER stored in this model: it is shown once
 * at creation (Remote only) and only its hash lives server-side.
 */
data class AgentDetail(
    val agent: Agent,
    val isOnline: Boolean, // last seen < 5 min (docs/04 §5)
    val assignedChannels: List<OfficeChannel>,
    val ticketsByState: Map<TicketState, Int>,
    val ticketsCompleted: Int,
    val ticketsInReview: Int,
    val ticketsBlocked: Int,
    val avgResponseMillis: Long?,
    val avgOpenToDoneMillis: Long?,
    val usageToday: AgentUsageSummary?,
    val usage7d: AgentUsageSummary?,
    val recentActivity: List<String>, // last 10 audit entries for this agent
    val hasServerToken: Boolean, // a token exists (revocable); value never exposed
    val webhookUrl: String? = null, // https only; secret never returned
    val canSelfApprove: Boolean = false,
)

data class AgentUsageSummary(
    val messagesSent: Long,
    val messagesReceived: Long,
    val tokensIn: Long,
    val tokensOut: Long,
    val apiCalls: Long,
    val errors: Long,
) {
    val totalTokens: Long get() = tokensIn + tokensOut
}
