package com.bubu.agentworkspace.service

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.bubu.agentworkspace.data.local.dao.AgentDao
import com.bubu.agentworkspace.data.local.dao.AuditLogDao
import com.bubu.agentworkspace.data.local.dao.BriefingScheduleDao
import com.bubu.agentworkspace.data.local.dao.MessageDao
import com.bubu.agentworkspace.data.local.dao.TicketDao
import com.bubu.agentworkspace.data.local.entity.AuditLogEntity
import com.bubu.agentworkspace.data.local.entity.MessageEntity
import com.bubu.agentworkspace.domain.model.AgentStatus
import com.bubu.agentworkspace.domain.model.Ticket
import com.bubu.agentworkspace.domain.model.TicketState
import com.bubu.agentworkspace.domain.usecase.BriefingUseCase
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first

/**
 * Morning Briefing, Solo side (docs/04 §3). Built by Hilt's WorkerFactory.
 */
@HiltWorker
class BriefingWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val scheduleDao: BriefingScheduleDao,
    private val ticketDao: TicketDao,
    private val messageDao: MessageDao,
    private val agentDao: AgentDao,
    private val auditLogDao: AuditLogDao,
    private val briefingUseCase: BriefingUseCase,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val roomId = inputData.getString(KEY_ROOM_ID) ?: return Result.failure()
        val force = inputData.getBoolean(KEY_FORCE_NOW, false)
        val schedule = scheduleDao.forRoom(roomId)
        if (!force) {
            if (schedule == null || !schedule.enabled) return Result.success()
            if (!shouldRunToday(schedule.timeWib, schedule.lastRunAtMillis ?: 0)) {
                return Result.success()
            }
        }
        val now = System.currentTimeMillis()
        val tickets = ticketDao.ticketsForRoom(roomId).first().map { it.toDomainTicket() }
        val agents = agentDao.allAgentsOnce()
        val agentStatuses = agents.associate {
            it.id to runCatching { AgentStatus.valueOf(it.status) }.getOrDefault(AgentStatus.OFFLINE)
        }
        val since24h = now - TimeUnit.DAYS.toMillis(1)
        val recentAudits = auditLogDao.recentForRoom(roomId, since24h, 10).map { it.detail }
        val reviewTickets = tickets.filter { it.state == TicketState.REVIEW }
        val briefing = briefingUseCase.build(
            BriefingUseCase.Inputs(
                roomId = roomId,
                tickets = tickets,
                agentStatuses = agentStatuses,
                agentNames = agents.associate { it.id to it.name },
                recentAuditLines = recentAudits,
                approvalsWaiting = reviewTickets.size,
                oldestApprovalTicketId = reviewTickets.minByOrNull { it.createdAtMillis }?.id,
                nowMillis = now,
            ),
        )
        messageDao.insert(
            MessageEntity(
                id = UUID.randomUUID().toString(),
                roomId = roomId,
                senderId = "system",
                senderName = "Morning Briefing",
                senderType = "system",
                body = briefing.render(),
                createdAtMillis = now,
            ),
        )
        if (schedule != null) {
            scheduleDao.upsert(schedule.copy(lastRunAtMillis = now))
        }
        auditLogDao.insert(
            AuditLogEntity(
                id = UUID.randomUUID().toString(),
                action = "briefing.posted",
                actorId = "BriefingWorker",
                targetId = roomId,
                targetType = "room",
                detail = "Morning briefing diposting ke channel",
                createdAtMillis = now,
            ),
        )
        return Result.success()
    }

    private fun com.bubu.agentworkspace.data.local.entity.TicketEntity.toDomainTicket(): Ticket =
        Ticket(
            id = id,
            roomId = roomId,
            title = title,
            description = description,
            state = runCatching { TicketState.valueOf(state) }.getOrDefault(TicketState.OPEN),
            assigneeId = assigneeId,
            assigneeType = assigneeType,
            createdById = createdById,
            isQueued = isQueued,
            queuedAtMillis = queuedAtMillis,
            createdAtMillis = createdAtMillis,
            updatedAtMillis = updatedAtMillis,
        )

    companion object {
        const val KEY_ROOM_ID: String = "room_id"
        const val KEY_TIME_WIB: String = "time_wib"
        const val KEY_FORCE_NOW: String = "force_now"
        const val UNIQUE_WORK_PREFIX: String = "morning-briefing-"

        fun shouldRunToday(timeWib: String, lastRunMillis: Long, nowMillis: Long = System.currentTimeMillis()): Boolean {
            val zone = java.time.ZoneId.of("Asia/Jakarta")
            val now = java.time.Instant.ofEpochMilli(nowMillis).atZone(zone)
            val parts = timeWib.split(":")
            val hour = parts.getOrNull(0)?.toIntOrNull() ?: 8
            val minute = parts.getOrNull(1)?.toIntOrNull() ?: 0
            val scheduled = now.toLocalDate().atTime(hour, minute).atZone(zone)
            if (now.isBefore(scheduled)) return false
            if (lastRunMillis <= 0) return true
            val lastRun = java.time.Instant.ofEpochMilli(lastRunMillis).atZone(zone)
            return lastRun.toLocalDate() != now.toLocalDate()
        }

        /** Enqueue / replace the daily briefing check for one room. */
        fun enqueue(context: Context, roomId: String, timeWib: String) {
            val request = PeriodicWorkRequestBuilder<BriefingWorker>(1, TimeUnit.HOURS)
                .setInputData(workDataOf(KEY_ROOM_ID to roomId, KEY_TIME_WIB to timeWib))
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_WORK_PREFIX + roomId,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }
    }
}
