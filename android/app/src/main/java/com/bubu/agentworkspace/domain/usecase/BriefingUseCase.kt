package com.bubu.agentworkspace.domain.usecase

import com.bubu.agentworkspace.domain.model.AgentStatus
import com.bubu.agentworkspace.domain.model.BriefingData
import com.bubu.agentworkspace.domain.model.Ticket
import com.bubu.agentworkspace.domain.model.TicketState
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/**
 * Morning Briefing, Solo side (docs/04 §3). Deterministic summary only —
 * counts come from Room; nothing is invented and no LLM is called.
 * The briefing is posted as a system message by the caller.
 */
class BriefingUseCase @Inject constructor() {

    data class Inputs(
        val roomId: String,
        val tickets: List<Ticket>,
        val agentStatuses: Map<String, AgentStatus>, // agent id -> status
        val agentNames: Map<String, String>,
        val recentAuditLines: List<String>, // last 10 audit entries, 24h, text only
        val approvalsWaiting: Int,
        val oldestApprovalTicketId: String?,
        val nowMillis: Long = System.currentTimeMillis(),
    )

    fun build(inputs: Inputs): BriefingData {
        val pendingByState = TicketState.entries.associateWith { state ->
            inputs.tickets.count { it.state == state }
        }
        val oldest = inputs.tickets
            .filter { it.state == TicketState.BLOCKED || it.state == TicketState.REVIEW }
            .sortedBy { it.createdAtMillis }
            .take(5)
        val yesterdayStart = inputs.nowMillis - TimeUnit.DAYS.toMillis(1)
        val doneYesterday = inputs.tickets.count {
            it.state == TicketState.DONE && it.updatedAtMillis >= yesterdayStart
        }
        val counts = AgentStatus.entries.associateWith { status ->
            inputs.agentStatuses.values.count { it == status }
        }
        val namesByStatus = AgentStatus.entries.associateWith { status ->
            inputs.agentStatuses.filterValues { it == status }.keys
                .mapNotNull { inputs.agentNames[it] }
        }
        return BriefingData(
            roomId = inputs.roomId,
            generatedAtMillis = inputs.nowMillis,
            pendingByState = pendingByState,
            oldestBlockedOrReview = oldest,
            agentCounts = counts,
            agentNamesByStatus = namesByStatus,
            recentActivity = inputs.recentAuditLines.take(10),
            ticketsDoneYesterday = doneYesterday,
            approvalsWaiting = inputs.approvalsWaiting,
            oldestApprovalTicketId = inputs.oldestApprovalTicketId,
        )
    }
}
