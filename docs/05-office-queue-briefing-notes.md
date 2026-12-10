# Office UI + Ticket Queue + Morning Briefing — Implementation Notes

Source: docs/04-reference-kontenhub-integration.md, built after user approval
("ok do it!!!", 11 Dec 2026 ~00:00 WIB).
Parallel work in progress at the same time: Broadcast + Monitor + Keep-Alive
(another agent). This build touched ONLY new files listed below, plus one
additive model class in an existing new file (RoomMember, see §"Files").
It did NOT edit AppDatabase.kt, OrchestratorService.kt, RemoteApis.kt,
security.py, Broadcast/Monitor/Keep-Alive entities, ViewModels or UseCases.

## Files created

### Android — domain models
- `android/.../domain/model/Ticket.kt` — TicketState machine
  (open→claimed→in_progress→blocked→review→done→stamped, ALLOWED map),
  Ticket, ApprovalPolicy, canApprove (4-eyes), TicketApprover, RoomApprover.
- `android/.../domain/model/Office.kt` — ChannelType, OfficeChannel
  (isDm, coManagerAgentId), MentionTarget/Kind, QuotedMessage,
  ComposerAttachment (FILE max 20 MB / TICKET / TASK), ChatMessage.
- `android/.../domain/model/Queue.kt` — JobQueueItem, JobStatus,
  back-off 1m/5m/15m, max 3 attempts.
- `android/.../domain/model/Briefing.kt` — BriefingSchedule (default
  08:00 WIB, Asia/Jakarta), BriefingData + deterministic render().
- `android/.../domain/model/Knowledge.kt` — KnowledgeEntry
  (roomId null = global, allowAiRead/allowAiAppend, previousBodyMd for
  Undo), KnowledgeInjection (order + 2000-char cap, IDs-only audit).
- `android/.../domain/model/AgentDetail.kt` — AgentDetail aggregate
  (channels/tasks, stats, usage, recent activity, hasServerToken flag;
  the token VALUE is never in this model).

### Android — Room (Solo)
- `android/.../data/local/entity/OfficeEntity.kt` — MessageEntity
  (replyToId), TicketEntity (isQueued/queuedAt flag), TicketApproverEntity,
  RoomApproverEntity, JobQueueEntity, KnowledgeEntryEntity,
  BriefingScheduleEntity, MessageAckEntity.
- `android/.../data/local/dao/OfficeDao.kt` — MessageDao, TicketDao
  (countsByState, oldestBlockedOrReview, doneSince), TicketApproverDao,
  JobQueueDao (nextDue FIFO, requeueStaleRunning), KnowledgeDao,
  BriefingScheduleDao.

### Android — use cases (pure logic)
- `domain/usecase/MentionParser.kt` — @ai (co-manager else Moderator),
  @all (disabled in DM), @channel/@provider, @name (+ @name(provider)
  disambiguation); unresolved = plain text; expandRecipients().
- `domain/usecase/TicketQueueUseCase.kt` — canQueue (REVIEW/IN_PROGRESS
  only, approval-gated), onAttemptFailed (retry vs exhausted),
  canApproveTransition, canDeactivate (owner anti-lockout).
- `domain/usecase/BriefingUseCase.kt` — deterministic briefing from Room counts.
- `domain/usecase/KnowledgeUseCase.kt` — aiAppend guard, humanRewrite
  (confirmation + previousBodyMd), undoRewrite, buildPromptContext.

### Android — UI (Jetpack Compose, Material3, same style as MonitorScreen)
- `ui/office/OfficeViewModel.kt` — channel select, send (same-room quote
  check, 20 MB file check, mention resolution), ack, moveTicket through
  the state-machine guard; +Channel gated to Admin/Moderator.
- `ui/office/ChannelSidebar.kt` — channels + unread badges, DM section,
  "+ Channel" only when allowed.
- `ui/office/ChatComponents.kt` — ChatMessageList/Bubble (quoted bubble,
  tap-to-jump, mention chips, attachments), MentionChip @name(role),
  StickyComposer (File / Ticket / + Task).
- `ui/office/OfficeScreen.kt` — sidebar + Chat / Tasks tabs.
- `ui/office/TaskBoardScreen.kt` — Kanban columns by state; move buttons
  only offer ALLOWED transitions (drag in the full app calls the same
  onMoveTicket — no bypass).
