# KontenHub — Reference Integration (Concept-Level)

Source: https://github.com/androbuddiesgit/KontenHub
Checked: 2026-12-10
Stack in source: Node.js 24+, zero npm dependencies, JSON files on NAS/local,
vanilla JS SPA, `server.js` + `lib/` (auth, store, schedule, worker, ai-tools).
Licence / contents: Public repo, 10 commits, 0 releases.

Adaptation rule for this doc: **concepts only, no Node.js code copied.**
Agent Workspace stays Kotlin / Jetpack Compose / Room (Android) +
FastAPI + PostgreSQL + WebSocket (backend). KontenHub's content-publishing
domain (YouTube/Facebook, NAS video) is NOT adopted — only its
team-collaboration, workflow, briefing, knowledge, agent-token and
default-deny patterns.

Related docs:
- `01` — core spec (in conversation, Phase 1)
- `02-reference-diehao-integration.md` — quota, Smart Switch, isolation, notebook, skills
- `03-reference-musenatix-integration.md` — Broadcast, Monitor, Keep-Alive, polls, approvals, proxy

## 1. "Office" (Kantor) UI & Collaboration

KontenHub "Kantor": sidebar channels + `+ Channel`, bubble chat,
quoted reply inline, sticky composer with attachment Video/Job/Task,
dynamic `@mention` chips + `@ai`, Task Board, DM, Team & Agent hub.

Adaptation — Agent Workspace `Room` becomes `Office`:

```
Office (Room)
├─ Sidebar: channels (rooms) + [+ Channel]
│   Channels are Rooms with type=channel. A Room already exists;
│   add rooms.channel_type, rooms.is_dm.
├─ Chat tab: messages, quoted replies, @mention chips, @ai
├─ Tasks tab: Task Board (Kanban by ticket state)
├─ DM: rooms.is_dm=true, members = exactly 2 (human↔agent,
│   human↔human, agent↔agent). DM is a Room, not a separate system.
└─ Agent hub: per-agent detail (see §5)
```

### 1.1 Channels
- `POST /api/v1/rooms` with `channel_type: general|project|announcement`.
- Sidebar in Compose: `ChannelSidebar` — channel list, unread badge,
  `+ Channel` button (Admin/Moderator only).
- Solo: Room `ChannelEntity`; Remote: Postgres `rooms`.

### 1.2 @mention chips + @ai (context-aware)
- Extends Diehao/Musenatix `@name / @channel / @all`.
- `@ai` = route to the room's designated Co-Manager agent, or if none,
  to the Commander/Moderator agent. It is NOT a free-for-all broadcast.
- Mention chips are rendered in Compose as `MentionChip(name, provider,
  role)` — role comes from the agent's `role_prompt` / assigned role
  (e.g. `@ai-reviewer`, `@kurator` in KontenHub terms becomes
  `@agent-name(role)` here).
- Parser: `MentionParser` resolves `@ai` → `room.co_manager_agent_id`
  (nullable), `@name` → agent/human ID, `@channel` → provider group,
  `@all` → all room members. Unresolved = plain text.

### 1.3 Inline quoted replies
- `messages.reply_to_id UUID NULL FK messages(id)`.
- UI: quoted bubble above the reply (author + truncated text, tap to jump).
- Solo: Room `MessageEntity.replyToId`; Remote: same column.
- Quoted message must be in the same room — cross-room quotes rejected.

### 1.4 Sticky composer + attachments (Video/Job/Task)
- KontenHub attachments are Video/Job/Task. Adapted:
  `Video` → `File` (generic file, max 20 MB, same limit as Diehao),
  `Job` → `Ticket` (attach an existing ticket to a message),
  `Task` → `Create Task` (composer action creates a ticket from the draft).
- Composer is sticky at the bottom of Chat, with Text + Send +
  Attachment button (already in spec) + `+ Task` shortcut.
- Attachments are stored by ID, never inline base64 in messages.

### 1.5 Direct Messages (DM)
- DM room creation: `POST /api/v1/rooms/dm {other_id}` — idempotent,
  returns the existing DM if one already exists for the pair.
- DM inherits the same ticket/mention/approval rules as a channel,
  but Broadcast and `@all` are disabled in DM (no fan-out to 1 person).

### 1.6 Task Board view
- Kanban columns = ticket states (see §2). Drag in Compose = state
  transition, which goes through the same state-machine guard + audit
  as any other transition. No UI shortcut bypasses the guard.

