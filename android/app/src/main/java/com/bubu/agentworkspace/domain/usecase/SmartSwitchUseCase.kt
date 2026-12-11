package com.bubu.agentworkspace.domain.usecase

import com.bubu.agentworkspace.domain.model.Agent

/**
 * Smart Switch (v1.2, Group B item 6; Diehao concept).
 *
 * Picks the agent with the most remaining quota for the next task.
 * Pure logic — no I/O, no Android dependencies — so the rule is
 * testable and identical on Dashboard and in the Office composer.
 *
 * The rule, in order:
 *  1. An agent has *quota data* when any of these is set:
 *     `quotaLimit != null`, `quotaUsed > 0`, or
 *     `quotaResetsAtMillis != null`. When NO agent has quota data
 *     at all, the result is [Pick.NoQuotaData] — the button says so
 *     instead of picking an agent at random.
 *  2. Remaining quota = `quotaLimit - quotaUsed` (floored at 0).
 *     An agent with `quotaLimit == null` or `quotaLimit <= 0`
 *     counts as UNLIMITED (remaining = infinity) — it beats any
 *     finite remaining quota.
 *  3. Ties are broken by most recent `lastSeenAtMillis`
 *     (null counts as oldest — an agent never seen loses ties).
 *
 * The pick is a suggestion for the next task, not a lock: it does
 * not change the agent's quota, status, or adapter.
 */
object SmartSwitchUseCase {

    sealed interface Pick {
        /** The suggested agent, with its remaining quota (null = unlimited). */
        data class AgentPick(val agent: Agent, val remaining: Long?) : Pick
        /** No agent has any quota data — nothing sensible can be picked. */
        data object NoQuotaData : Pick
    }

    fun hasQuotaData(agent: Agent): Boolean =
        agent.quotaLimit != null || agent.quotaUsed > 0 || agent.quotaResetsAtMillis != null

    /** Remaining quota, or null when the agent is unlimited. */
    fun remainingQuota(agent: Agent): Long? {
        val limit = agent.quotaLimit ?: return null
        if (limit <= 0) return null
        return (limit - agent.quotaUsed).coerceAtLeast(0)
    }

    fun pickBest(agents: List<Agent>): Pick {
        val withData = agents.filter { hasQuotaData(it) }
        if (withData.isEmpty()) return Pick.NoQuotaData
        val best = withData.maxWithOrNull(
            compareBy<Agent> { remainingQuota(it) == null } // unlimited first
                .thenBy { remainingQuota(it) ?: Long.MAX_VALUE }
                .thenBy { it.lastSeenAtMillis ?: Long.MIN_VALUE },
        ) ?: return Pick.NoQuotaData
        return Pick.AgentPick(best, remainingQuota(best))
    }
}