- `ui/agent/AgentDetailViewModel.kt` + `ui/agent/AgentDetailScreen.kt` —
  online/last-seen, Working badge, tasks by state, AI usage, recent
  activity, Remote-only token section (shown once, then cleared),
  self-approve line.

### Android — services (Solo)
- `service/BriefingWorker.kt` — WorkManager periodic worker + pure
  shouldRunToday(timeWib, lastRun, WIB) + enqueue(). See §"Solo briefing".
- `service/QueueWorker.kt` — FIFO worker: startup recovery, oldest due
  job, JobRunner seam, retry/back-off, exhausted → ticket BLOCKED
  (guarded transition). Does NOT touch OrchestratorService.

### Android — remote APIs
- `data/remote/RemoteApisOffice.kt` — OfficeRoomsApi (DM), TicketQueueApi,
  BriefingApi, KnowledgeApi, AgentTokenApi, AgentInboxApi (inbox/ack/
  office ack/discussion read). New interfaces only; RemoteApis.kt untouched.

### Backend — FastAPI + PostgreSQL
- `backend/app/models/office.py` — Ticket, Message (reply_to_id),
  MessageAck, TicketApprover, RoomApprover, JobQueue, KnowledgeEntry,
  BriefingSchedule, AgentToken (hash only), RoomMember, RoomReadState.
- `backend/app/core/ticket_rules.py` — ALLOWED, can_transition,
  can_approve (4-eyes), can_deactivate, can_queue, next_retry_at,
  should_retry. Pure; mirrors Ticket.kt / TicketQueueUseCase.kt.
- `backend/app/core/agent_tokens.py` — generate_token
  (`aw_<slug>_<32 random>`), Argon2 hash/verify, HMAC webhook signature.
- `backend/app/core/briefing.py` — deterministic build_briefing().
- `backend/app/core/knowledge.py` — build_context (injection order),
  ai_append_allowed, ai_append.
- `backend/app/services/queue_worker.py` — asyncio worker: startup
  recovery, next_due_job FIFO, process_one (done/retry/exhausted →
  ticket BLOCKED + audit + WS `ticket.blocked`), run_worker loop.
- `backend/app/services/briefing_service.py` — build_briefing_data (SQL
  counts) + run_briefing (system message + WS `briefing.posted`).
- `backend/app/services/inbox_service.py` — is_online (< 5 min),
  build_inbox {has_work, dms, unread, tasks, revisions}.
- `backend/app/api/office.py` — 17-route router + register_office_routers(app).
  Default-deny via get_current_user / require_role / get_current_agent.
  Endpoints: rooms/dm, tickets/{id}/queue, tickets/{id}/approve,
  rooms/{id}/briefing/run + /briefing/schedule, /knowledge (+append/rewrite),
  agents/{id}/token (+/revoke, /webhook, GET detail), /agent/inbox (+/ack),
  /office/messages/{id}/ack, /discussions/{channel}/read.

### Database
- `database/migrations/002_office_queue_briefing.sql` — ALTERs for rooms
  (channel_type/is_dm/co_manager_agent_id/briefing_*), agents
  (can_self_approve/webhook_url), messages (reply_to_id/mention_target_ids),
  tickets (is_queued/queued_at); new tables room_members, message_acks,
  ticket_approvers, room_approvers, job_queue, knowledge_entries,
  briefing_schedules, agent_tokens, room_read_state. Re-runnable (IF NOT EXISTS).

### Tests
- `backend/tests/test_office_rules.py` — 13 stdlib-unittest tests
  (state machine, 4-eyes, anti-lockout, queue gating, back-off/retry
  limit, briefing render, knowledge injection order + append guard,
  token format/verify, webhook HMAC, inbox has_work, online window).

## Verification actually run (11 Dec 2026 ~00:0x WIB)
- `python3 -m py_compile` on all 9 new backend Python files: OK.
- `python -m unittest discover -s backend/tests -v` in a throwaway venv
  (/tmp/aw-test-venv, sqlalchemy 2.1.10 + argon2-cffi + fastapi + pydantic):
  **13 tests, OK (0.42s).**
- `app.api.office` import check: router has **17 routes**; models import OK.
- `app/models/base.py` already existed (created by the parallel Broadcast
  build) and matches what office.py imports — no overwrite was needed.

