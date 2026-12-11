package com.bubu.agentworkspace.domain.usecase

/**
 * Skill template validation (v1.2, Group C item 9; docs/03 §7.4).
 *
 * Skills are prompt templates ONLY — never executable code, never
 * credentials. A template is rejected when it contains one of these
 * patterns (case-insensitive):
 *   - "api_key" — a literal API-key field name
 *   - "sk-"     — an OpenAI-style secret-key prefix
 *   - "Bearer " — an Authorization header value
 * The check is a guardrail, not a guarantee: a human still reviews
 * shared skills, and a key must never be pasted into any prompt.
 */
object SkillRules {
    private val FORBIDDEN = listOf("api_key", "sk-", "bearer ")

    sealed interface Validation {
        data object Ok : Validation
        data class Rejected(val reason: String) : Validation
    }

    fun validateTemplate(template: String): Validation {
        val lower = template.lowercase()
        for (pattern in FORBIDDEN) {
            if (lower.contains(pattern)) {
                return Validation.Rejected(
                    "Skill templates must not contain credentials (found \"$pattern\"). " +
                        "Remove the API key and store it in the agent's Keystore instead.",
                )
            }
        }
        if (template.isBlank()) return Validation.Rejected("Skill template is empty")
        return Validation.Ok
    }

    fun validateName(name: String): Validation =
        if (name.isBlank()) Validation.Rejected("Skill name is required") else Validation.Ok
}
