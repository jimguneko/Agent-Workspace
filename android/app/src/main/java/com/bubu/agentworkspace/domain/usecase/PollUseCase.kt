package com.bubu.agentworkspace.domain.usecase

import com.bubu.agentworkspace.data.local.dao.PollDao
import com.bubu.agentworkspace.data.local.entity.PollEntity
import com.bubu.agentworkspace.data.local.entity.PollVoteEntity
import com.bubu.agentworkspace.domain.model.Agent
import com.bubu.agentworkspace.domain.model.PollStatus
import com.bubu.agentworkspace.domain.model.parseVoteIndex
import com.bubu.agentworkspace.domain.model.validatePoll
import java.util.UUID

/**
 * Polls (v1.2, Group B item 11).
 *
 * - Create: question + 2–5 options, optional close time. Validated
 *   ([validatePoll]); invalid input is rejected, never stored half-way.
 * - Human vote: one vote per human, changeable until close (REPLACE
 *   on the (pollId, voterId) key). A vote on a closed poll is rejected
 *   with "poll_closed".
 * - Agent vote: dispatched to the agent's real adapter via
 *   [AgentDispatch] with a prompt that asks for exactly "VOTE:<n>"
 *   (1-based option number). No adapter -> [AgentVoteResult.NoAdapter]
 *   and NO vote is recorded. An unparseable reply -> [AgentVoteResult.Unparseable]
 *   and no vote is recorded. A valid reply records one agent vote
 *   (changeable by asking again until close).
 * - Close: sets status CLOSED; the poll becomes read-only.
 *
 * Every write is audited (poll.created / poll.vote / poll.agent_vote /
 * poll.closed) with ids only — never the question or option text.
 *
 * Provided as a @Singleton by AppModule (no @Inject constructor here
 * on purpose — the provider is the single binding).
 */
class PollUseCase(
    private val pollDao: PollDao,
    private val agentDispatch: AgentDispatch,
    private val auditLogger: AuditLogger,
) {
    sealed interface VoteOutcome {
        data object Voted : VoteOutcome
        data class Rejected(val reason: String) : VoteOutcome
    }

    sealed interface AgentVoteResult {
        /** The vote was recorded (option index, 0-based). */
        data class Voted(val optionIndex: Int) : AgentVoteResult
        /** The agent has no working adapter — no vote recorded. */
        data object NoAdapter : AgentVoteResult
        /** The adapter answered but the reply carried no valid VOTE:<n>. */
        data object Unparseable : AgentVoteResult
        data class Failed(val error: String) : AgentVoteResult
    }

    /** Creates a poll; returns the poll id, or null + [reason] when invalid. */
    suspend fun createPoll(
        roomId: String,
        question: String,
        options: List<String>,
        createdById: String,
        closesAtMillis: Long? = null,
    ): Pair<String?, String?> {
        val now = System.currentTimeMillis()
        validatePoll(question, options, closesAtMillis, now)?.let { return null to it }
        val clean = options.map { it.trim().replace("\n", " ") }.filter { it.isNotEmpty() }
        val poll = PollEntity(
            id = UUID.randomUUID().toString(),
            roomId = roomId,
            question = question.trim(),
            optionsJoined = clean.joinToString("\n"),
            createdById = createdById,
            closesAtMillis = closesAtMillis,
            status = PollStatus.OPEN.name,
            createdAtMillis = now,
        )
        pollDao.insertPoll(poll)
        auditLogger.log("poll.created", createdById, poll.id, "poll", "options=${clean.size}")
        return poll.id to null
    }

    /** Human vote (tap in the UI). Changeable until close. */
    suspend fun vote(poll: PollEntity, voterId: String, optionIndex: Int): VoteOutcome {
        if (poll.status == PollStatus.CLOSED.name ||
            (poll.closesAtMillis != null && System.currentTimeMillis() >= poll.closesAtMillis)
        ) {
            return VoteOutcome.Rejected("poll_closed")
        }
        if (optionIndex !in poll.options().indices) return VoteOutcome.Rejected("bad_option")
        pollDao.insertVote(
            PollVoteEntity(
                pollId = poll.id,
                voterId = voterId,
                voterType = "human",
                optionIndex = optionIndex,
                votedAtMillis = System.currentTimeMillis(),
            ),
        )
        auditLogger.log("poll.vote", voterId, poll.id, "poll", "option=$optionIndex")
        return VoteOutcome.Voted
    }

    /**
     * Asks one agent to vote. The prompt lists the options numbered
     * 1..N and asks for exactly "VOTE:<n>".
     */
    suspend fun askAgentToVote(poll: PollEntity, agent: Agent): AgentVoteResult {
        if (poll.status == PollStatus.CLOSED.name ||
            (poll.closesAtMillis != null && System.currentTimeMillis() >= poll.closesAtMillis)
        ) {
            return AgentVoteResult.Failed("poll_closed")
        }
        val options = poll.options()
        val numbered = options.mapIndexed { index, option -> "${index + 1}. $option" }.joinToString("\n")
        val outcome = agentDispatch.dispatch(
            agent.id,
            poll.roomId,
            "",
            "Poll: ${poll.question}\nOptions:\n$numbered\n\nReply with exactly VOTE:<number> using the option NUMBER shown (1-based), nothing else.",
        )
        return when (outcome) {
            is AgentDispatch.Result.Delivered -> {
                val index = parseVoteIndex(outcome.text ?: "", options.size)
                    ?: return AgentVoteResult.Unparseable
                pollDao.insertVote(
                    PollVoteEntity(
                        pollId = poll.id,
                        voterId = agent.id,
                        voterType = "agent",
                        optionIndex = index,
                        votedAtMillis = System.currentTimeMillis(),
                    ),
                )
                auditLogger.log("poll.agent_vote", agent.id, poll.id, "poll", "option=$index")
                AgentVoteResult.Voted(index)
            }
            is AgentDispatch.Result.NoAdapter -> {
                auditLogger.log("poll.agent_vote", agent.id, poll.id, "poll", "no_adapter")
                AgentVoteResult.NoAdapter
            }
            is AgentDispatch.Result.Failed -> AgentVoteResult.Failed(outcome.error)
        }
    }

    /** Closes a poll; it becomes read-only. */
    suspend fun closePoll(poll: PollEntity, actorId: String) {
        if (poll.status == PollStatus.CLOSED.name) return
        pollDao.updatePoll(poll.copy(status = PollStatus.CLOSED.name))
        auditLogger.log("poll.closed", actorId, poll.id, "poll", "")
    }
}
