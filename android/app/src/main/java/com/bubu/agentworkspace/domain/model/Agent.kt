package com.bubu.agentworkspace.domain.model

/** RBAC roles. See spec: Admin, Member, Reviewer, Moderator. */
enum class Role { ADMIN, MEMBER, REVIEWER, MODERATOR }

enum class AgentStatus { OFFLINE, IDLE, WORKING, WAITING, ERROR, AWAY }

enum class Provider { OPENAI, ANTHROPIC, GEMINI, DEEPSEEK, CUSTOM }

data class Agent(
    val id: String,
    val name: String,
    val emailOrId: String,
    val provider: Provider,
    val status: AgentStatus = AgentStatus.OFFLINE,
    val avatarUri: String? = null,
    /** Per-agent role prompt (Group C item 9): prepended to adapter prompts via PromptBuilder. */
    val rolePrompt: String = "",
    /** Manual proxy (Group C item 14): host/port/username only. The password is write-only in the Keystore. */
    val proxyHost: String? = null,
    val proxyPort: Int? = null,
    val proxyUsername: String? = null,
    /** Quota: messages/tokens allowed in the current window, null = unlimited/unknown. */
    val quotaLimit: Long? = null,
    val quotaUsed: Long = 0,
    /** Epoch millis when the quota window resets, null = unknown / no reset. */
    val quotaResetsAtMillis: Long? = null,
    val lastSeenAtMillis: Long? = null,
    val keepAliveEnabled: Boolean = false,
    val modelName: String = "",
    val proxyUrl: String? = null,
    val isModerator: Boolean = false,
    val canSelfApprove: Boolean = false,
    val webhookUrl: String? = null,
    val hasApiKey: Boolean = false,
) {
    val quotaRemaining: Long? get() = quotaLimit?.minus(quotaUsed)?.coerceAtLeast(0)
    val quotaFraction: Float? get() = quotaLimit?.let {
        if (it <= 0) null else (quotaUsed.toFloat() / it).coerceIn(0f, 1f)
    }
    /** Idle > 30 min without a heartbeat/seen timestamp counts as AWAY (doc 03 §3). */
    fun isAway(nowMillis: Long = System.currentTimeMillis()): Boolean {
        val last = lastSeenAtMillis ?: return status == AgentStatus.OFFLINE
        return nowMillis - last > KeepAlive.IDLE_AWAY_THRESHOLD_MILLIS
    }
}
