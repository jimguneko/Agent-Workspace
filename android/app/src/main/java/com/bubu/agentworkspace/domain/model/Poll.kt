package com.bubu.agentworkspace.domain.model

/**
 * Simple polls (v1.2, Group B item 11; Musenatix concept, docs/03 §7.2).
 *
 * A poll lives in a room: a question + 2–5 options, optional
 * `closesAtMillis`. Humans vote via UI tap (one vote per human,
 * changeable until close). Agents vote once via adapter reply
 * "VOTE:<n>" (see [parseVoteIndex]) or via a manual "ask agent to
 * vote" action that dispatches to the adapter — an agent with no
 * adapter simply has no vote; no vote is ever invented. After close
 * the poll is read-only. Votes are audited (Solo audit log).
 *
 * Vote numbering: options are shown to humans and agents numbered
 * 1..N. "VOTE:<n>" is therefore 1-based; [parseVoteIndex] converts
 * it to a 0-based option index, or null when the reply carries no
 * valid vote.
 */
enum class PollStatus { OPEN, CLOSED }

data class Poll(
    val id: String,
    val roomId: String,
    val question: String,
    val options: List<String>, // 2–5, non-blank
    val createdById: String,
    val closesAtMillis: Long? = null,
    val status: PollStatus = PollStatus.OPEN,
    val createdAtMillis: Long,
) {
    /** True when the poll no longer accepts votes (closed, or past closesAt). */
    fun isClosed(nowMillis: Long = System.currentTimeMillis()): Boolean =
        status == PollStatus.CLOSED || (closesAtMillis != null && nowMillis >= closesAtMillis)
}

data class PollVote(
    val pollId: String,
    val voterId: String,
    /** "human" | "agent" */
    val voterType: String,
    val optionIndex: Int, // 0-based
    val votedAtMillis: Long,
)

data class PollTally(
    val counts: List<Int>, // per option
    val total: Int,
) {
    /** Percent of all votes for option [index], 0 when there are no votes. */
    fun percent(index: Int): Int {
        if (total <= 0) return 0
        return ((counts.getOrNull(index) ?: 0) * 100) / total
    }
}

fun tallyVotes(votes: List<PollVote>, optionCount: Int): PollTally {
    val counts = MutableList(optionCount) { 0 }
    for (vote in votes) {
        if (vote.optionIndex in counts.indices) counts[vote.optionIndex]++
    }
    return PollTally(counts, votes.size)
}

/**
 * Parses an agent's vote reply. Accepts "VOTE:<n>" anywhere in the
 * text (the agent is instructed to reply with exactly that), with n
 * 1-based against [optionCount] options. Returns the 0-based index,
 * or null when the reply carries no valid vote.
 */
fun parseVoteIndex(text: String, optionCount: Int): Int? {
    val match = Regex("""VOTE:\s*(\d+)""", RegexOption.IGNORE_CASE).find(text) ?: return null
    val n = match.groupValues[1].toIntOrNull() ?: return null
    if (n < 1 || n > optionCount) return null
    return n - 1
}

/** Create-poll validation (mirrors the backend rules in poll_rules.py). */
fun validatePoll(question: String, options: List<String>, closesAtMillis: Long?, nowMillis: Long): String? {
    if (question.isBlank()) return "Question is empty"
    val clean = options.map { it.trim() }.filter { it.isNotEmpty() }
    if (clean.size < 2) return "A poll needs at least 2 options"
    if (clean.size > 5) return "A poll has at most 5 options"
    if (closesAtMillis != null && closesAtMillis <= nowMillis) return "Close time must be in the future"
    return null
}
