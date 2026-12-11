package com.bubu.agentworkspace.domain.model

/**
 * Usage counters (doc 03 §2). Counts only — never message text,
 * never prompt/completion text, never API keys.
 */
data class AgentUsage(
    val agentId: String,
    /** Local date as yyyy-MM-dd in the device timezone. */
    val day: String,
    val messagesSent: Long = 0,
    val messagesReceived: Long = 0,
    val tokensIn: Long = 0,
    val tokensOut: Long = 0,
    val apiCalls: Long = 0,
    val errors: Long = 0,
    /** Sum of adapter round-trip times, for computing the average. */
    val totalResponseMillis: Long = 0,
    val lastActiveAtMillis: Long? = null,
) {
    val totalTokens: Long get() = tokensIn + tokensOut
    val avgResponseMillis: Long get() = if (apiCalls > 0) totalResponseMillis / apiCalls else 0
    val errorRate: Float get() = if (apiCalls > 0) errors.toFloat() / apiCalls else 0f
}

enum class UsageRange(val days: Int) { TODAY(1), LAST_7_DAYS(7), LAST_30_DAYS(30) }

data class MonitorSummary(
    val agentId: String,
    val agentName: String,
    val provider: Provider,
    val status: AgentStatus,
    val usage: AgentUsage, // aggregated over the selected range
    val quotaLimit: Long?,
    val quotaUsed: Long,
    val quotaResetsAtMillis: Long?,
    /** v1.2 item 7: tickets completed by this agent (all time, DONE/STAMPED). */
    val ticketsCompleted: Int = 0,
    /** v1.2 item 7: avg open→done in millis. Null = no completed ticket with a timestamp ("—"). */
    val avgOpenToDoneMillis: Long? = null,
)

data class RoomMonitor(
    val roomId: String,
    val range: UsageRange,
    val agents: List<MonitorSummary>,
) {
    val totalTokens: Long get() = agents.sumOf { it.usage.totalTokens }
    val totalMessages: Long get() = agents.sumOf { it.usage.messagesSent + it.usage.messagesReceived }
    val totalErrors: Long get() = agents.sumOf { it.usage.errors }
}
