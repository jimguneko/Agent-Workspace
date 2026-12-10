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
import com.bubu.agentworkspace.data.local.dao.BriefingScheduleDao
import com.bubu.agentworkspace.data.local.dao.MessageDao
import com.bubu.agentworkspace.data.local.dao.TicketDao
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
 * Morning Briefing, Solo side (docs/04 §3). Built by Hilt's WorkerFactory
 * (see AgentWorkspaceApp) — DAOs are injected.
 *
 * WorkManager cannot do an exact daily alarm at a WIB wall-clock time on
 * its own, so this worker runs hourly and only builds + posts the briefing
 * when the room's configured time (HH:mm WIB) has been reached and no
 * briefing has run today. That check lives in [shouldRunToday]; the
 * exact-alarm path (AlarmManager.setExactAndAllowWhileIdle) is a
 * documented follow-up.
 *
 * The briefing itself is deterministic (BriefingUseCase): counts from
 * Room, no LLM call, posted as a system message. No audit table exists
 * in Solo yet, so recentActivity is honestly empty (not invented).
 */
@HiltWorker
class BriefingWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val scheduleDao: BriefingScheduleDao,
    private val ticketDao: TicketDao,
    private val messageDao: MessageDao,
    private val agentDao: AgentDao,
    private val briefingUseCase: BriefingUseCase = BriefingUseCase(),
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val roomId = inputData.getString(KEY_ROOM_ID) ?: return Result.failure()
        val schedule = scheduleDao.forRoom(roomId) ?: return Result.success()
        if (!schedule.enabled) return Result.success()
        val timeWib = schedule.timeWib
        if (!shouldRunToday(timeWib, schedule.lastRunAtMillis ?: 0)) {
            return Result.success()
        }
        val now = System.currentTimeMillis()
        val tickets = ticketDao.ticketsForRoom(roomId).first().map { it.toDomainTicket() }
        val agents = agentDao.allAgentsOnce()
        val agentStatuses = agents.associate {
            it.id to runCatching { AgentStatus.valueOf(it.status) }.getOrDefault(AgentStatus.OFFLINE)
        }
        val reviewTickets = tickets.filter { it.state == TicketState.REVIEW }
        val briefing = briefingUseCase.build(
            BriefingUseCase.Inputs(
                roomId = roomId,
                tickets = tickets,
                agentStatuses = agentStatuses,
                agentNames = agents.associate { it.id to it.name },
                recentAuditLines = emptyList(), // no Solo audit table yet — not invented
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
                senderName = "Agent Workspace",
                senderType = "system",
                body = briefing.render(),
                createdAtMillis = now,
            ),
        )
        scheduleDao.upsert(schedule.copy(lastRunAtMillis = now))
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
        const val KEY_LAST_RUN_MILLIS: String = "last_run_millis"
        const val UNIQUE_WORK_PREFIX: String = "morning-briefing-"

        /**
         * True when [timeWib] (HH:mm, Asia/Jakarta) has been reached today
         * and [lastRunMillis] is not already today (WIB).
         * Pure + unit-testable; the WIB conversion uses java.time.
         */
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
