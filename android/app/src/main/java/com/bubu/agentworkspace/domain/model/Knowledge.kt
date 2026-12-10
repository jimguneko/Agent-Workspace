package com.bubu.agentworkspace.domain.model

/**
 * Shared Knowledge (docs/04 §4). Per-room rules/guidelines/context.
 * roomId = null means a GLOBAL entry (same family as Diehao's Global Notebook).
 * AI may read + append only when allowAiAppend is true. A full rewrite or
 * delete needs human confirmation and keeps previousBodyMd for Undo.
 */
data class KnowledgeEntry(
    val id: String,
    val roomId: String?, // null = global
    val title: String,
    val bodyMd: String,
    val tags: List<String> = emptyList(),
    val isGlobal: Boolean = false,
    val allowAiRead: Boolean = true,
    val allowAiAppend: Boolean = false,
    val createdById: String,
    val updatedAtMillis: Long,
    val previousBodyMd: String? = null, // last body before a rewrite, for Undo
)

/**
 * Context-injection order (docs/04 §4), enforced by KnowledgeUseCase:
 * 1. room Shared Knowledge (max 2000 chars, most-recent-first)
 * 2. referenced Global Notebook entries
 * 3. role prompt
 * 4. user message
 * The audit log records entry IDs only, never full text.
 */
object KnowledgeInjection {
    const val MAX_ROOM_KNOWLEDGE_CHARS: Int = 2000

    fun buildContext(
        roomKnowledge: List<KnowledgeEntry>,
        notebookEntries: List<KnowledgeEntry>,
        rolePrompt: String,
        userMessage: String,
    ): String = buildString {
        val roomText = roomKnowledge
            .filter { it.allowAiRead }
            .sortedByDescending { it.updatedAtMillis }
            .joinToString("\n\n") { it.bodyMd }
            .take(MAX_ROOM_KNOWLEDGE_CHARS)
        if (roomText.isNotBlank()) appendLine("## Room knowledge\n$roomText\n")
        val notebookText = notebookEntries.filter { it.allowAiRead }
            .joinToString("\n\n") { it.bodyMd }
        if (notebookText.isNotBlank()) appendLine("## Notebook\n$notebookText\n")
        if (rolePrompt.isNotBlank()) appendLine("## Role\n$rolePrompt\n")
        appendLine("## User\n$userMessage")
    }

    /** Entry IDs injected, for the audit log — never the text itself. */
    fun injectedEntryIds(
        roomKnowledge: List<KnowledgeEntry>,
        notebookEntries: List<KnowledgeEntry>,
    ): List<String> = (roomKnowledge + notebookEntries)
        .filter { it.allowAiRead }.map { it.id }
}
