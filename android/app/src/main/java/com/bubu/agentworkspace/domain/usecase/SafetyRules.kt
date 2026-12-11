package com.bubu.agentworkspace.domain.usecase

/**
 * Enterprise v1.5 — Auto-Approve & Safety Rules.
 *
 * Default Auto-Approve is OFF. When ON, low-risk tasks may be approved
 * automatically; anything matching a danger keyword ALWAYS needs a
 * human approval, no exceptions. Keyword list is user-editable.
 */
object SafetyRules {
    val DEFAULT_DANGER_KEYWORDS: List<String> = listOf(
        // English
        "delete", "transfer", "execute", "pay", "payment", "password",
        "withdraw", "send money", "drop table", "format", "wipe",
        // Bahasa Indonesia
        "hapus", "kirim uang", "eksekusi", "bayar", "pembayaran",
        "kata sandi", "tarik dana", "transfer uang",
    )

    fun parseKeywords(csv: String): List<String> =
        csv.split(",", "\n").map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()

    /** First danger keyword found in [text], or null when low-risk. */
    fun dangerHit(text: String, keywords: List<String>): String? {
        val haystack = text.lowercase()
        return keywords.firstOrNull { it.isNotBlank() && haystack.contains(it.lowercase()) }
    }

    enum class Decision { AUTO_APPROVE, MANUAL_LOW_RISK, MANUAL_DANGER }

    fun decide(autoApproveEnabled: Boolean, text: String, keywords: List<String>): Decision {
        if (dangerHit(text, keywords) != null) return Decision.MANUAL_DANGER
        return if (autoApproveEnabled) Decision.AUTO_APPROVE else Decision.MANUAL_LOW_RISK
    }
}
