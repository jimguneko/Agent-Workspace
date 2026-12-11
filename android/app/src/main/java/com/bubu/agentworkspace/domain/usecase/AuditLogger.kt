package com.bubu.agentworkspace.domain.usecase

import com.bubu.agentworkspace.data.local.dao.AuditLogDao
import com.bubu.agentworkspace.data.local.entity.AuditLogEntity
import java.util.UUID

/**
 * Solo audit log writer (v1.2, Group A item 4).
 *
 * Rows are metadata only: action / actor / target / short detail.
 * Never message text, never prompt text, never API keys, never tokens.
 * The detail string is capped at 140 chars by the caller convention;
 * this writer truncates defensively as well.
 *
 * Actions used in v1.2:
 *   ticket.transition / ticket.approved / ticket.rejected /
 *   ticket.queued / ticket.queue_exhausted /
 *   approver.granted / approver.revoked /
 *   broadcast.sent / broadcast.failed /
 *   knowledge.injected (detail = "entries=N", IDs are NOT stored) /
 *   knowledge.created / knowledge.appended / knowledge.rewritten /
 *   knowledge.undo / mention.dispatch / self_approve.changed
 *
 * Provided as a @Singleton by AppModule (no @Inject constructor here
 * on purpose — the provider is the single binding).
 */
class AuditLogger(
    private val auditLogDao: AuditLogDao,
) {
    suspend fun log(
        action: String,
        actorId: String,
        targetId: String,
        targetType: String,
        detail: String = "",
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        auditLogDao.insert(
            AuditLogEntity(
                id = UUID.randomUUID().toString(),
                action = action,
                actorId = actorId,
                targetId = targetId,
                targetType = targetType,
                detail = detail.take(140),
                createdAtMillis = nowMillis,
            ),
        )
    }
}