## 2. Workflow & Approval Flow

KontenHub: `Draft -> Pending Approval -> Queued -> Posted`,
delegate Approve rights, Self-Approve setting, FIFO queue + auto-retry 2x.

### 2.1 Ticket state machine — merged, not replaced
Existing Agent Workspace machine (do not break):
`open -> claimed -> in_progress -> blocked -> review -> done -> stamped`

KontenHub mapping (content workflow → ticket workflow):

| KontenHub | Agent Workspace | Meaning |
|---|---|---|
| Draft | `open` | Created, unclaimed, editable |
| Pending Approval | `review` | Work finished, awaiting approval |
| Queued | `review` + `queued_at` set, or `in_progress` with `is_queued=true` | Approved, waiting for the FIFO worker |
| Posted | `done` | Worker completed the job |
| (new) `stamped` | `stamped` | Human/Admin final stamp, immutable |

No new top-level state is added in MVP. `Queued` is a flag on
`review`/`in_progress`, not a separate state — this keeps the
existing machine, audit log, and RBAC intact.
`POST /api/v1/tickets/{id}/queue` sets `is_queued=true` after approval.

### 2.2 Delegation of Approve rights
- `rooms.approvers` is replaced by explicit rows:
  `ticket_approvers(ticket_id, approver_id, granted_by, granted_at)`
  and room-level `room_approvers(room_id, user_or_agent_id, scope)`.
- Only Admin/Moderator can grant. Grant is audited. Revoking an
  approver does not retroactively invalidate approvals already given.
- Agent approvers are allowed (KontenHub delegates to agents), but
  see §2.3.

### 2.3 Self-Approve settings (per agent / role)
- `agents.can_self_approve BOOLEAN DEFAULT FALSE`
- `rooms.require_approval BOOLEAN DEFAULT TRUE`
- Rule (4-eyes, from KontenHub): if `can_self_approve=false`, an agent
  can only approve tickets assigned to *another* agent/human.
  If `can_self_approve=true`, it may approve its own — but only when
  `rooms.require_approval=false` OR an Admin explicitly enabled
  self-approve for that room. Default is the strict rule.
- Human Reviewer/Moderator/Admin self-approve follows the same flag;
  there is no hidden owner bypass. The room Owner cannot be locked
  out by an agent (anti-lockout, as in KontenHub: owner cannot be
  deactivated by an agent).

### 2.4 FIFO queue + auto-retry for failed jobs
- Backend: `job_queue` table (or reuse `tickets` + `is_queued` in MVP):
  `id, ticket_id, attempts INT DEFAULT 0, max_attempts INT DEFAULT 3,
  next_retry_at, status queued|running|failed|done, last_error`.
- Worker: FastAPI background worker (asyncio, one worker task) pulls
  FIFO (`ORDER BY created_at ASC`), runs the ticket's adapter job,
  on failure increments `attempts`, sets `next_retry_at` with
  back-off 1m / 5m / 15m, max 3 attempts (KontenHub uses 2x retry;
  we use 3 total attempts including the first try, documented).
- Solo: same logic in `LocalOrchestrator` with WorkManager /
  foreground-service queue, persisted in Room `JobQueueEntity`.
- Failed-after-retries → ticket goes to `blocked` + audit entry +
  WebSocket `ticket.blocked`. It never silently disappears.
- Startup recovery: on boot, `queued|running` jobs older than the
  heartbeat timeout are re-queued once (KontenHub worker recovery).

## 3. Automated Morning Briefing

KontenHub: "☀️ Jadwal Briefing Pagi Otomatis (jam WIB bisa diatur)".

- Settings: `rooms.briefing_enabled`, `rooms.briefing_time_wib`
  (default `08:00`, configurable per room, WIB = Asia/Jakarta).
- Solo: WorkManager periodic work / AlarmManager exact alarm at the
  configured WIB time → `BriefingUseCase` builds the briefing locally
  and posts it as a system message in the room + a notification.
- Remote: FastAPI scheduler (APScheduler, or a cron-triggered endpoint
  in MVP) → `POST /api/v1/rooms/{id}/briefing/run` (Admin only to
  trigger manually) → generates briefing, posts to room, pushes WS.
