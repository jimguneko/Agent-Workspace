package com.bubu.agentworkspace.domain.usecase

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Live "who is working right now" tracker (v1.2, Group A item 8).
 *
 * A plain in-memory singleton: it is UI state, not persisted data.
 * Every adapter invocation marks its agent working first and idle in
 * `finally`, so a stuck call can never leave a stale Working badge.
 *
 * [waiting] is the @-mention side: an agent id is waiting from the
 * moment it is @-mentioned in a room until its dispatch finishes
 * (reply delivered, no_adapter, or failure). The UI renders it as
 * "Waiting: <name>".
 */
class WorkingTracker {
    private val _working = MutableStateFlow<Set<String>>(emptySet())
    val working: StateFlow<Set<String>> = _working.asStateFlow()

    private val _waiting = MutableStateFlow<Map<String, Long>>(emptyMap())
    val waiting: StateFlow<Map<String, Long>> = _waiting.asStateFlow()

    fun markWorking(agentId: String) {
        _working.value = _working.value + agentId
    }

    fun markIdle(agentId: String) {
        _working.value = _working.value - agentId
    }

    fun isWorking(agentId: String): Boolean = _working.value.contains(agentId)

    fun markWaiting(agentId: String, atMillis: Long = System.currentTimeMillis()) {
        _waiting.value = _waiting.value + (agentId to atMillis)
    }

    fun clearWaiting(agentId: String) {
        _waiting.value = _waiting.value - agentId
    }

    fun isWaiting(agentId: String): Boolean = _waiting.value.containsKey(agentId)

    /** Runs [block] with the agent marked working; always clears it. */
    suspend fun <T> track(agentId: String, block: suspend () -> T): T {
        markWorking(agentId)
        try {
            return block()
        } finally {
            markIdle(agentId)
        }
    }
}
