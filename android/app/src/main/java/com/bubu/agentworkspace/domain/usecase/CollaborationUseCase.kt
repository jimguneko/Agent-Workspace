package com.bubu.agentworkspace.domain.usecase

import com.bubu.agentworkspace.data.local.dao.CollaborationDao
import com.bubu.agentworkspace.data.local.dao.MessageDao
import com.bubu.agentworkspace.data.local.entity.CollaborationRunEntity
import com.bubu.agentworkspace.data.local.entity.CollaborationStepEntity
import com.bubu.agentworkspace.data.local.entity.MessageEntity
import com.bubu.agentworkspace.domain.model.Agent
import com.bubu.agentworkspace.domain.model.CollabRunStatus
import com.bubu.agentworkspace.domain.model.CollabStepStatus
import com.bubu.agentworkspace.domain.model.CollaborationMode
import com.bubu.agentworkspace.domain.model.ReviewVerdict
import com.bubu.agentworkspace.domain.model.clampRounds
import com.bubu.agentworkspace.domain.model.parseReviewVerdict
import com.bubu.agentworkspace.domain.model.parseSubTasks
import java.util.UUID
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * Group-chat collaboration modes (v1.2, Group B item 5).
 *
 * Every step is dispatched through [AgentDispatch] — the agent's real
 * adapter, with the knowledge-injected prompt (PromptBuilder) and the
 * Working badge held. A step with no adapter is recorded FAILED with
 * error "no_adapter" and (in A2A) stops the chain visibly; no reply
 * is ever invented. Step outputs and the final summary are also
 * posted as messages in the room, so the collaboration is visible
 * in the Chat tab as well as in the Collaborate tab.
 *
 * Run semantics per mode:
 * - COMMANDER: decompose -> delegate sub-tasks in parallel -> collect
 *   -> commander summarizes. Repeated for [rounds] (1–3, default 2);
 *   round N+1 continues from round N's summary. A failed delegate
 *   step does not stop the round — the summary notes it. The run is
 *   DONE when a summary is produced, FAILED when the commander itself
 *   cannot answer or its reply parses into no sub-tasks.
 * - A2A_RELAY: sequential; each agent's output is the next agent's
 *   input. Any failed step stops the chain — later steps are never
 *   created, the run is FAILED and the summary says where it stopped.
 * - PARALLEL: all agents are asked at once (coroutines); each step
 *   settles DONE/FAILED independently. The run is DONE when every
 *   step has settled, with failures listed in the summary.
 * - REVIEW: author drafts -> a DIFFERENT agent reviews (4-eyes;
 *   reviewer == author is recorded as a FAILED run, never allowed).
 *   Verdict is parsed from the reviewer's first line (APPROVE /
 *   CHANGES; unclear counts as CHANGES, never as approval). On
 *   CHANGES the author revises (max [maxRevisions], default 2) and
 *   the reviewer re-reviews. The result is recorded in the run;
 *   a linked ticket ([ticketId]) is never state-changed by a run.
 *
 * Provided as a @Singleton by AppModule (no @Inject constructor here
 * on purpose — the provider is the single binding).
 */
