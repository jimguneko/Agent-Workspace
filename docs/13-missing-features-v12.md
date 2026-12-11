# v1.2 — Missing Features, Group A (11 Des 2026)

Group A of the v1.2 feature batch. Groups B and C append below with
their own `##` sections — do not overwrite this section.

Scope reminder: Solo/Remote isolation, ticket state machine
(open→claimed→in_progress→blocked→review→done→stamped), package
`com.bubu.agentworkspace`, and the signing-key policy (docs/06 —
release keystore NOT created) are untouched. Nothing here is faked:
every "Done" below names the file:line where it lives, and the only
verification run locally is the backend test suite (Kotlin is
verified by GitHub Actions after push).

Base: local HEAD `4ea20a8` (main, runs 7/9/10 green before this batch).

## Item 1 — Kotlin Build Readiness — Done (no rebuild)

Latest main was already green (runs 7, 9, 10); nothing was rebuilt
locally (no Android SDK on this VM). The only build evidence for this
batch is the Actions run after push — see "Push + Actions" at the end.

## Item 2 — Workflow & Approval Flow — Done

- Workflow labels visible: `TicketState.workflowLabel(isQueued)`
  (`domain/model/Ticket.kt`) — Draft=open, Pending Approval=review,
  Queued=review/in_progress + `isQueued` flag, Posted=done,
  Stamped=stamped. Queued is a flag, NEVER a new state.
  Rendered in the Task Board column headers and per-card
  (`ui/office/TaskBoardScreen.kt`).
- Queue-status view: `ui/office/QueueScreen.kt` — lists all
  `JobQueue` rows with status, attempts/maxAttempts, next retry time,
  last error. Reachable as the "Queue" tab in Office
  (`ui/office/OfficeScreen.kt`, tab 2); data from
  `JobQueueDao.allFlow()` (`data/local/dao/OfficeDao.kt`) via
  `OfficeViewModel` (`ui/office/OfficeViewModel.kt`, `queueItems`).
- Queue action: `OfficeViewModel.queueTicket()` — approval-gated via
  `TicketQueueUseCase.canQueue`, inserts the `JobQueueEntity`, audits
  `ticket.queued`. "Queue" button on REVIEW/IN_PROGRESS cards.
- Approver delegation UI: per-ticket Approvers dialog
  (`TaskBoardScreen.kt`, `ApproversDialog`) — grant/revoke per ticket
  and per room, Admin/Moderator only, audited
  (`approver.granted` / `approver.revoked`). Backend endpoints added
  too (see item 9): GET/POST/DELETE
  `/tickets/{id}/approvers` and `/rooms/{id}/approvers`
  (`backend/app/api/office.py`).
- Self-Approve: per-agent toggle in Agent Detail
  (`ui/agent/AgentDetailScreen.kt`, `onToggleSelfApprove`; wired in
  `MainActivity.kt` `AgentDetailTab` via
  `AgentDao.updateCanSelfApprove`, audited `self_approve.changed`).
  Default FALSE (`AgentEntity.canSelfApprove = false`); the 4-eyes
  rule (`Ticket.canApprove`) still applies — even when enabled, the
  room must also allow self-approve. No owner bypass.

## Item 3 — Shared Knowledge & Brand Rules — Done

- Android UI added (was model + API only): `ui/office/KnowledgeScreen.kt`
  + `ui/office/KnowledgeViewModel.kt` — reachable as the "Knowledge"
  tab in Office (`OfficeScreen.kt`, tab 3). List (room + global),
  create (title/body/global/AI-append flag), AI-guarded append
  (`KnowledgeUseCase.aiAppend` — denied with a reason when
  `allowAiAppend` is false), human rewrite with confirmation +
  Undo via `previousBodyMd`, delete. Every write audited by entry ID.
- Injection order wired into dispatch: new `PromptBuilder`
  (`domain/usecase/PromptBuilder.kt`) loads room knowledge
  (`KnowledgeDao.readableForRoom`) + Global Notebook
  (`KnowledgeDao.globalOnce`, new) and calls
  `KnowledgeUseCase.buildPromptContext` (room knowledge → notebook →
  role prompt → message, 2000-char room cap). Wired into:
  - `BroadcastUseCase` (optional `promptBuilder` + `onKnowledgeInjected`
    hooks, `domain/usecase/BroadcastUseCase.kt`),
  - `@mention` dispatch (`AgentDispatch`, see item 5),
  - queue `JobRunner` (`di/AppModule.kt` `provideJobRunner`).
  Injection is logged by entry ID count only (`knowledge.injected`,
  detail `entries=N`) — never full text.

## Item 4 — Agent Detail — Done

