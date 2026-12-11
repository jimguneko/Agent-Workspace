package com.bubu.agentworkspace.domain.model

/**
 * Group-chat collaboration modes (v1.2, Group B item 5; Diehao /
 * Multi-Agent-Account-Manager concept, adapted to this codebase).
 *
 * One shared domain model for all four modes:
 *   - COMMANDER: a commander agent breaks the task into sub-tasks,
 *     delegates them in parallel to other agents, collects the
 *     results and summarizes (1–3 rounds, default 2).
 *   - A2A_RELAY: the task passes agent -> agent in a chosen order;
 *     each agent's output becomes the next agent's input.
 *   - PARALLEL: one question to N agents at once; replies are
 *     collected side-by-side with timestamps.
 *   - REVIEW: one agent drafts, a DIFFERENT agent (4-eyes) reviews
 *     it — approve / request-changes with a note; on request-changes
 *     the author revises (max 2 revision rounds), then the result
 *     is recorded.
 *
 * Honesty rules (same as @mention dispatch, Group A item 5):
 * every step goes through the agent's real adapter via
 * [com.bubu.agentworkspace.domain.usecase.AgentDispatch]. A step
 * whose agent has no adapter is recorded FAILED with error
 * "no_adapter" — its output is never invented. A step that fails
 * in A2A stops the chain visibly (remaining steps stay PENDING);
 * in Commander / Parallel the other steps still run and the
 * failure is noted in the summary.
 *
 * Runs + steps are persisted in Room (tables `collaboration_runs` /
 * `collaboration_steps`, Room v4) so they survive rotation/restart.
 * The backend mirrors the same tables (database/migrations/005) and
 * exposes record-keeping endpoints; execution itself is Solo-side
 * because the backend has no per-agent adapter dispatch yet (same
 * as the queue `run_job` placeholder in backend/app/main.py).
 */
enum class CollaborationMode { COMMANDER, A2A_RELAY, PARALLEL, REVIEW }

enum class CollabRunStatus { RUNNING, DONE, FAILED }

enum class CollabStepStatus { PENDING, RUNNING, DONE, FAILED }

data class CollaborationStep(
    val id: String,
    val runId: String,
    /** Agent that produced this step ("" for a commander/system step with no agent). */
    val agentId: String,
    val agentName: String,
    /** Short label, e.g. "decompose", "sub-task 2", "relay 1/3", "draft", "review 2". */
    val label: String,
    val status: CollabStepStatus = CollabStepStatus.PENDING,
    /** The agent's real reply text. Null until the step finishes. Never invented. */
    val output: String? = null,
    /** Short error code only (e.g. "no_adapter", "adapter_error"). Never a key/body. */
    val error: String? = null,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

data class CollaborationRun(
    val id: String,
    val roomId: String,
    val mode: CollaborationMode,
    /** Commander (COMMANDER) or author (REVIEW). Null for relay/parallel. */
    val commanderId: String? = null,
    val task: String,
    /** Delegation rounds (COMMANDER only, 1–3, default 2). */
    val rounds: Int = 2,
    /** Max author revisions (REVIEW only, default 2). */
    val maxRevisions: Int = 2,
    val status: CollabRunStatus = CollabRunStatus.RUNNING,
    /** Final summary / final draft text. Null until the run finishes. */
    val summary: String? = null,
    /** Optional ticket this review is linked to (REVIEW mode). The link
     *  is recorded only — the ticket state is never changed by a run. */
    val ticketId: String? = null,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

/** Rounds for Commander mode: 1–3, default 2 (spec). Out-of-range values are clamped. */
fun clampRounds(rounds: Int): Int = rounds.coerceIn(1, 3)

/**
 * Parses the commander's decomposition reply into sub-tasks.
 * Accepts numbered lines ("1. ...", "2) ...") and bullet lines ("- ...",
 * "* ..."). Lines that match neither are ignored — if nothing parses,
 * the caller fails the run visibly ("commander_no_subtasks") instead
 * of inventing sub-tasks from the raw text.
 */
fun parseSubTasks(text: String): List<String> {
    val numbered = Regex("""^\s*\d+[.)]\s+(.+)$""")
    val bullet = Regex("""^\s*[-*]\s+(.+)$""")
    return text.lines().mapNotNull { line ->
        (numbered.find(line) ?: bullet.find(line))?.groupValues?.getOrNull(1)
            ?.trim()?.takeIf { it.isNotEmpty() }
    }
}

enum class ReviewVerdict { APPROVE, CHANGES, UNCLEAR }

/**
 * Parses a reviewer's verdict from the first line of its reply.
 * The reviewer is instructed to start with APPROVE or CHANGES.
 * UNCLEAR (no verdict word found) is treated by the caller as
 * CHANGES — an unclear review must never count as an approval.
 */
fun parseReviewVerdict(text: String): ReviewVerdict {
    val first = text.lines().firstOrNull { it.isNotBlank() }?.trim()?.uppercase() ?: return ReviewVerdict.UNCLEAR
    return when {
        first.startsWith("CHANGES") || first.contains("REQUEST CHANGES") || first.contains("REQUEST-CHANGES") ->
            ReviewVerdict.CHANGES
        first.startsWith("APPROVE") -> ReviewVerdict.APPROVE
        else -> ReviewVerdict.UNCLEAR
    }
}