class CollaborationUseCase(
    private val agentDispatch: AgentDispatch,
    private val collaborationDao: CollaborationDao,
    private val messageDao: MessageDao,
    private val auditLogger: AuditLogger,
) {
    companion object {
        const val DEFAULT_ROUNDS = 2
        const val DEFAULT_MAX_REVISIONS = 2
    }

    // ------------------------------------------------------------------
    // Commander Delegation
    // ------------------------------------------------------------------

    /**
     * Commander Delegation. [delegates] must be non-empty and must not
     * contain the commander (the commander decomposes + summarizes, it
     * does not do sub-tasks). Returns the run id.
     */
    suspend fun runCommander(
        roomId: String,
        commander: Agent,
        delegates: List<Agent>,
        task: String,
        rounds: Int = DEFAULT_ROUNDS,
    ): String {
        require(task.isNotBlank()) { "task must not be blank" }
        require(delegates.isNotEmpty()) { "commander needs at least one delegate" }
        val workers = delegates.filter { it.id != commander.id }
        require(workers.isNotEmpty()) { "delegates must not be only the commander" }
        val totalRounds = clampRounds(rounds)
        val run = newRun(roomId, CollaborationMode.COMMANDER, task, totalRounds, commander.id)
        var currentTask = task
        var lastSummary: String? = null
        for (round in 1..totalRounds) {
            // 1. Commander decomposes the task into numbered sub-tasks.
            val decomposeStep = addStep(run.id, commander, "decompose (round $round/$totalRounds)")
            val decompose = dispatch(commander, roomId, COMMANDER_DECOMPOSE_ROLE, currentTask)
            val subTasks = when (decompose) {
                is AgentDispatch.Result.Delivered -> {
                    val parsed = parseSubTasks(decompose.text ?: "")
                    if (parsed.isEmpty()) {
                        finishStep(decomposeStep, CollabStepStatus.FAILED, decompose.text, "commander_no_subtasks")
                        return failRun(run, "commander produced no sub-tasks in round $round")
                    }
                    finishStep(decomposeStep, CollabStepStatus.DONE, decompose.text)
                    parsed
                }
                is AgentDispatch.Result.NoAdapter -> {
                    finishStep(decomposeStep, CollabStepStatus.FAILED, null, "no_adapter")
                    return failRun(run, "commander ${commander.name} has no working adapter")
                }
                is AgentDispatch.Result.Failed -> {
                    finishStep(decomposeStep, CollabStepStatus.FAILED, null, decompose.error)
                    return failRun(run, "commander failed: ${decompose.error}")
                }
            }
            // 2. Delegate the sub-tasks in parallel (round-robin over workers).
            val results: List<Pair<CollaborationStepEntity, AgentDispatch.Result>> = coroutineScope {
                subTasks.mapIndexed { index, subTask ->
                    async {
                        val worker = workers[index % workers.size]
                        val step = addStep(run.id, worker, "sub-task ${index + 1} (round $round/$totalRounds)")
                        step to dispatch(worker, roomId, "", subTask)
                    }
                }.awaitAll()
            }
            val collected = StringBuilder()
            for ((step, outcome) in results) {
                when (outcome) {
                    is AgentDispatch.Result.Delivered -> {
                        finishStep(step, CollabStepStatus.DONE, outcome.text)
                        postAgentMessage(roomId, step, outcome.text ?: "(no text)")
                        collected.append("— ${step.agentName}: ${outcome.text ?: ""}\n")
                    }
                    is AgentDispatch.Result.NoAdapter -> {
                        finishStep(step, CollabStepStatus.FAILED, null, "no_adapter")
                        postSystemMessage(roomId, "no_adapter — agent ${step.agentName} has no working adapter")
                        collected.append("— ${step.agentName}: FAILED (no_adapter)\n")
                    }
                    is AgentDispatch.Result.Failed -> {
                        finishStep(step, CollabStepStatus.FAILED, null, outcome.error)
                        postSystemMessage(roomId, "agent ${step.agentName} failed: ${outcome.error}")
                        collected.append("— ${step.agentName}: FAILED (${outcome.error})\n")
                    }
                }
            }
            // 3. Commander summarizes the collected results.
            val summaryStep = addStep(run.id, commander, "summary (round $round/$totalRounds)")
            val summary = dispatch(
                commander, roomId, COMMANDER_SUMMARY_ROLE,
                "Original task: $task\n\nSub-task results:\n$collected",
            )
            when (summary) {
                is AgentDispatch.Result.Delivered -> {
                    finishStep(summaryStep, CollabStepStatus.DONE, summary.text)
                    lastSummary = summary.text
                }
                is AgentDispatch.Result.NoAdapter -> {
                    finishStep(summaryStep, CollabStepStatus.FAILED, null, "no_adapter")
                    return failRun(run, "commander ${commander.name} has no working adapter")
                }
                is AgentDispatch.Result.Failed -> {
                    finishStep(summaryStep, CollabStepStatus.FAILED, null, summary.error)
                    return failRun(run, "commander summary failed: ${summary.error}")
                }
            }
            currentTask = "Previous summary:\n$lastSummary\n\nContinue and refine the original task: $task"
        }
        val finalSummary = lastSummary ?: ""
        finishRun(run, CollabRunStatus.DONE, finalSummary)
        postAgentMessage(roomId, commander.id, commander.name, finalSummary)
        auditLogger.log("collab.done", commander.id, run.id, "collaboration", "commander rounds=$totalRounds")
        return run.id
    }

    // ------------------------------------------------------------------
    // A2A Relay
    // ------------------------------------------------------------------

    /** Sequential handoff. [agentsInOrder] must hold at least 2 agents. Returns the run id. */
    suspend fun runRelay(roomId: String, agentsInOrder: List<Agent>, task: String): String {
        require(task.isNotBlank()) { "task must not be blank" }
        require(agentsInOrder.size >= 2) { "relay needs at least 2 agents" }
        val run = newRun(roomId, CollaborationMode.A2A_RELAY, task, 1)
        var currentInput = task
        for ((index, agent) in agentsInOrder.withIndex()) {
            val step = addStep(run.id, agent, "relay ${index + 1}/${agentsInOrder.size}")
            val outcome = dispatch(agent, roomId, RELAY_ROLE, currentInput)
            when (outcome) {
                is AgentDispatch.Result.Delivered -> {
                    finishStep(step, CollabStepStatus.DONE, outcome.text)
                    postAgentMessage(roomId, step, outcome.text ?: "(no text)")
                    currentInput = outcome.text ?: ""
                }
                is AgentDispatch.Result.NoAdapter -> {
                    finishStep(step, CollabStepStatus.FAILED, null, "no_adapter")
                    postSystemMessage(roomId, "no_adapter — agent ${agent.name} has no working adapter; relay stopped at step ${index + 1}")
                    return failRun(run, "relay stopped at step ${index + 1} (${agent.name}): no_adapter")
                }
                is AgentDispatch.Result.Failed -> {
                    finishStep(step, CollabStepStatus.FAILED, null, outcome.error)
                    postSystemMessage(roomId, "agent ${agent.name} failed: ${outcome.error}; relay stopped at step ${index + 1}")
                    return failRun(run, "relay stopped at step ${index + 1} (${agent.name}): ${outcome.error}")
                }
            }
        }
        finishRun(run, CollabRunStatus.DONE, currentInput)
        auditLogger.log("collab.done", agentsInOrder.first().id, run.id, "collaboration", "relay steps=${agentsInOrder.size}")
        return run.id
    }

    // ------------------------------------------------------------------
    // Parallel Discussion
    // ------------------------------------------------------------------

    /** One question to N agents at once. Returns the run id. */
    suspend fun runParallel(roomId: String, agents: List<Agent>, question: String): String {
        require(question.isNotBlank()) { "question must not be blank" }
        require(agents.isNotEmpty()) { "parallel discussion needs at least 1 agent" }
        val run = newRun(roomId, CollaborationMode.PARALLEL, question, 1)
        val results: List<Pair<CollaborationStepEntity, AgentDispatch.Result>> = coroutineScope {
            agents.map { agent ->
                async {
                    val step = addStep(run.id, agent, "reply")
                    step to dispatch(agent, roomId, "", question)
                }
            }.awaitAll()
        }
        val digest = StringBuilder()
        var failed = 0
        for ((step, outcome) in results) {
            when (outcome) {
                is AgentDispatch.Result.Delivered -> {
                    finishStep(step, CollabStepStatus.DONE, outcome.text)
                    postAgentMessage(roomId, step, outcome.text ?: "(no text)")
                    digest.append("— ${step.agentName}: ${(outcome.text ?: "").take(300)}\n")
                }
                is AgentDispatch.Result.NoAdapter -> {
                    finishStep(step, CollabStepStatus.FAILED, null, "no_adapter")
                    postSystemMessage(roomId, "no_adapter — agent ${step.agentName} has no working adapter")
                    digest.append("— ${step.agentName}: FAILED (no_adapter)\n")
                    failed++
                }
                is AgentDispatch.Result.Failed -> {
                    finishStep(step, CollabStepStatus.FAILED, null, outcome.error)
                    postSystemMessage(roomId, "agent ${step.agentName} failed: ${outcome.error}")
                    digest.append("— ${step.agentName}: FAILED (${outcome.error})\n")
                    failed++
                }
            }
        }
        val summary = "Parallel discussion: ${results.size} replies requested, $failed failed.\n$digest"
        finishRun(run, CollabRunStatus.DONE, summary)
        postSystemMessage(roomId, summary)
        auditLogger.log("collab.done", agents.first().id, run.id, "collaboration", "parallel agents=${agents.size} failed=$failed")
        return run.id
    }

    // ------------------------------------------------------------------
    // Review Flow (4-eyes)
    // ------------------------------------------------------------------

    /**
     * Draft -> review -> (revise -> re-review, max [maxRevisions]).
     * [reviewer] must differ from [author]; same agent is recorded as
     * a FAILED run ("reviewer_must_differ"), never allowed through.
     * Returns the run id.
     */
    suspend fun runReview(
        roomId: String,
        author: Agent,
        reviewer: Agent,
        task: String,
        ticketId: String? = null,
        maxRevisions: Int = DEFAULT_MAX_REVISIONS,
    ): String {
        require(task.isNotBlank()) { "task must not be blank" }
        val run = newRun(roomId, CollaborationMode.REVIEW, task, 1, author.id, maxRevisions, ticketId)
        if (reviewer.id == author.id) {
            val step = addStep(run.id, reviewer, "review 1")
            finishStep(step, CollabStepStatus.FAILED, null, "reviewer_must_differ")
            return failRun(run, "reviewer must be a different agent from the author (4-eyes)")
        }
        // 1. Author drafts.
        val draftStep = addStep(run.id, author, "draft")
        val draftOutcome = dispatch(author, roomId, "", task)
        var draft = when (draftOutcome) {
            is AgentDispatch.Result.Delivered -> {
                finishStep(draftStep, CollabStepStatus.DONE, draftOutcome.text)
                postAgentMessage(roomId, draftStep, draftOutcome.text ?: "(no text)")
                draftOutcome.text ?: ""
            }
            is AgentDispatch.Result.NoAdapter -> {
                finishStep(draftStep, CollabStepStatus.FAILED, null, "no_adapter")
                return failRun(run, "author ${author.name} has no working adapter")
            }
            is AgentDispatch.Result.Failed -> {
                finishStep(draftStep, CollabStepStatus.FAILED, null, draftOutcome.error)
                return failRun(run, "author failed: ${draftOutcome.error}")
            }
        }
        // 2. Review (+ revise + re-review, max [maxRevisions] revisions).
        var revisions = 0
        var reviewNumber = 1
        while (true) {
            val reviewStep = addStep(run.id, reviewer, "review $reviewNumber")
            val reviewOutcome = dispatch(
                reviewer, roomId, REVIEWER_ROLE,
                "Draft to review:\n$draft",
            )
            val verdict: ReviewVerdict
            val note: String
            when (reviewOutcome) {
                is AgentDispatch.Result.Delivered -> {
                    finishStep(reviewStep, CollabStepStatus.DONE, reviewOutcome.text)
                    verdict = parseReviewVerdict(reviewOutcome.text ?: "")
                    note = (reviewOutcome.text ?: "").take(1000)
                }
                is AgentDispatch.Result.NoAdapter -> {
                    finishStep(reviewStep, CollabStepStatus.FAILED, null, "no_adapter")
                    return failRun(run, "reviewer ${reviewer.name} has no working adapter")
                }
                is AgentDispatch.Result.Failed -> {
                    finishStep(reviewStep, CollabStepStatus.FAILED, null, reviewOutcome.error)
                    return failRun(run, "reviewer failed: ${reviewOutcome.error}")
                }
            }
            when (verdict) {
                ReviewVerdict.APPROVE -> {
                    val summary = "Approved by ${reviewer.name} after $revisions revision(s).\nNote: $note\n\nFinal draft:\n$draft"
                    finishRun(run, CollabRunStatus.DONE, summary)
                    postSystemMessage(roomId, summary)
                    auditLogger.log("collab.done", author.id, run.id, "collaboration", "review approved revisions=$revisions")
                    return run.id
                }
                ReviewVerdict.CHANGES, ReviewVerdict.UNCLEAR -> {
                    if (revisions >= maxRevisions) {
                        val summary = "Changes requested by ${reviewer.name} after $maxRevisions revision(s) — recorded, not approved.\nNote: $note\n\nFinal draft:\n$draft"
                        finishRun(run, CollabRunStatus.DONE, summary)
                        postSystemMessage(roomId, summary)
                        auditLogger.log("collab.done", author.id, run.id, "collaboration", "review changes-requested revisions=$revisions")
                        return run.id
                    }
                    revisions++
                    val reviseStep = addStep(run.id, author, "revision $revisions")
                    val reviseOutcome = dispatch(
                        author, roomId, "",
                        "Revise this draft per the reviewer's note:\n$note\n\nDraft:\n$draft",
                    )
                    when (reviseOutcome) {
                        is AgentDispatch.Result.Delivered -> {
                            finishStep(reviseStep, CollabStepStatus.DONE, reviseOutcome.text)
                            postAgentMessage(roomId, reviseStep, reviseOutcome.text ?: "(no text)")
                            draft = reviseOutcome.text ?: draft
                        }
                        is AgentDispatch.Result.NoAdapter -> {
                            finishStep(reviseStep, CollabStepStatus.FAILED, null, "no_adapter")
                            return failRun(run, "author ${author.name} has no working adapter")
                        }
                        is AgentDispatch.Result.Failed -> {
                            finishStep(reviseStep, CollabStepStatus.FAILED, null, reviseOutcome.error)
                            return failRun(run, "author revision failed: ${reviseOutcome.error}")
                        }
                    }
                    reviewNumber++
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private fun dispatch(agent: Agent, roomId: String?, rolePrompt: String, userMessage: String) =
        // AgentDispatch holds the Working badge + injects knowledge;
        // it is a suspend fun, so callers must be in a coroutine (all
        // run* methods are suspend).
        agentDispatch

    private suspend fun dispatch(agent: Agent, roomId: String?, rolePrompt: String, userMessage: String) =
        agentDispatch.dispatch(agent.id, roomId, rolePrompt, userMessage)

    private suspend fun newRun(
        roomId: String,
        mode: CollaborationMode,
        task: String,
        rounds: Int,
        commanderId: String? = null,
        maxRevisions: Int = DEFAULT_MAX_REVISIONS,
        ticketId: String? = null,
    ): CollaborationRunEntity {
        val now = System.currentTimeMillis()
        val run = CollaborationRunEntity(
            id = UUID.randomUUID().toString(),
            roomId = roomId,
            mode = mode.name,
            commanderId = commanderId,
            task = task,
            rounds = rounds,
            maxRevisions = maxRevisions,
            status = CollabRunStatus.RUNNING.name,
            ticketId = ticketId,
            createdAtMillis = now,
            updatedAtMillis = now,
        )
        collaborationDao.insertRun(run)
        auditLogger.log("collab.started", commanderId ?: "owner", run.id, "collaboration", mode.name.lowercase())
        return run
    }

    private suspend fun addStep(runId: String, agent: Agent, label: String): CollaborationStepEntity {
        val now = System.currentTimeMillis()
        val step = CollaborationStepEntity(
            id = UUID.randomUUID().toString(),
            runId = runId,
            agentId = agent.id,
            agentName = agent.name,
            label = label,
            status = CollabStepStatus.RUNNING.name,
            createdAtMillis = now,
            updatedAtMillis = now,
        )
        collaborationDao.insertStep(step)
        return step
    }

    private suspend fun finishStep(
        step: CollaborationStepEntity,
        status: CollabStepStatus,
        output: String?,
        error: String? = null,
    ) {
        collaborationDao.updateStep(
            step.copy(status = status.name, output = output, error = error, updatedAtMillis = System.currentTimeMillis()),
        )
        if (status == CollabStepStatus.FAILED) {
            auditLogger.log("collab.step_failed", step.agentId, step.runId, "collaboration", "${step.label}: ${error ?: "failed"}")
        }
    }

    private suspend fun finishRun(run: CollaborationRunEntity, status: CollabRunStatus, summary: String?): CollaborationRunEntity {
        val done = run.copy(status = status.name, summary = summary, updatedAtMillis = System.currentTimeMillis())
        collaborationDao.updateRun(done)
        return done
    }

    /** Marks the run FAILED, records why in the summary, audits, returns the run id. */
    private suspend fun failRun(run: CollaborationRunEntity, reason: String): String {
        finishRun(run, CollabRunStatus.FAILED, reason)
        auditLogger.log("collab.failed", run.commanderId ?: "owner", run.id, "collaboration", reason.take(140))
        return run.id
    }

    private suspend fun postAgentMessage(roomId: String, step: CollaborationStepEntity, text: String) {
        postAgentMessage(roomId, step.agentId, step.agentName, text)
    }

    private suspend fun postAgentMessage(roomId: String, agentId: String, agentName: String, text: String) {
        messageDao.insert(
            MessageEntity(
                id = UUID.randomUUID().toString(),
                roomId = roomId,
                senderId = agentId,
                senderName = agentName,
                senderType = "agent",
                body = text,
                createdAtMillis = System.currentTimeMillis(),
            ),
        )
    }

    private suspend fun postSystemMessage(roomId: String, text: String) {
        messageDao.insert(
            MessageEntity(
                id = UUID.randomUUID().toString(),
                roomId = roomId,
                senderId = "system",
                senderName = "System",
                senderType = "system",
                body = text,
                createdAtMillis = System.currentTimeMillis(),
            ),
        )
    }

    companion object {
        const val COMMANDER_DECOMPOSE_ROLE =
            "You are the commander agent. Break the task below into a short numbered list of " +
                "sub-tasks, one per line, in the format '1. ...'. Do not do the work yourself, " +
                "only decompose it. Keep each sub-task short and self-contained."
        const val COMMANDER_SUMMARY_ROLE =
            "You are the commander agent. Summarize the sub-task results below into one final " +
                "answer for the original task. Mention any sub-task that failed instead of " +
                "inventing its result."
        const val RELAY_ROLE =
            "You are one agent in a relay chain. Improve and continue the work below — build on " +
                "what the previous agent produced, do not start over, and do not repeat it verbatim."
        const val REVIEWER_ROLE =
            "You are the reviewer (not the author). Review the draft below. Reply with exactly " +
                "one verdict word on the first line — APPROVE or CHANGES — then a short note " +
                "explaining why. Do not rewrite the draft yourself."
    }
}
