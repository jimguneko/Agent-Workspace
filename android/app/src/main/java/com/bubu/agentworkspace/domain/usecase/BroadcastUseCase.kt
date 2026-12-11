package com.bubu.agentworkspace.domain.usecase

import com.bubu.agentworkspace.ai.adapter.AgentAdapter
import com.bubu.agentworkspace.ai.adapter.AgentUsageDelta
import com.bubu.agentworkspace.ai.adapter.UsageRecorder
import com.bubu.agentworkspace.data.local.dao.BroadcastDao
import com.bubu.agentworkspace.data.local.entity.BroadcastEntity
import com.bubu.agentworkspace.data.local.entity.BroadcastRecipientEntity
import com.bubu.agentworkspace.domain.model.BroadcastDeliveryReport
import com.bubu.agentworkspace.domain.model.BroadcastError
import com.bubu.agentworkspace.domain.model.BroadcastLimits
import com.bubu.agentworkspace.domain.model.BroadcastRecipient
import com.bubu.agentworkspace.domain.model.RecipientStatus
import com.bubu.agentworkspace.domain.model.Role
import java.util.UUID
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/**
 * Solo-mode Broadcast fan-out (doc 03 §1).
 *
 * Guarantees:
 * - RBAC: Admin / Moderator only.
 * - Max 2000 chars, max 10 recipients, 1 broadcast / 60 s per room.
 * - One agent failing (timeout / error) never fails the others:
 *   each recipient gets its own SENT / FAILED row and the report
 *   is returned even when every recipient failed.
 * - Every recipient is audited via [onAudit] (caller writes audit_logs).
 * - Usage is recorded as counts only. Usage is recorded by the adapter
 *   (counts only); timeout cancellation is recorded here so interrupted
 *   calls are never under-counted.
 * - (v1.2) When [promptBuilder] is set, room Shared Knowledge is
 *   injected into the prompt (room knowledge -> notebook -> role ->
 *   message, docs/04 §4) and the injected entry IDs are reported via
 *   [onKnowledgeInjected] — IDs only, never the text.
 * - (v1.2) When [workingTracker] is set, the agent is marked Working
 *   for the whole adapter call (Dashboard badge / Agent Detail).
 */
