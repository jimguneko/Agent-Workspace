package com.bubu.agentworkspace.domain.usecase

import com.bubu.agentworkspace.data.local.dao.SkillDao
import com.bubu.agentworkspace.di.AdapterRegistry
import kotlinx.coroutines.flow.first

/**
 * Shared per-agent dispatch (v1.2, Group A items 5 + 8).
 *
 * One place for "send this prompt to this agent's adapter":
 *   - no adapter registered -> [Result.NoAdapter] (the caller must
 *     show "no_adapter — agent has no working adapter", never pretend
 *     delivery happened)
 *   - adapter present -> knowledge-injected prompt, Working badge held
 *     for the whole call, reply text returned on success
 *   - failure -> short error code only, never the body/key
 *
 * Usage is recorded by the adapter itself (counts only).
 *
 * Provided as a @Singleton by AppModule (no @Inject constructor here
 * on purpose — the provider is the single binding).
 */
class AgentDispatch(
    private val registry: AdapterRegistry,
    private val promptBuilder: PromptBuilder,
    private val workingTracker: WorkingTracker,
    /** v1.2 item 9: the agent's assigned skill templates are injected into its prompts. */
    private val skillDao: SkillDao? = null,
) {
    sealed interface Result {
        data class Delivered(val text: String?, val injectedEntryIds: List<String>) : Result
        data class NoAdapter(val injectedEntryIds: List<String> = emptyList()) : Result
        data class Failed(val error: String, val injectedEntryIds: List<String>) : Result
    }

    suspend fun dispatch(
        agentId: String,
        roomId: String?,
        rolePrompt: String,
        userMessage: String,
    ): Result {
        val adapter = registry.adapters[agentId] ?: return Result.NoAdapter()
        return workingTracker.track(agentId) {
            // Assigned skills (v1.2 item 9): prompt templates only; a DAO
            // failure must never block the dispatch itself.
            val skillTemplates = runCatching {
                skillDao?.skillsForAgent(agentId)?.first()?.map { it.promptTemplate }.orEmpty()
            }.getOrDefault(emptyList())
            val (prompt, injectedIds) = promptBuilder.build(roomId, rolePrompt, userMessage, skillTemplates)
            try {
                val result = adapter.sendMessage(prompt)
                if (result.ok) {
                    Result.Delivered(result.text, injectedIds)
                } else {
                    Result.Failed(result.error ?: "adapter_error", injectedIds)
                }
            } catch (_: Exception) {
                Result.Failed("error", injectedIds)
            }
        }
    }
}
