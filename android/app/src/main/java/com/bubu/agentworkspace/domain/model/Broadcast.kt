package com.bubu.agentworkspace.domain.model

/**
 * Broadcast (doc 03 §1). One message fanned out to many agents.
 * Limits are enforced in [BroadcastUseCase] and on the server:
 * max 2000 chars, max 20 recipients (= agent slot limit), 1 broadcast / 60 s per room.
 */
object BroadcastLimits {
    const val MAX_CHARS = 2000
    const val MAX_RECIPIENTS = 20
    const val MIN_INTERVAL_MILLIS = 60_000L
}

enum class RecipientStatus { QUEUED, SENT, FAILED, ACKNOWLEDGED }

data class Broadcast(
    val id: String,
    val roomId: String,
    val senderId: String,
    val body: String,
    val createdAtMillis: Long,
)

data class BroadcastRecipient(
    val id: String,
    val broadcastId: String,
    val agentId: String,
    val status: RecipientStatus,
    val error: String? = null,
    val deliveredAtMillis: Long? = null,
)

/** Per-agent delivery report returned by BroadcastUseCase; never fails as a whole. */
data class BroadcastDeliveryReport(
    val broadcastId: String,
    val results: List<BroadcastRecipient>,
) {
    val sentCount: Int get() = results.count { it.status == RecipientStatus.SENT }
    val failedCount: Int get() = results.count { it.status == RecipientStatus.FAILED }
    val total: Int get() = results.size
}

sealed class BroadcastError(message: String) : IllegalArgumentException(message) {
    class NotAllowed(role: Role) :
        BroadcastError("Broadcast requires Admin or Moderator, got $role")
    class TooLong(chars: Int) :
        BroadcastError("Broadcast is $chars chars, max ${BroadcastLimits.MAX_CHARS}")
    class TooManyRecipients(count: Int) :
        BroadcastError("Broadcast has $count recipients, max ${BroadcastLimits.MAX_RECIPIENTS}")
    class RateLimited(waitMillis: Long) :
        BroadcastError("Broadcast rate-limited: wait ${waitMillis / 1000}s")
    class EmptyBody : BroadcastError("Broadcast body must not be blank")
    class NoRecipients : BroadcastError("Broadcast needs at least one recipient agent")
}