- New Solo audit log: `AuditLogEntity`
  (`data/local/entity/AuditLogEntity.kt`, table `audit_logs`,
  action/actorId/targetId/targetType/detail/createdAtMillis —
  metadata only, never message/prompt text) + `AuditLogDao`
  (`data/local/dao/OfficeDao.kt`) + `AuditLogger`
  (`domain/usecase/AuditLogger.kt`). Registered in Room v3
  (`data/local/AppDatabase.kt`, `MIGRATION_2_3`, version 3).
  Rows are written on ticket transitions, approvals, rejections,
  queueing, queue exhaustion, approver grants/revokes, broadcasts,
  knowledge injection/writes, mention dispatches, self-approve
  changes.
- `AgentDetailTab` (`MainActivity.kt`) now fills:
  - `assignedChannels` honestly — rooms the agent co-manages
    (`coManagerAgentId == agentId`) + rooms of tickets assigned to
    the agent; the UI labels the source
    ("Assigned channels (co-manager + ticket rooms)"). Solo has no
    RoomMember DAO; no membership is invented.
  - `recentActivity` — last 10 audit rows for the agent (actor or
    target), rendered `action — detail — date`.
  - `avgOpenToDoneMillis` — real query (see item 7).
  - Token + webhook section unchanged (Remote-only).
- Online status + last seen unchanged; Working/Waiting badge added
  (see item 8).

## Item 5 — @name mention routing — Done

- `MentionParser.expandRecipients` is now actually used:
  `OfficeViewModel.sendMessage()` resolves mentions (Solo members =
  caller members + all registered agents, so @name resolves in Solo),
  then dispatches to ONLY the mentioned agents via the new
  `AgentDispatch` (`domain/usecase/AgentDispatch.kt`).
- Dispatch: adapter present → knowledge-injected prompt, Working
  badge held, agent reply inserted as an `agent` message (reply text
  now returned: `AdapterResult.text`, new field in
  `ai/adapter/AgentAdapter.kt`, populated by `OpenAiAdapter.kt` from
  `choices[0].message.content`); no adapter → a visible system
  message `no_adapter — agent <name> has no working adapter`,
  never a pretended delivery; failure → visible
  `agent <name> failed: <code>` system message. Every dispatch is
  audited (`mention.dispatch`, result code only).
- @ai → co-manager else Moderator agent (parser, unchanged);
  @all disabled in DM (parser, unchanged, enforced in `sendMessage`
  via `isDm`). @all/@channel fan-out is capped at 10 agent
  recipients (same cap as Broadcast).

## Item 6 — Approval Permissions UI — Done

- Approve/Reject buttons on REVIEW tickets in the Task Board
  (`TaskBoardScreen.kt`), with a note field. Gated in
  `OfficeViewModel.approveTicket()` / `rejectTicket()`: role
  ADMIN/MODERATOR/REVIEWER or delegated approver (ticket or room) +
  4-eyes via `TicketQueueUseCase.canApproveTransition`
  (self-approval blocked unless `can_self_approve` and the room
  allows it). Approve: REVIEW→DONE + `completedAtMillis` stamped +
  queued flag cleared; Reject: REVIEW→IN_PROGRESS. Decision + note
  audited (`ticket.approved` / `ticket.rejected`, note ≤140 chars).
- Backend endpoint `POST /tickets/{id}/approve` verified and wired:
  it now reads the agent's `can_self_approve` from the agents table
  when the caller is an agent (was hardcoded `False`), and stamps
  `completed_at` (`backend/app/api/office.py`,
  `backend/app/models/office.py`, migration
  `database/migrations/004_v12_approvers_completed.sql`).

## Item 7 — Team Activity Statistics — Done

- Monitor already showed tickets-per-agent usage and avg response
  (`MonitorUseCase` aggregates `AgentUsage.avgResponseMillis`).
  Added per agent (`ui/monitor/MonitorViewModel.kt`,
  `ui/monitor/MonitorScreen.kt`, `MonitorSummary` in
  `domain/model/AgentUsage.kt`):
  - tickets completed (DONE/STAMPED, `TicketDao.completedCountForAssignee`),
  - avg open→done (`TicketDao.avgOpenToDoneMillis`, new query).
- `completedAtMillis` added to `TicketEntity`
  (`data/local/entity/OfficeEntity.kt`) + domain `Ticket`
  (`domain/model/Ticket.kt`) + Room v3 migration
  (`MIGRATION_2_3`); set on every transition to DONE
  (`OfficeViewModel.moveTicket` / `approveTicket`, queue
  `JobRunner`). Backend `Ticket.completed_at` added too (see item 6).
- "—" is shown when there is no data (no completed ticket with a
  timestamp); no number is ever invented. Same in Agent Detail
  (`AgentDetailScreen.kt`).

## Item 8 — Working Status Indicator — Done

- New `WorkingTracker` (`domain/usecase/WorkingTracker.kt`,
  `@Singleton` via `AppModule`): `StateFlow<Set<String>> working`
  + `StateFlow<Map<String, Long>> waiting`, `track()` marks working
  around a call and always clears it in `finally`.
- Set around every adapter invocation: `BroadcastUseCase` (via
  optional `workingTracker`), `AgentDispatch` (used by @mention
  dispatch), queue `JobRunner` (`AppModule`).
