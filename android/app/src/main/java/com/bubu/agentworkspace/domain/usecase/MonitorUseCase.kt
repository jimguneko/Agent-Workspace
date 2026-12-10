package com.bubu.agentworkspace.domain.usecase

import com.bubu.agentworkspace.data.local.dao.AgentUsageDao
import com.bubu.agentworkspace.data.local.entity.AgentUsageEntity
import com.bubu.agentworkspace.domain.model.AgentUsage
import com.bubu.agentworkspace.domain.model.UsageRange
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Aggregates per-day Room rows into a range total (counts only). */
class MonitorUseCase(private val usageDao: AgentUsageDao) {

    suspend fun usageFor(agentId: String, range: UsageRange, today: LocalDate = LocalDate.now()): AgentUsage {
        val to = today.format(DAY)
        val from = today.minusDays((range.days - 1).toLong()).format(DAY)
        val rows = usageDao.usageRangeOnce(from, to)
            .filter { it.agentId == agentId }
        return aggregate(agentId, to, rows)
    }

    suspend fun usageForAll(range: UsageRange, today: LocalDate = LocalDate.now()): Map<String, AgentUsage> {
        val to = today.format(DAY)
        val from = today.minusDays((range.days - 1).toLong()).format(DAY)
        return usageDao.usageRangeOnce(from, to)
            .groupBy { it.agentId }
            .mapValues { (agentId, rows) -> aggregate(agentId, to, rows) }
    }

    companion object {
        val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        fun todayString(today: LocalDate = LocalDate.now()): String = today.format(DAY)

        fun aggregate(agentId: String, day: String, rows: List<AgentUsageEntity>): AgentUsage =
            AgentUsage(
                agentId = agentId, day = day,
                messagesSent = rows.sumOf { it.messagesSent },
                messagesReceived = rows.sumOf { it.messagesReceived },
                tokensIn = rows.sumOf { it.tokensIn },
                tokensOut = rows.sumOf { it.tokensOut },
                apiCalls = rows.sumOf { it.apiCalls },
                errors = rows.sumOf { it.errors },
                totalResponseMillis = rows.sumOf { it.totalResponseMillis },
                lastActiveAtMillis = rows.mapNotNull { it.lastActiveAtMillis }.maxOrNull(),
            )
    }
}
