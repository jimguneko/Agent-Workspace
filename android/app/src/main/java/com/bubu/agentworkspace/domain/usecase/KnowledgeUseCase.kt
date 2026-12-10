package com.bubu.agentworkspace.domain.usecase

import com.bubu.agentworkspace.domain.model.KnowledgeEntry
import com.bubu.agentworkspace.domain.model.KnowledgeInjection

/**
 * Shared Knowledge, Solo side (docs/04 §4).
 *
 * - AI read: only entries with allowAiRead.
 * - AI append: only when allowAiAppend is true; the append is a new
 *   body = old body + "\n\n" + appended text (never a silent rewrite).
 * - Full rewrite / delete: human only, requires confirmation in the UI,
 *   and keeps previousBodyMd so the UI can offer Undo.
 * - Audit: log entry IDs only (KnowledgeInjection.injectedEntryIds),
 *   never the entry text.
 */
class KnowledgeUseCase {

    sealed interface AppendResult {
        data class Appended(val entry: KnowledgeEntry) : AppendResult
        data class Denied(val reason: String) : AppendResult
    }

    fun aiAppend(entry: KnowledgeEntry, text: String, nowMillis: Long): AppendResult {
        if (!entry.allowAiAppend) return AppendResult.Denied("AI append is not allowed for this entry")
        if (!entry.allowAiRead) return AppendResult.Denied("AI cannot read this entry")
        return AppendResult.Appended(
            entry.copy(
                bodyMd = entry.bodyMd.trimEnd() + "\n\n" + text.trim(),
                updatedAtMillis = nowMillis,
            )
        )
    }

    sealed interface RewriteResult {
        data class Rewritten(val entry: KnowledgeEntry) : RewriteResult
        data class Denied(val reason: String) : RewriteResult
    }

    /** Human rewrite. [confirmed] must come from the UI confirmation dialog. */
    fun humanRewrite(entry: KnowledgeEntry, newBodyMd: String, confirmed: Boolean, nowMillis: Long): RewriteResult {
        if (!confirmed) return RewriteResult.Denied("Rewrite needs human confirmation")
        return RewriteResult.Rewritten(
            entry.copy(
                previousBodyMd = entry.bodyMd, // Undo support
                bodyMd = newBodyMd,
                updatedAtMillis = nowMillis,
            )
        )
    }

    fun undoRewrite(entry: KnowledgeEntry, nowMillis: Long): KnowledgeEntry? {
        val previous = entry.previousBodyMd ?: return null
        return entry.copy(bodyMd = previous, previousBodyMd = null, updatedAtMillis = nowMillis)
    }

    fun buildPromptContext(
        roomKnowledge: List<KnowledgeEntry>,
        notebookEntries: List<KnowledgeEntry>,
        rolePrompt: String,
        userMessage: String,
    ): Pair<String, List<String>> {
        val context = KnowledgeInjection.buildContext(roomKnowledge, notebookEntries, rolePrompt, userMessage)
        val ids = KnowledgeInjection.injectedEntryIds(roomKnowledge, notebookEntries)
        return context to ids
    }
}