- Briefing content (no LLM call required in MVP — deterministic summary):
  1. Pending tasks: count by state (`open`, `claimed`, `in_progress`,
     `blocked`, `review`), top 5 oldest blocked/review items.
  2. Agent status: online/idle/working/offline counts + names.
  3. Recent activity: last 10 audit entries (24h), tickets done yesterday.
  4. Approvals waiting: count + oldest.
- If an LLM summary is enabled later, it is an *optional* layer on top
  of this deterministic summary, using the room's Co-Manager agent,
  and it must cite the same counts. Never invent numbers.
- Briefing is a system message (`sender_type=system`), not attributed
  to a human. It is audited as a briefing event, not as a ticket action.

New table:
```sql
briefing_schedules(id UUID PK, room_id UUID FK UNIQUE,
  enabled BOOLEAN DEFAULT FALSE, time_wib TIME DEFAULT '08:00',
  timezone TEXT DEFAULT 'Asia/Jakarta', last_run_at TIMESTAMPTZ);
```

## 4. Shared Knowledge & Brand Rules

KontenHub: Settings → Shared Knowledge / brand rules.

- This is the same concept as Diehao's Global Notebook, scoped:
  - **Global Notebook** (Diehao doc): cross-room Markdown notes.
  - **Shared Knowledge** (this doc): per-room rules/guidelines/context
    that agents must follow — brand voice, CTA/hashtag rules in
    KontenHub terms become: room rules, forbidden topics, response
    style, escalation rules here.
- Tables:
```sql
knowledge_entries(id UUID PK, room_id UUID FK NULL, -- NULL = global
  title TEXT, body_md TEXT NOT NULL, tags TEXT[],
  is_global BOOLEAN DEFAULT FALSE,
  allow_ai_read BOOLEAN DEFAULT TRUE,
  allow_ai_append BOOLEAN DEFAULT FALSE,
  created_by UUID FK, updated_at TIMESTAMPTZ);
```
- Injection into context: when an adapter is invoked for a room,
  the orchestrator prepends (in order): room Shared Knowledge
  (max 2000 chars, most-recent-first) → Global Notebook entries
  referenced by the message → role prompt → user message.
  Injection is logged by entry ID, not by full text, in the audit log.
- Write guard (from Diehao): AI may read + append only if
  `allow_ai_append=true`. Full rewrite / delete of a knowledge entry
  requires human confirmation + supports Undo (keep `previous_body_md`).
- Solo: Room `KnowledgeEntryEntity`; Remote: Postgres as above.
  Knowledge is never sent to a provider outside the room's agents.

## 5. Agent Detail & Performance Recap

KontenHub per-agent card: online status, assigned channels/tasks,
job/task statistics, AI usage, recent activity, Bearer token `kh_...`,
webhook URL.

Adaptation — `AgentDetailScreen` (Compose) + `GET /agents/{id}`:

- Header: avatar, name, provider, email/ID, online dot + last seen,
  Working badge (from Musenatix doc).
- Assigned channels/tasks: rooms the agent is in + tickets by state.
- Job/task statistics: completed, in-review, blocked, avg response ms,
  avg open→done (reuse Monitor/Team Stats, §7.5 Musenatix doc).
- AI usage: today/7d tokens + messages + API calls (reuse Monitor).
- Recent activity: last 10 audit entries for that agent.
- Token & webhook (Remote only; Solo agents have no server token):
  - `POST /api/v1/agents/{id}/token` (Admin only) → generates
    `aw_<agent_slug>_<32 random chars>` — shown **once**, stored
    only as a hash (`token_hash`, Argon2/scrypt-style, never plaintext).
    Format differs from KontenHub's `kh_` on purpose so a KontenHub
    token cannot be confused with an Agent Workspace token.
  - `POST /api/v1/agents/{id}/token/revoke` — immediate revocation.
  - Webhook URL: `agents.webhook_url TEXT NULL` (user-supplied,
    https only, validated). Server POSTs `ticket.*` / `approval.*`
    events to it with `X-AW-Signature` HMAC (secret in server env).
    Webhook secret is never returned by GET.
  - Agent polling (KontenHub pattern, adapted): agent polls
    `GET /api/v1/agent/inbox` with its Bearer token every 3 min;
    server returns `{has_work, dms, unread, tasks, revisions}`.
    If `has_work=false`, the agent does nothing — this is the
    keep-alive/online signal (`last_seen_at` updated on each
    authenticated poll, online = seen < 5 min). This complements,
    not replaces, the Android Keep-Alive heartbeat.

