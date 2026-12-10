package com.bubu.agentworkspace.domain.model

/**
 * Keep-Alive (doc 03 §3). Default OFF everywhere.
 * Interval 0 = off. Heartbeat is a lightweight adapter ping, NOT a chat
 * message, and carries no API key in its body beyond normal adapter auth.
 */
object KeepAlive {
    /** Minutes: 0 = off, otherwise 15 / 30 / 60. */
    val INTERVALS_MINUTES: List<Int> = listOf(0, 15, 30, 60)
    const val DEFAULT_INTERVAL_MINUTES: Int = 0
    const val IDLE_AWAY_THRESHOLD_MILLIS: Long = 30L * 60 * 1000 // 30 min
    const val BATTERY_WARNING_ID: String = "keep_alive_battery_warning"
}

data class KeepAliveSettings(
    val globalEnabled: Boolean = false,
    val globalIntervalMinutes: Int = KeepAlive.DEFAULT_INTERVAL_MINUTES,
    /** Per-agent override: agentId -> interval minutes (0 = off). Absent = follow global. */
    val perAgentIntervalMinutes: Map<String, Int> = emptyMap(),
) {
    fun intervalFor(agentId: String): Int {
        if (!globalEnabled) return 0
        return perAgentIntervalMinutes[agentId] ?: globalIntervalMinutes
    }
    fun isEnabledFor(agentId: String): Boolean = intervalFor(agentId) > 0
}
