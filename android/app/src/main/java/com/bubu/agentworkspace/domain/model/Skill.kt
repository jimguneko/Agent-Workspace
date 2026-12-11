package com.bubu.agentworkspace.domain.model

/**
 * Shared Skills & Role Prompts (v1.2, Group C item 9; docs/03 §7.4).
 *
 * A skill is a PROMPT TEMPLATE ONLY — never executable code, never a
 * credential. [SkillRules.validateTemplate] rejects templates that
 * look like they carry an API key. `ownerAgentId = null` means the
 * skill lives in the shared pool; [isShared] marks it visible to all
 * agents. Transfer copies the agent→skill link to another agent —
 * the source keeps its copy, there is no destructive move.
 */
data class Skill(
    val id: String,
    val name: String,
    val description: String,
    val promptTemplate: String,
    val ownerAgentId: String? = null,
    val isShared: Boolean = true,
    val createdById: String = "owner",
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
)