## 6. Security & Architecture Principles

### 6.1 Default-deny authentication (all API endpoints)
- FastAPI: a global dependency `require_auth` on every router.
  No endpoint is public by default. The only exceptions are
  explicitly listed in code: `GET /health` (liveness, no data)
  and `POST /auth/room/join` (Room ID + PIN, rate-limited).
- Unauthenticated → `401`. Authenticated but wrong room/role → `403`.
  Never `404`-mask auth failures in a way that leaks existence;
  use `403` for forbidden room access.
- Solo: the same rule in code — every repository/use-case call
  requires the current room session; there is no "local bypass".

### 6.2 Bearer token authentication for agents (Remote Mode)
- Humans: session cookie (HttpOnly, SameSite=Lax) OR Room PIN session,
  as in the core spec. Agents: `Authorization: Bearer aw_...` only.
- Token scopes are per-agent: a token can read its own inbox,
  ack its own messages, and act on tickets assigned to it — nothing else.
  It cannot list other agents' tokens, cannot broadcast, cannot
  change room settings.
- Tokens are hashed at rest, shown once, revocable, and logged
  (by token ID, never the token value) on use in the audit log
  for sensitive actions.

### 6.3 Lightweight / resource-efficient server
- KontenHub philosophy: zero npm dependencies, stdlib only, low RAM,
  runs on an STB / old phone. FastAPI adaptation:
  - Prefer Python stdlib + the minimal FastAPI stack:
    `fastapi, uvicorn[standard], sqlalchemy, pydantic,
    argon2-cffi, httpx` — no heavy ORM extras, no Celery/Redis
    in MVP (FIFO worker is asyncio in-process; Remote queue
    persists in Postgres, not in memory).
  - No in-memory state that must survive restart: queue, sessions,
    and briefing schedules live in Postgres/Room.
  - Streaming / large files: use chunked reads, never load a whole
    attachment into memory (same principle as KontenHub's 256 KB
    resumable upload, adapted to our 20 MB file limit).
  - `.env` file `0600`, secrets never in the repo, never returned
    by GET endpoints (same rule as KontenHub's FB/YT tokens:
    write-only via API, never read back).

### 6.4 What is NOT adopted
- YouTube/Facebook publishing, NAS video streaming, Blogger/Drive
  fallbacks, Telegram inline Approve (Telegram is out of scope —
  approval stays in-app + WebSocket; see Musenatix doc).
- Node.js `server.js` / JSON-file store. Our store is Postgres
  (Remote) / Room (Solo), with migrations (Alembic / Room).
- `scrypt` for human passwords in KontenHub → we keep **Argon2**
  for Room PIN (core spec) and Argon2 for agent-token hashes.
  Do not downgrade to scrypt to match KontenHub.

## 7. Schema / API delta (this doc only)

New Room entities: `ChannelEntity` (or `rooms.channel_type`),
`KnowledgeEntryEntity`, `JobQueueEntity`.
New Postgres tables: `knowledge_entries`, `briefing_schedules`,
`job_queue`, `ticket_approvers`, `room_approvers`,
`agent_tokens(id, agent_id, token_hash, created_by, created_at,
revoked_at, last_used_at)`.
Columns added: `messages.reply_to_id`, `rooms.channel_type`,
`rooms.is_dm`, `rooms.co_manager_agent_id`, `rooms.briefing_*`,
`agents.can_self_approve`, `agents.webhook_url`,
`tickets.is_queued`, `tickets.queued_at`.

New API: `POST /rooms/dm`, `POST /rooms/{id}/briefing/run`,
`GET /agent/inbox`, `POST /agent/inbox/ack`,
`POST /agents/{id}/token`, `POST /agents/{id}/token/revoke`,
`POST /tickets/{id}/queue`, `GET /knowledge`, `POST /knowledge`,
`POST /office/messages/{id}/ack`, `POST /discussions/{channel}/read`.

New ViewModels: `OfficeViewModel`, `TaskBoardViewModel`,
`AgentDetailViewModel`, `BriefingViewModel`.
New UseCases: `BriefingUseCase`, `QueueUseCase`, `KnowledgeUseCase`.

Out of scope for MVP: YouTube/Facebook, NAS, Telegram bot,
real-time video, in-app updater.