## NOT verified / still open (do not claim otherwise)
- **Kotlin not compiled.** No kotlinc/java/gradle on this VM, no Android
  SDK. The Kotlin files follow the existing repo style (MonitorScreen,
  BroadcastEntity) but have not been through the compiler.
- **WorkManager dependency missing.** BriefingWorker/QueueWorker use
  `androidx.work.*`, but `android/app/build.gradle.kts` does not list it
  yet. Add `implementation("androidx.work:work-runtime-ktx:2.9.0")`.
  I did not edit build.gradle.kts (shared file, another agent's area).
- **Shared-file TODO (merge after the Broadcast build lands):**
  1. `AppDatabase.kt`: register MessageEntity, TicketEntity,
     TicketApproverEntity, RoomApproverEntity, JobQueueEntity,
     KnowledgeEntryEntity, BriefingScheduleEntity, MessageAckEntity +
     MessageDao/TicketDao/TicketApproverDao/JobQueueDao/KnowledgeDao/
     BriefingScheduleDao; bump version 1 → 2; add a Room Migration
     (no destructive fallback — data must survive).
  2. `AgentEntity.kt` (rooms/agents tables): add to RoomEntity
     `channelType, isDm, coManagerAgentId, briefingEnabled, briefingTimeWib`;
     add to AgentEntity `canSelfApprove: Boolean = false`,
     `webhookUrl: String? = null`. (TicketEntity.isQueued already lives
     in the new table; if a shared ticket table appears instead, move the
     flag there and delete the duplicate.)
  3. Hilt: no DI module exists yet in the repo. OfficeViewModel /
     AgentDetailViewModel take DAOs by constructor; QueueWorker and
     BriefingWorker need a Hilt WorkerFactory (or manual construction)
     to receive DAOs + JobRunner. The BriefingWorker shell currently
     returns success without building the briefing — the DAO call must
     be wired in the Hilt-injected subclass.
  4. `backend/app/main.py` (if the Broadcast build creates it): call
     `register_office_routers(app)`, wire `set_session_factory`,
     `set_agent_token_verifier`, `set_event_emitter`, and start
     `queue_worker.run_worker` once in the lifespan. I deliberately did
     NOT create main.py — two agents creating it would collide.
  5. `security.py` token verifier: the app must wire a verifier that
     distinguishes human session tokens (kind="human") from agent tokens
     (kind="agent", agent id) — `get_current_agent` in api/office.py
     relies on `user["kind"] == "agent"`.
- **DM idempotency SQL** (api/office.py create_dm): the current query
  finds rooms containing both members; the full app must also confirm
  the room is_dm and has no third member before reusing it.
- **Agent detail full assembly**: GET /agents/{id} currently returns
  has_server_token + a note; channels/tasks/usage/activity aggregation
  from the agents/tickets/usage tables is a follow-up once those tables
  exist in one place.
- **Webhook persistence**: POST /agents/{id}/webhook validates https and
  returns the URL; persisting it onto the agents row belongs to the
  agents module that owns that table.
- **Solo briefing exact alarm**: WorkManager periodic (1h) + shouldRunToday
  is implemented; the exact-alarm path (AlarmManager.setExactAndAllowWhileIdle)
  for precise WIB times is a documented follow-up.
- **QueueWorker audit/WS emit on exhaustion**: the ticket→BLOCKED state
  change is applied; the audit row + WS `ticket.blocked` emit from the
  Solo side is wired through OrchestratorService integration (owned by
  the parallel build — do not duplicate it here).
- **Signing key policy (MEMORY.md, 11 Dec ~00:01 WIB):** release keystore
  must stay the SAME for v1/v2/v3, never regenerated, never in Git
  (repo is Public MIT), password not recorded anywhere. This build
  creates no keystore, touches no signing config, and does not change
  the package name (`com.bubu.agentworkspace`, already fixed in
  build.gradle.kts). Policy doc: docs/06-signing-key-policy.md.

## Decisions (for the parent agent)
- Queued stays a flag, not a state — the existing state machine is untouched.
- DM is a Room (is_dm), not a separate system; Broadcast/@all disabled in DM.
- Agent tokens are `aw_…`, not KontenHub's `kh_…`, shown once, Argon2-hashed.
- Briefing is deterministic; no LLM call in MVP, no invented numbers.
- No YouTube/Facebook, NAS, Telegram, or Node.js code was copied or added.
