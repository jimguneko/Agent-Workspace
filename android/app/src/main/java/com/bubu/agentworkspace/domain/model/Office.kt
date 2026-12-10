package com.bubu.agentworkspace.domain.model

/** Channel types (docs/04 §1.1). A channel IS a Room; see RoomEntity TODO in docs/05. */
enum class ChannelType { GENERAL, PROJECT, ANNOUNCEMENT }

/**
 * A room/channel in the Office sidebar.
 * DM rooms ([isDm] = true) have exactly 2 members; Broadcast and @all are
 * disabled in them (docs/04 §1.5).
 */
data class OfficeChannel(
    val id: String,
    val name: String,
    val channelType: ChannelType = ChannelType.GENERAL,
    val isDm: Boolean = false,
    val coManagerAgentId: String? = null, // @ai target; null = fall back to Moderator
    val unreadCount: Int = 0,
    val lastMessageAtMillis: Long? = null,
)

enum class MentionKind { AGENT, HUMAN, CHANNEL, ALL, AI }

data class MentionTarget(
    val kind: MentionKind,
    /** Resolved agent/human id, or provider name for CHANNEL, null for ALL/AI-unresolved. */
    val targetId: String? = null,
    val displayName: String,
    val role: String? = null, // agent role_prompt, shown in the chip as @name(role)
)

data class QuotedMessage(
    val messageId: String,
    val authorName: String,
    val text: String, // truncated to 200 chars at render time
)

enum class AttachmentKind { FILE, TICKET, TASK }

data class ComposerAttachment(
    val kind: AttachmentKind,
    /** File: content URI / local path. Ticket: ticket id. Task: null (created on send). */
    val ref: String? = null,
    val displayName: String? = null,
    val sizeBytes: Long? = null, // files only; max 20 MB enforced before send
) {
    companion object {
        const val MAX_FILE_BYTES: Long = 20L * 1024 * 1024
    }
}

data class ChatMessage(
    val id: String,
    val roomId: String,
    val senderId: String,
    val senderName: String,
    val senderType: String = "human", // "human" | "agent" | "system"
    val body: String,
    val replyTo: QuotedMessage? = null,
    val mentions: List<MentionTarget> = emptyList(),
    val attachments: List<ComposerAttachment> = emptyList(),
    val createdAtMillis: Long,
    val acknowledgedBy: List<String> = emptyList(), // ids that acked (docs/04 §5)
)
