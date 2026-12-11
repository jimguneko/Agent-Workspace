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