class BroadcastUseCase(
    private val broadcastDao: BroadcastDao,
    private val usageRecorder: UsageRecorder,
    /** Resolves an agent id to its (per-agent, isolated) adapter. */
    private val adapterFor: suspend (String) -> AgentAdapter?,
    /** Called once per recipient after its final status is known. */
    private val onAudit: suspend (roomId: String, broadcastId: String, agentId: String, status: RecipientStatus, error: String?) -> Unit = { _, _, _, _, _ -> },
    /** Called when an agent returns a non-empty reply to the broadcast. */
    private val onAgentReply: suspend (roomId: String, agentId: String, replyText: String) -> Unit = { _, _, _ -> },
    private val perAgentTimeoutMillis: Long = 45_000L,
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
    private val newId: () -> String = { UUID.randomUUID().toString() },
    /** Optional knowledge injection: (roomId, message) -> (prompt, injected entry IDs). */
    private val promptBuilder: (suspend (roomId: String, message: String) -> Pair<String, List<String>>)? = null,
    /** Optional Working badge tracker (v1.2 item 8). */
    private val workingTracker: WorkingTracker? = null,
    /** Called with injected entry IDs (IDs only) when knowledge was injected. */
    private val onKnowledgeInjected: (suspend (List<String>) -> Unit)? = null,
) {
    suspend operator fun invoke(
        roomId: String,
        senderId: String,
        senderRole: Role,
        body: String,
        recipientAgentIds: List<String>,
    ): BroadcastDeliveryReport {
        if (senderRole != Role.ADMIN && senderRole != Role.MODERATOR) {
            throw BroadcastError.NotAllowed(senderRole)
        }
        val trimmed = body.trim()
        if (trimmed.isEmpty()) throw BroadcastError.EmptyBody()
        if (trimmed.length > BroadcastLimits.MAX_CHARS) throw BroadcastError.TooLong(trimmed.length)
        val recipients = recipientAgentIds.distinct()
        if (recipients.isEmpty()) throw BroadcastError.NoRecipients()
        if (recipients.size > BroadcastLimits.MAX_RECIPIENTS) {
            throw BroadcastError.TooManyRecipients(recipients.size)
        }
        val now = nowMillis()
        val last = broadcastDao.lastBroadcastAtMillis(roomId)
        if (last != null && now - last < BroadcastLimits.MIN_INTERVAL_MILLIS) {
            throw BroadcastError.RateLimited(BroadcastLimits.MIN_INTERVAL_MILLIS - (now - last))
        }

        val broadcastId = newId()
        val initial = recipients.map {
            BroadcastRecipientEntity(
                id = newId(),
                broadcastId = broadcastId,
                agentId = it,
                status = RecipientStatus.QUEUED.name,
            )
        }
        broadcastDao.insertBroadcastWithRecipients(
            BroadcastEntity(id = broadcastId, roomId = roomId, senderId = senderId, body = trimmed, createdAtMillis = now),
            initial,
        )

        val results = initial.map { recipient ->
            val adapter = adapterFor(recipient.agentId)
            val final = if (adapter == null) {
                recipient.copy(status = RecipientStatus.FAILED.name, error = "no_adapter")
            } else {
                // Knowledge injection (v1.2 item 3): room knowledge ->
                // notebook -> role -> message. IDs only to the audit log.
                val (prompt, injectedIds) = promptBuilder?.invoke(roomId, trimmed)
                    ?: (trimmed to emptyList())
                if (injectedIds.isNotEmpty()) onKnowledgeInjected?.invoke(injectedIds)
                try {
                    val start = nowMillis()
                    val result = workingTracker?.track(recipient.agentId) {
                        withTimeout(perAgentTimeoutMillis) { adapter.sendMessage(prompt) }
                    } ?: withTimeout(perAgentTimeoutMillis) { adapter.sendMessage(prompt) }
                    val elapsed = nowMillis() - start
                    usageRecorder.record(
                        recipient.agentId,
                        AgentUsageDelta(
                            messagesSent = 1,
                            tokensIn = result.tokensIn, tokensOut = result.tokensOut,
                            apiCalls = 1, errors = if (result.ok) 0 else 1,
                            responseMillis = if (result.ok) result.responseMillis else elapsed,
                        ),
                    )
                    if (result.ok) {
                        result.replyText?.takeIf { it.isNotBlank() }?.let { reply ->
                            onAgentReply(roomId, recipient.agentId, reply)
                        }
                        recipient.copy(status = RecipientStatus.SENT.name, deliveredAtMillis = nowMillis())
                    } else {
                        recipient.copy(status = RecipientStatus.FAILED.name, error = result.error ?: "adapter_error")
                    }
                } catch (_: TimeoutCancellationException) {
                    usageRecorder.record(
                        recipient.agentId,
                        AgentUsageDelta(apiCalls = 1, errors = 1, responseMillis = perAgentTimeoutMillis),
                    )
                    recipient.copy(status = RecipientStatus.FAILED.name, error = "timeout")
                } catch (_: Exception) {
                    usageRecorder.record(recipient.agentId, AgentUsageDelta(apiCalls = 1, errors = 1))
                    recipient.copy(status = RecipientStatus.FAILED.name, error = "error")
                }
            }
            broadcastDao.updateRecipient(final)
            onAudit(roomId, broadcastId, final.agentId, RecipientStatus.valueOf(final.status), final.error)
            final
        }
        return BroadcastDeliveryReport(
            broadcastId = broadcastId,
            results = results.map {
                BroadcastRecipient(
                    id = it.id,
                    broadcastId = it.broadcastId,
                    agentId = it.agentId,
                    status = RecipientStatus.valueOf(it.status),
                    error = it.error,
                    deliveredAtMillis = it.deliveredAtMillis,
                )
            },
        )
    }
}
