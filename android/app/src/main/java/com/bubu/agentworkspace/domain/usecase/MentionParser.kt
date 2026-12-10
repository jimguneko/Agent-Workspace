package com.bubu.agentworkspace.domain.usecase

import com.bubu.agentworkspace.domain.model.MentionKind
import com.bubu.agentworkspace.domain.model.MentionTarget

/**
 * @mention routing (docs/04 §1.2, extending Diehao/Musenatix routing).
 *
 * Supported mentions, resolved in this order:
 *   @ai      -> room.coManagerAgentId, else the room Moderator agent, else unresolved
 *   @all     -> every room member (DISABLED in DM rooms — returns empty)
 *   @channel -> every agent of that provider in the room, e.g. @openai
 *   @name    -> one agent/human by name (case-insensitive); ambiguous names
 *              must use @name(provider), e.g. @kurator(openai)
 * Unresolved mentions are left as plain text — never silently routed.
 */
object MentionParser {
    private val MENTION_REGEX = Regex("""@([A-Za-z0-9_.\-]+)(?:\(([^)]+)\))?""")

    data class RoomMember(
        val id: String,
        val name: String,
        val kind: MentionKind, // AGENT or HUMAN
        val provider: String? = null, // agents only, Provider.name lowercase
        val role: String? = null,
        val isModerator: Boolean = false,
    )

    data class Resolution(
        val targets: List<MentionTarget>,
        /** Raw tokens that could not be resolved — render as plain text. */
        val unresolved: List<String>,
    )

    fun parse(
        text: String,
        members: List<RoomMember>,
        coManagerAgentId: String?,
        isDm: Boolean,
    ): Resolution {
        val targets = mutableListOf<MentionTarget>()
        val unresolved = mutableListOf<String>()
        for (match in MENTION_REGEX.findAll(text)) {
            val raw = match.value
            val name = match.groupValues[1].lowercase()
            val qualifier = match.groupValues[2].lowercase().ifBlank { null }
            when (name) {
                "ai" -> {
                    val coManager = members.firstOrNull { it.id == coManagerAgentId }
                        ?: members.firstOrNull { it.isModerator && it.kind == MentionKind.AGENT }
                    if (coManager != null) {
                        targets += MentionTarget(MentionKind.AI, coManager.id, coManager.name, coManager.role)
                    } else unresolved += raw
                }
                "all" -> {
                    if (isDm) {
                        // @all is disabled in DM (docs/04 §1.5) — treat as unresolved text.
                        unresolved += raw
                    } else {
                        targets += MentionTarget(MentionKind.ALL, null, "all")
                    }
                }
                "channel" -> {
                    // @channel alone is ambiguous; require @channel(provider) or @<provider>.
                    unresolved += raw
                }
                else -> {
                    // Provider group: @openai / @anthropic / @gemini / @deepseek / @custom
                    val byProvider = members.filter {
                        it.kind == MentionKind.AGENT && it.provider?.lowercase() == name
                    }
                    if (byProvider.isNotEmpty()) {
                        targets += MentionTarget(
                            MentionKind.CHANNEL, name,
                            displayName = name, role = null,
                        )
                        continue
                    }
                    val byName = members.filter { it.name.lowercase() == name }
                    val narrowed = qualifier?.let { q ->
                        byName.filter { it.provider?.lowercase() == q }
                    } ?: byName
                    when {
                        narrowed.size == 1 -> {
                            val m = narrowed.first()
                            targets += MentionTarget(m.kind, m.id, m.name, m.role)
                        }
                        narrowed.size > 1 -> unresolved += raw // ambiguous — needs @name(provider)
                        else -> unresolved += raw
                    }
                }
            }
        }
        return Resolution(targets.distinctBy { it.kind to it.targetId }, unresolved)
    }

    /** Recipients for a resolved mention set: @all/@channel expand to member ids. */
    fun expandRecipients(
        resolution: Resolution,
        members: List<RoomMember>,
        senderId: String,
    ): Set<String> {
        val ids = mutableSetOf<String>()
        for (target in resolution.targets) {
            when (target.kind) {
                MentionKind.ALL -> ids += members.map { it.id }
                MentionKind.CHANNEL -> ids += members
                    .filter { it.provider?.lowercase() == target.targetId }
                    .map { it.id }
                else -> target.targetId?.let { ids += it }
            }
        }
        ids -= senderId
        return ids
    }
}
