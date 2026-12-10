package com.bubu.agentworkspace.data.local

import com.bubu.agentworkspace.ai.adapter.AgentUsageDelta
import com.bubu.agentworkspace.ai.adapter.UsageRecorder
import com.bubu.agentworkspace.data.local.dao.AgentUsageDao
import com.bubu.agentworkspace.data.local.entity.AgentUsageEntity
import com.bubu.agentworkspace.domain.usecase.MonitorUseCase

/** Room-backed UsageRecorder: adds counts to today's row. Counts only. */
class RoomUsageRecorder(private val usageDao: AgentUsageDao) : UsageRecorder {
    override suspend fun record(agentId: String, delta: AgentUsageDelta) {
        val today = MonitorUseCase.todayString()
        usageDao.addDelta(
            agentId, today,
            AgentUsageEntity(
                agentId = agentId, day = today,
                messagesSent = delta.messagesSent,
                messagesReceived = delta.messagesReceived,
                tokensIn = delta.tokensIn, tokensOut = delta.tokensOut,
                apiCalls = delta.apiCalls, errors = delta.errors,
                totalResponseMillis = delta.responseMillis,
                lastActiveAtMillis = System.currentTimeMillis(),
            ),
        )
    }
}