- Pulsing "● Working" badge: Dashboard agent cards
  (`ui/dashboard/DashboardScreen.kt` + `DashboardViewModel.kt`
  `workingAgentIds`) and Agent Detail (`AgentDetailScreen.kt`,
  `isWorking` from `MainActivity`).
- "Waiting:": set when an agent is @-mentioned, cleared when its
  dispatch finishes (`OfficeViewModel` + `WorkingTracker.waiting`);
  shown above the Office chat tab and as "● Waiting" in Agent Detail.

## Item 9 — Security (item 19) — Done

- Default-deny + Bearer auth verified still holding after the
  changes: every route in `backend/app/api/office.py` (incl. the 6
  new approver endpoints) depends on `get_current_user` /
  `require_role`; the only public endpoints remain `GET /health`
  and `POST /auth/room/join` (the latter is not in this repo's
  routers — see `backend/app/main.py` docstring).
- New backend tests: `backend/tests/test_approvers.py` — 7 tests:
  401 without token on all 6 new endpoints; 403 for a MEMBER token
  on grant/revoke; grant/list/revoke round-trips (ticket + room,
  idempotent grant, 404 on unknown ticket/room and on double
  revoke); approve stamps `completed_at`; self-approve is 403.
- Backend test suite run locally (venv `/tmp/aw-test-venv-v12`,
  `PYTHONPATH=backend python -m unittest discover -s backend/tests`):
  **27 tests OK** (13 office rules + 7 main wiring + 7 approvers),
  plus `python backend/tests/test_broadcast_monitor_keepalive.py`:
  **8/8 PASS**. Total **35 passing** (was 28).
- Test note (latent dev-SQLite quirk found, not an endpoint bug):
  SQLite gives UUID columns NUMERIC affinity, so fixture UUIDs whose
  hex is all digits get stored as integers (and `...e5` parses as
  scientific notation, 0). Fixture UUIDs use hex letters a–d/f
  (`test_approvers.py` header). `session.get` with composite PKs and
  multi-row `add_all` hit the same quirk; fixtures insert one row
  per commit and endpoints use `select().where()` for composite
  lookups.
- Route count: office router went 17 → **23 routes**
  (`test_main_wiring.py` updated).

## Item 10 — Version bump — Done

`android/app/build.gradle.kts`: versionName `1.1.0` → **`1.2.0`**,
versionCode 2 → **3**. Package unchanged
(`com.bubu.agentworkspace`). No keystore created (docs/06).

## Also done (needed by the items above)

- Queue `JobRunner` is real now (was fail-closed `"no_adapter"`):
  `AppModule.provideJobRunner` dispatches the ticket's assignee
  adapter with a knowledge-injected prompt; on adapter success the
  ticket moves to DONE via the guarded transitions (IN_PROGRESS goes
  via REVIEW first — queueing was already approval-gated), stamps
  `completedAtMillis`, clears the queued flag, audits each step.
  Missing ticket / no assignee / no adapter / invalid state still
  return short error codes, so the worker retries with back-off and
  then blocks the ticket — never a silent success.
- `QueueWorker` exhaustion path now writes audit rows
  (`ticket.queue_exhausted`, `ticket.transition …->BLOCKED`).
- `OpenAiAdapter` returns the reply text (`AdapterResult.text`).

## Push + Actions

- Push 1: commit `47ffaec3cba195b102ae93b9dac34859745dee73` (130 files),
  run 13 (https://github.com/switchchange/Agent-Workspace/actions/runs/48702075649)
  — **FAILED**, 5 Kotlin errors: `MainActivity.kt:518-520`
  (activity `@Inject` fields `auditLogDao`/`workingTracker`/`auditLogger`
  used inside top-level `AppNav` — same mistake as PR #2) and
  `AgentDetailScreen.kt:6` / `DashboardScreen.kt:6` (bad import
  `androidx.compose.animation.core.infiniteTransition` — the API is
  `rememberInfiniteTransition()`).
- Push 2 (fix): commit `de9932308beefc1c8aba914c26373acbe114f27f` —
  the three fields are now passed as parameters
  `AppLockGate` → `AppNav` → `AgentDetailTab` (PR #2 pattern), and
  the bad import was removed from both screens.
  Run 14 (https://github.com/switchchange/Agent-Workspace/actions/runs/48703068312),
  job `149707248635` "Build Debug APK" — **completed success**.
- APK: NOT downloaded (a later group does that, per task).

## Not verified / open (do not claim otherwise)

- Kotlin was NOT compiled on this VM (no Android SDK/Gradle);
  the Actions run after push is the first real compile of this
  batch. If it is red, fix from the job logs.
- Nothing was verified on a real phone: @mention replies,
  Approve/Reject buttons, Knowledge tab, Queue tab, Working badge
  animation, self-approve toggle, queue JobRunner end-to-end.
- Backend queue worker `run_job` is still the `"no_adapter"`
  placeholder in `backend/app/main.py` (Remote side) — only the Solo
  `JobRunner` was wired in this batch.
- No backend audit-log table was added (the audit log in this batch
  is Solo/Room only); backend approval/queue events are not
  persisted as audit rows.
- `RoomEntity.requireApproval` defaults to `false` in the Android
  entity while docs/04 says rooms default to requiring approval;
  the Solo approval policy reads the stored room value when present
  and defaults to `true` only when the room row is missing.

# v1.2 — Missing Features, Group B (11 Des 2026)

Group B of the v1.2 feature batch: items 5, 6, 11 (in that order,
one push per item, Actions run polled green after each push).
Group A is above; Group C appends below — do not overwrite.

Base: local HEAD `4ea20a8` (NOT `7a1a21d` as the task brief said —
no such commit exists locally; the Group A push commits `47ffaec` /
`de99323` exist only on remote main, the local tree holds Group A's
work as uncommitted changes). All Group B pushes use
`github_api.py push_tree` with parent = current remote main, so they
build on Group A's remote commits.

## Item 5 — Advanced Group Chat Collaboration Modes — Done

- Shared domain model: `domain/model/Collaboration.kt` —
  `CollaborationRun` (id, roomId, mode, commanderId, task, rounds,
  status running/done/failed, summary, ticketId) +
  `CollaborationStep` (agentId/agentName/label/status/output/error)
  + pure parsers `parseSubTasks` (numbered/bullet lines) and
  `parseReviewVerdict` (APPROVE/CHANGES first line; UNCLEAR counts
  as CHANGES, never as approval).
- Room v4: `CollaborationRunEntity` / `CollaborationStepEntity`
  (`data/local/entity/CollaborationEntity.kt`) +
  `CollaborationDao` (`data/local/dao/CollaborationDao.kt`) +
  `MIGRATION_3_4` (`data/local/AppDatabase.kt`, version 4, explicit
  migration, no destructive fallback). Runs survive
  rotation/restart (Flow per room + per run).
- Runner: `domain/usecase/CollaborationUseCase.kt` — all four modes,
  every step dispatched via Group A `AgentDispatch` (real adapter,
  knowledge-injected prompt via PromptBuilder, Working badge held):
  - Commander Delegation: commander decomposes (role prompt asks
    for a numbered list) → sub-tasks delegated in parallel
    (coroutines, round-robin over delegates) → commander summarizes.
    1–3 rounds, default 2; round N+1 continues from round N's
    summary. Empty parse → FAILED `commander_no_subtasks`. A failed
    delegate step is recorded FAILED and noted in the summary; the
    run is DONE when a summary is produced.
  - A2A Relay: sequential, each output is the next input; any failed
    step stops the chain visibly (later steps never created, run
    FAILED, summary says where it stopped).
  - Parallel Discussion: one question to N agents at once
    (coroutines); each reply recorded side-by-side with timestamps;
    run DONE when all steps settle, failures listed in the summary.
  - Review Flow: author drafts → a DIFFERENT agent reviews (4-eyes;
    reviewer == author is recorded as a FAILED run
    `reviewer_must_differ`). Verdict parsed from the first line;
    on CHANGES the author revises (max 2 revision rounds), then the
    result is recorded. A linked `ticketId` is recorded only — the
    ticket state is never changed by a run.
  - No-adapter steps are recorded FAILED `no_adapter`, never
    invented. Step outputs + the final summary are also posted as
    messages in the room (agent messages for replies, system
    messages for failures/summaries), so the run is visible in the
    Chat tab too. Audited: `collab.started` / `collab.step_failed` /
    `collab.done` / `collab.failed` (error codes only).
- UI: `ui/office/CollaborationScreen.kt` +
  `CollaborationViewModel.kt` — "Collab" tab in Office
  (`OfficeScreen.kt`, tab 4): mode picker, task/question input,
  commander dropdown + delegate checkboxes + rounds 1/2/3,
  relay ordered tap-to-add list, parallel checkboxes, review
  author/reviewer dropdowns + optional ticket id; run cards show
  mode/status/task/rounds, every step (agent + label + status +
  output / error code) and the summary.
- Backend (record-keeping; execution stays Solo-side — the backend
  has no per-agent adapter dispatch yet, same as the queue
  `run_job` placeholder in `backend/app/main.py`):
  `backend/app/core/collaboration_rules.py` (pure validation),
  `backend/app/models/collaboration.py`
  (`collaboration_runs` / `collaboration_steps`),
  `backend/app/api/collaboration.py` — 5 routes, default-deny via
  `get_current_user`: POST/GET
  `/rooms/{room_id}/collaborations`, GET
  `/collaborations/{run_id}` (run + steps), POST
  `/collaborations/{run_id}/steps`, PATCH
  `/collaborations/{run_id}` (status/summary). Registered in
  `backend/app/main.py` (router + models + session-factory seam).
  SQL: `database/migrations/005_v12_collaboration.sql`.
- Backend tests: `backend/tests/test_collaboration.py` — 13 tests
  (7 pure rules + 6 API: 401 on all 5 endpoints, 404 unknown
  room/run, 400 bad mode/rounds/blank task/relay<2/review
  same-agent/failed-step-without-error, create/list/get round-trip
  with a done + a `no_adapter` step, PATCH status/summary +
  bad-status 400). Suite total now **40 discoverable + 8
  standalone = 48 passing** (was 35).

## Item 6 — Smart Account Switching & Quota Display — Done

- Rule (pure, documented in the code):
  `domain/usecase/SmartSwitchUseCase.kt` — `pickBest(agents)`:
  remaining = `quotaLimit - quotaUsed` (floored at 0);
  `quotaLimit == null` or `<= 0` counts as UNLIMITED and beats any
  finite remaining quota; ties break by most recent `lastSeenAtMillis`
  (null = oldest). An agent has quota data when `quotaLimit != null`
  OR `quotaUsed > 0` OR `quotaResetsAtMillis != null`; when NO agent
  has quota data at all the result is `NoQuotaData` — the button says
  so instead of picking at random.
- Dashboard: "Smart Switch" button in the header row
  (`ui/dashboard/DashboardScreen.kt` + `DashboardViewModel.kt`
  `smartSwitch()` / `smartPickId`); the picked card shows a
  "★ Smart pick" badge and the message names the agent + its
  remaining quota ("unlimited quota" / "N quota left" /
  "no agent has quota data — cannot pick"). The pick changes no
  quota or status — it is a suggestion for the next task.
- AgentCard quota bar (verified: it renders now): when a limit is
  set — `LinearProgressIndicator` + "Quota: used / limit (pct%)";
  unlimited with usage — "Quota used: N (unlimited)"; no quota data
  at all — "Quota: —" (never a fake bar). Reset countdown reuses
  `quotaResetCountdown` (`ui/monitor/MonitorScreen.kt`,
  "resets in 2h 14m" / "resets in 14m" / "resetting…") with a
  60-second ticker (`LaunchedEffect` + `delay(60_000)`) so the text
  stays live; " • reset: —" when `quotaResetsAtMillis` is unset.
  The same live ticker was added to `MonitorScreen` (its countdown
  was previously computed once at composition).
- Office composer: "⚡ Smart Switch" button in `StickyComposer`
  (`ui/office/ChatComponents.kt`, optional param so other callers
  are unaffected); `OfficeViewModel.smartSwitch()` picks via the
  same rule and @-mentions the agent's name into the composer text
  (`smartSwitchMention` state, consumed once), so the next message
  dispatches to that agent via the normal @mention path; the pick +
  reason show as a notice above the tabs.
- Backend: quota fields already existed on the `agents` table
  (`backend/app/models/core.py`: `quota_limit` / `quota_used` /
  `quota_resets_at`) and `GET /api/v1/agents/{id}/usage` already
  existed (`backend/app/api/monitor.py`) — verified, not re-created.
  `GET /api/v1/agents/{id}` (`backend/app/api/office.py`) now
  returns the quota fields + status/last_seen_at (404 when the
  agent does not exist; no token value is ever returned).
- Backend tests: `backend/tests/test_quota.py` — 7 tests (agent
  detail 401/404, quota fields incl. null reset, unlimited agent,
  usage 401, usage counts-only over 7d/1d with exact aggregates,
  response key set). Suite total now **47 discoverable + 8
  standalone = 55 passing** (was 48).

## Item 11 — Polling — Done

- Domain model: `domain/model/Poll.kt` — `Poll` (question, 2–5
  options, optional `closesAtMillis`, status OPEN/CLOSED,
  `isClosed()` covers both explicit close and past `closesAt`),
  `PollVote`, `PollTally` (counts + percent, 0 when no votes),
  `parseVoteIndex` ("VOTE:<n>" is 1-based in the reply, converted
  to a 0-based index; null when invalid), `validatePoll`.
- Room v5: `PollEntity` / `PollVoteEntity`
  (`data/local/entity/PollEntity.kt`, PK `(pollId, voterId)` — one
  vote per voter, REPLACE = changeable until close) + `PollDao`
  (`data/local/dao/PollDao.kt`) + `MIGRATION_4_5`
  (`data/local/AppDatabase.kt`, version 5, explicit migration).
- Use case: `domain/usecase/PollUseCase.kt` — create (validated),
  human vote (rejected `poll_closed` after close, `bad_option`
  out of range), `askAgentToVote` (dispatches via AgentDispatch
  with a prompt asking for exactly "VOTE:<n>"; NoAdapter /
  Unparseable record NO vote, never an invented one), close
  (read-only after). Audited: `poll.created` / `poll.vote` /
  `poll.agent_vote` / `poll.closed` (ids only).
- UI: `ui/office/PollScreen.kt` + `PollViewModel.kt` — "Polls" tab
  in Office (`OfficeScreen.kt`, tab 5): create form (question + 5
  option fields, first 2 required, optional "closes in … hours"),
  poll cards with per-option tally bars (count + percent), tap to
  vote/change (✓ Voted marker), "Ask agent to vote" dropdown +
  Ask button (result shown as a notice, incl. the no-adapter /
  unparseable cases), agent votes listed by name, Close button
  (Admin/Moderator only). Closed polls render read-only.
- Backend: `backend/app/core/poll_rules.py` (pure validation +
  `parse_vote_index` + `tally` + `is_closed`),
  `backend/app/models/polls.py` (`polls` / `poll_votes`,
  UNIQUE (poll_id, voter_id)), `backend/app/api/polls.py` — 6
  routes, default-deny: POST/GET `/rooms/{room_id}/polls`, GET
  `/polls/{id}` (poll + live tally + votes), POST
  `/polls/{id}/vote` (human, upsert, 409 when closed), POST
  `/polls/{id}/agent-vote` (aw_... token only — human token is
  403; the voter is always the token's own agent id; accepts
  `option_index` or a raw `reply_text` "VOTE:<n>", 400 when the
  reply carries no valid vote), POST `/polls/{id}/close`
  (Admin/Moderator). Registered in `backend/app/main.py`
  (router + models + session-factory seam). SQL:
  `database/migrations/006_v12_polls.sql`.
- Backend tests: `backend/tests/test_polls.py` — 12 tests (4 pure
  rules + 8 API: 401 on all 6 endpoints, 404 unknown room/poll,
  400 bad create/out-of-range vote/invalid agent reply, human
  vote once + changeable with tally [0,1,1] / 50%, agent vote via
  token + raw "VOTE:3" + 403 for a human token, close 403 for
  MEMBER / 200 for ADMIN then 409 votes after close). Suite total
  now **59 discoverable + 8 standalone = 67 passing** (was 55).

## Group B — Push + Actions (per item)

- Push 1 (item 5): commit `00faeb57cce3f6e3a326a31325d8b6b2203e65f4` (141 files),
  run 15 (https://github.com/switchchange/Agent-Workspace/actions/runs/48705529481)
  — **FAILED**, Kotlin errors in `CollaborationUseCase.kt` only:
  a leftover non-suspend `dispatch` helper (from the `dispatchTo`
  rename) conflicting with the real suspend `dispatch`, two
  companion objects (role constants were in a second one), and
  `CollaborationViewModel.runInScope` declaring its block as
  `() -> String` while the lambdas return Unit on the early-return
  path.
- Push 1 fix: commit `d9759f8a4a68dc7a529d6e92a0d321a23c9105dd` —
  the bogus non-suspend `dispatch` helper is deleted (one suspend
  `dispatch` remains), the role constants moved into the single top
  companion object, `runInScope` block is now `() -> Unit`.
  (One push attempt was interrupted by a service restart mid-push;
  remote main was still `00faeb57`, so the push was re-run cleanly.)
  Run 16 (https://github.com/switchchange/Agent-Workspace/actions/runs/48706464408),
  job `149718790613` "Build Debug APK" — **completed success**.

- Push 2 (item 6): commit `8ff44efa3d24caf0c788e9088b9c26846b69b830` (144 files),
  run 17 (https://github.com/switchchange/Agent-Workspace/actions/runs/48707216643),
  job `149721319334` "Build Debug APK" — **completed success**.

- Push 3 (item 11): commit `a673dfe6bf6357ca571628f482e0409931b8a1a6` (154 files),
  run 18 (https://github.com/switchchange/Agent-Workspace/actions/runs/48708193328)
  — **FAILED**, one Kotlin error: `PollScreen.kt:125` passed
  `List<PollVoteEntity>` to `tallyVotes()` which expects
  `List<PollVote>` (domain model).
- Push 3 fix: commit `91ecab70608f919592157aaa606868ead38c7cf4` —
  the vote rows are mapped to the domain `PollVote` at the UI
  boundary before tallying.
  Run 19 (https://github.com/switchchange/Agent-Workspace/actions/runs/48708738601),
  job `149726412084` "Build Debug APK" — **completed success**.

## Not verified / open (Group B — do not claim otherwise)

- Kotlin was NOT compiled on this VM (no Android SDK/Gradle);
  the Actions run after each push is the first real compile.
  Nothing was verified on a real phone: any collaboration run,
  Smart Switch pick, quota countdown ticking, or poll vote.
- Backend queue worker `run_job` is STILL the `"no_adapter"`
  placeholder in `backend/app/main.py` (Remote side) — only the
  Solo `JobRunner` and the Solo `CollaborationUseCase` dispatch
  real adapters. The collaboration backend endpoints persist runs
  recorded by the Solo client; the server executes nothing.

# v1.2 — Missing Features, Group C (11 Des 2026)

Group C of the v1.2 feature batch: items 16, 8, 9, 17, 14, 15, 7
(in that order). Groups A and B are above; do not overwrite them.

Base: local HEAD `4ea20a8`; the working tree holds Groups A+B as
uncommitted changes (remote main is ahead). All Group C pushes use
`github_api.py push_tree` with parent = current remote main.

## Item 16 — Language Settings + Settings page — Done

- New 5th bottom-nav tab "Settings" (`MainActivity.kt`: nav items
  Dashboard/Office/Monitor/Session/Settings, routes `settings`,
  `settings/notebook`, `settings/skills`, `settings/network` added
  as the items land). Session tab icon changed Settings → Lock
  (the gear now means Settings).
- `ui/settings/SettingsScreen.kt` + `SettingsViewModel.kt`:
  language toggle (system/id/en, DataStore key `language`,
  applied via `AppCompatDelegate.setApplicationLocales` /
  `LocaleListCompat` in `ui/settings/LanguageSettings.kt`, also
  applied on every app start in `MainActivity.setContent`),
  Solo/Remote mode display ("Remote (Tailscale): not configured",
  honest — Remote is still a follow-up), Room ID + PIN
  placeholder ("not set up yet", no join flow exists), Notebook
  section (link + AI-append-default switch), Skills section
  (item 9), Network section (item 15), Briefing time per room
  (HH:mm WIB validated, writes to the existing
  `BriefingSchedule` rows via `BriefingScheduleDao.upsert`),
  App Lock shortcut (navigates to Session — the toggle is NOT
  duplicated), About (version 1.2.0, "Design by Jimmy x Muse",
  repo link).
- `values/strings.xml` = English, new `values-in/strings.xml` =
  Bahasa Indonesia, for the Settings + main navigation strings.
  The existing `values-in/strings_broadcast_monitor.xml` is
  untouched. `androidx.appcompat:appcompat:1.7.0` added to
  `android/app/build.gradle.kts`.
- Translation gap (honest): only Settings + bottom-nav strings
  exist in both locales. Feature screens (Notebook, Skills,
  Dashboard, Office, Monitor, Session) still render their
  existing hardcoded text; translating them is a follow-up.

## Item 8 — Shared Global Notebook (Markdown) — Done

- Home: the Settings page (NOT an Office tab — the Office
  Knowledge tab still shows room + global entries together).
  `ui/settings/NotebookScreen.kt` + `NotebookViewModel.kt`,
  route `settings/notebook`.
- Lists ONLY global entries (`roomId == null`, `isGlobal == true`)
  from `KnowledgeDao.global()`. Markdown rendering is a small
  hand-rolled renderer (`ui/common/MarkdownText.kt`,
  pure `renderMarkdown`: `#`/`##`/`###` headers, `**bold**`,
  `*italic*`, `` `code` ``, `- `/numbered lists) — no new
  dependency, and it never executes anything in the text.
- Create/edit/append reuse the Group A guards through
  `KnowledgeUseCase`: AI append only when `allowAiAppend` is true,
  human rewrite needs confirmation (dialog button says so) and
  keeps `previousBodyMd` for Undo, delete needs confirmation.
  Every write is audited by entry ID only. The default
  AI-append flag for new notes comes from the Settings preference
  (`notebook_ai_append_default`, default false).
- Prompt injection VERIFIED (not assumed): `PromptBuilder.build`
  (`domain/usecase/PromptBuilder.kt`) loads
  `KnowledgeDao.globalOnce()` on every dispatch and passes the
  notebook entries to `KnowledgeUseCase.buildPromptContext`
  (order: room knowledge → notebook → role → message), so
  notebook entries created here are included in adapter prompts.
  No fix was needed. Backend knowledge endpoints already exist
  (`GET/POST /api/v1/knowledge`, `/{id}/append`, `/{id}/rewrite`
  in `backend/app/api/office.py`) — no new backend route was
  needed for the notebook.
- Room v6 (shared with items 9/14/17, landed in this push so
  later pushes need no further version bump):
  `MIGRATION_5_6` in `data/local/AppDatabase.kt` (version 6,
  explicit migration, no destructive fallback) adds
  `agents.avatarUri / rolePrompt / proxyHost / proxyPort /
  proxyUsername` and the `skills` + `agent_skills` tables.
  `SkillEntity` / `AgentSkillCrossRef`
  (`data/local/entity/SkillEntity.kt`) + `SkillDao`
  (`data/local/dao/SkillDao.kt`, provided in `di/AppModule.kt`)
  are in place; the Skills UI wires them in item 9.

## Group C — Push + Actions (per item)

- Push 1 (items 16 + 8): commit PENDING, run PENDING.

# v1.2 — Missing Features, Group D (11 Des 2026, resume)

Group D of the v1.2 feature batch: item 9 (Shared Skills & Role
Prompts + Skill Transfer), resumed after the PR #3 merge + fix
(main `4ed1103`, run 48715718182 green, v1.2.0). Groups A–C are
above; do not overwrite them.

## Item 9 — Shared Skills & Role Prompts + Skill Transfer — Done

- Restored the Group C stash UI (was never pushed):
  `ui/settings/SkillsScreen.kt` + `ui/settings/SkillsViewModel.kt`
  (from `/tmp/aw-19item-stash/`), with one adaptation: the
  ViewModel called `skillDao.linksForAgentIds(skillId)`, which does
  not exist — new DAO query `SkillDao.linksForSkill(skillId):
  List<String>` (`data/local/dao/SkillDao.kt`) and the ViewModel
  calls it. Unused `Skill` import removed.
- Wired into Settings: route `settings/skills` in
  `MainActivity.kt` (same pattern as `settings/notebook`) and
  `onOpenSkills` passed to `SettingsScreen`, so the Skills card
  (previously hidden because the callback was null) now opens.
- Role prompt editor: new "Role prompt" card in
  `ui/agent/AgentDetailScreen.kt` (optional
  `onSaveRolePrompt` callback) — text field + Save, wired in
  `MainActivity.kt` `AgentDetailTab` to
  `AgentDao.updateRolePrompt` + audit `role_prompt.changed` +
  reload. The prompt persists across sessions (Room column
  `agents.rolePrompt`, v6) and is already prepended to adapter
  prompts via `PromptBuilder`.
- Skill injection into dispatch: `PromptBuilder.build` gained an
  optional `skills: List<String>` parameter (default empty, so
  the Broadcast and JobRunner call sites are unchanged) — the
  templates are appended as a "Skills:" section after the role
  prompt. `AgentDispatch` now takes an optional `SkillDao` and
  loads the agent's assigned skill templates
  (`skillsForAgent(agentId).first()`) per dispatch; a DAO failure
  never blocks the dispatch (runCatching → empty list).
  `AppModule.provideAgentDispatch` passes the `SkillDao`.
- Transfer is copy, not move: `SkillsViewModel.transfer` assigns
  the link to the target agent and audits `skill.transferred`;
  the source keeps its copy. Templates are validated by
  `SkillRules` (rejects `api_key` / `sk-` / `Bearer `).

## Not restored (deliberately)

- Stash file `domain/model/Proxy.kt` (`ProxyConfig`) was NOT
  restored: nothing in the tree references it, and the
  `ApiKeyStore` proxy-secret methods its comment promises do not
  exist. Per-account proxy already works via the `proxyUrl`
  string (Dashboard Edit/Key → `AdapterFactory` →
  `ProxyClientBuilder.build(entity.proxyUrl)`). Proxy auth
  (username/password) is not supported — noted as a gap in
  docs/14.
- Stash file `ui/common/AvatarImage.kt` was restored to the tree
  in this push but is first USED in Group E (item 17); it
  compiles standalone.

## Group D — Push + Actions (per item)

- Push 1 (item 9): commit PENDING, run PENDING.

## Group E — Push + Actions (item 17)

- Push 2 (item 17): commit `4df9f46727aebbfdadcf16ce21ab8c37f71642bb`, run 48717630404 — **FAILED**, 2 Kotlin errors: `MainActivity.kt:676` unresolved `reloadTick` (the avatar launcher lambda was declared before `var reloadTick`).
- Push 2 fix: commit `a033836fec25f085f4c892c81b5b46b7cbc7d37f`, run 48718245247 — **FAILED**, 2 Kotlin errors: `MainActivity.kt:681-682` conflicting declarations (my fix duplicated the `val workingIds` line).
- Push 2 fix 2: commit `40f6c212782bc1ce3bd20965573f64996dad07c5`, run 48718855863 — **completed success**. Group E done.

## Item 17 — Custom Avatars per Slot — Done

- Restored `ui/common/AvatarImage.kt` (Group C stash): shows the
  agent's avatar file (`files/avatars/<agent_id>.jpg`) when
  `avatarUri` points at a readable image; otherwise provider-
  coloured initials fallback. No network fetch, ever.
- Dashboard agent cards (`ui/dashboard/DashboardScreen.kt`,
  `AgentCard`) now render `AvatarImage` instead of the plain
  initials `Text`. The unused `layout.size` import was removed.
- Agent Detail (`ui/agent/AgentDetailScreen.kt`): avatar shown
  next to the name (56.dp) + "Change avatar" / "Remove avatar"
  buttons (new optional `onPickAvatar` / `onRemoveAvatar`
  callbacks). Wired in `MainActivity.kt` `AgentDetailTab` with
  an `ActivityResultContracts.GetContent("image/*")` launcher:
  the picked image is copied to the app-private
  `files/avatars/<agentId>.jpg` and the path saved via
  `AgentDao.updateAvatarUri` (column exists since Room v6);
  removal deletes the file and clears the column. Both audited
  (`avatar.changed` / `avatar.removed`).
- Note: picked images are stored as-is (no downscale yet); a
  very large photo is decoded at full size by `AvatarImage`.
  Downscaling is a follow-up if it ever stutters on low-end
  phones.
