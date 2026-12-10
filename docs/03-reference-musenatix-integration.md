# Musenatix — Reference Integration (Concept-Level)

Source: https://github.com/fnatyx/musenatix
Checked: 2026-12-10
Licence / contents: Public repo, 7 commits, 4 releases.
**Important due-diligence note:** the repo contains only `README.md` + `musenatix.jpg`.
There is no source code to reuse. All integration below is concept-level,
adapted to Agent Workspace's own Kotlin / FastAPI stack — not a port.

Musenatix concept: Android app, one Muse account per slot, in-app WebView
per slot (`muse.ai` opened inside each slot), Broadcast to all accounts,
Monitor for usage, custom avatar per slot, pages Account / Monitor /
Session / Settings, ID + EN language toggle, working indicator, keep-slot-alive.

## What we adopt, what we do NOT adopt

Adopt (free-tier concepts):
- Broadcast, Monitor, Working indicator, Keep-Alive (toggleable),
  Custom avatar per slot, 4-page navigation, ID/EN toggle.

Adopt selectively (Pro concepts, MVP-simplified):
- Mention @name, Polling, Approval Permissions, Skill List + Transfer Skill,
  Team Activity Statistics, Manual Proxy per Account, VPN & IP Check
  (UI + logic hooks only in MVP — no real VPN tunnel).

Do NOT adopt:
- Muse-only WebView wrapper. Agent Workspace keeps its 5 API adapters
  (OpenAI, Anthropic, Gemini, DeepSeek, Custom/Muse endpoint) — no
  WebView login, no cookie scraping.
- Closed Pro APK / in-app update. No binary reuse.
- No per-account WebView session as the primary isolation model.
  See Session Isolation below.

## 1. Broadcast Messaging

- UI: Room / Dashboard → `Broadcast` action, Compose dialog with
  target filter (All / by provider / by room), message, attachment flag.
- Android Solo: `BroadcastUseCase` → `LocalOrchestrator` fans out to
  each `AgentAdapter` sequentially with per-agent timeout, writes one
  `messages` row per recipient + one `audit_logs` row per recipient.
  Failure of one agent does not fail the others; result is a per-agent
  delivery report.
- Remote: `POST /api/v1/broadcasts` → FastAPI creates `broadcasts` +
  `broadcast_recipients`, enqueues fan-out, pushes via WebSocket
  `broadcast.delivered / broadcast.failed` per recipient.
- RBAC: Admin + Moderator only. Member/Reviewer cannot broadcast.
- Safety: rate-limit 1 broadcast / 60s per room, max 10 agents per
  broadcast in MVP, max 2000 chars. Broadcasts are audited.

New tables:
```sql
broadcasts(id UUID PK, room_id UUID FK, sender_id UUID FK,
  body TEXT NOT NULL, created_at TIMESTAMPTZ DEFAULT now());
broadcast_recipients(id UUID PK, broadcast_id UUID FK,
  agent_id UUID FK, status TEXT CHECK (status IN
  ('queued','sent','failed','acknowledged')),
  error TEXT, delivered_at TIMESTAMPTZ);
```

Room (Android) mirrors: `BroadcastEntity`, `BroadcastRecipientEntity`.

## 2. Usage Monitoring & Quota Display

Extends the Diehao quota bar (see `02-reference-diehao-integration.md`).

- Per-agent counters, updated on every adapter call:
  `messages_sent, messages_received, tokens_in, tokens_out,
  api_calls, errors, last_active_at`
- Android: `AgentUsageEntity` (Room) + `MonitorViewModel` aggregating
  today / 7d / 30d. Dashboard card shows compact progress bar
  (used / limit) + reset countdown when `quota_resets_at` is set.
- Remote: Postgres `agent_usage_daily(agent_id, day, ...)` +
  `GET /api/v1/agents/{id}/usage?range=7d` +
  `GET /api/v1/rooms/{id}/monitor` (team totals).
- Monitor page: top agents by tokens, error rate, avg response ms,
  tickets completed. No token text is logged — only counts.

## 3. Keep-Alive / Stay-Alive Mode

- Toggle per-agent and global, stored in `agent_settings.keep_alive`
  and `app_settings.keep_alive_global`.
- Solo: `OrchestratorService` (Foreground Service, persistent
  notification) sends a lightweight heartbeat every 15 min
  (configurable 0 = off, 15/30/60 min) — a `GET /health`-style
  adapter ping, NOT a chat message. No API key is sent in the
  heartbeat body beyond the normal adapter auth header.
- Remote: FastAPI `POST /api/v1/agents/{id}/heartbeat`, server
  updates `last_seen_at`. Idle agents are marked `away` after 30 min
  without heartbeat.
- UI must show a battery warning when enabled:
  "Keep-alive uses battery / data. Foreground service will stay visible."
- Default OFF. Turning it on requires explicit user toggle.
  It never bypasses lockout, PIN, or RBAC.

## 4. Working Status Indicator

- Agent status enum (shared Android + backend):
  `offline | idle | working | waiting | error`
- `working` = adapter call in flight or ticket in `in_progress`
  assigned to that agent. Shown as a pulsing badge / animated dot
  on the agent card and in the room member list.
- Source of truth: Solo = `OrchestratorService` state flow.
  Remote = WebSocket `agent.status` events + `agents.last_seen_at`.
- `waiting` = human tagged agent (`@name`) and no reply yet —
  reuses the existing "Waiting: [Agent Name]" rule from the spec.

## 5. Custom Avatars per Slot

- `agents.avatar_uri TEXT` (local content URI / file path) +
  `avatar_hash TEXT`. Android: image picker → copy to app-private
  files (`files/avatars/<agent_id>.jpg`, max 512x512, max 500 KB),
  never stored as a blob in Room.
- Remote: `POST /api/v1/agents/{id}/avatar` multipart, max 500 KB,
  stored under `media/avatars/`, served via signed URL. Old avatar
  is deleted on replace.
- Fallback: provider-coloured initials avatar (no network fetch).

## 6. Pages — Account / Monitor / Session / Settings

Compose Navigation (single activity, bottom nav):

```
AgentWorkspaceApp
├─ Dashboard (Accounts) — slots 7/10, quota bars, Smart Switch,
│   Add Account, Open/Edit/Delete/Logout, pending-messages banner
├─ Rooms — Chat / Tasks tabs, Moderator banner, collaboration modes
├─ Monitor — usage, team stats, errors, response time
├─ Session — per-agent login/logout, keep-alive toggles,
│   last-seen, session isolation status
└─ Settings — language ID/EN, theme, Solo/Remote mode, Room ID + PIN,
    proxy, IP check, notebook permissions, about
```

`Session` is a control page only — it never displays API keys.
Logout clears the adapter session + Keystore entry for that agent.

## 7. Selective Pro Features (MVP-simplified)

### 7.1 Mention @name
- Parser in `MentionParser`: `@name`, `@channel` (provider),
  `@all`. Resolves to agent IDs before dispatch.
- Routing: `@name` → only that agent; `@channel` → all agents of
  that provider in the room; `@all` → all room agents.
- Ambiguous names require `@name(provider)` disambiguation,
  same rule as Diehao. Unresolved mentions are shown as plain text,
  never silently routed.

### 7.2 Polling
- `polls(id, room_id, question, options JSONB, created_by,
  closes_at, status)` + `poll_votes(poll_id, voter_id, voter_type,
  option_index, UNIQUE(poll_id, voter_id))`.
- Agents vote once via adapter reply `VOTE:<index>` or UI tap.
  Human votes via UI. Results are tallied live over WebSocket.
  Polls are read-only after close; votes are audited.

### 7.3 Approval Permissions
- Ticket transitions `review -> done` and any Broadcast require
  approval when `rooms.require_approval = true`.
- `approvals(id, ticket_id, requested_by, approver_id,
  status pending/approved/rejected, decided_at, note)`.
- Agent cannot self-approve its own ticket. Approver must be
  Admin / Reviewer / Moderator, not the assignee.
- WebSocket `approval.requested` notifies approvers; UI shows
  Approve / Reject with a note field.

### 7.4 Skill List & Transfer Skill
- `skills(id, name, description, prompt_template, owner_agent_id NULL,
  is_shared BOOLEAN)` — shared skills have `owner_agent_id = NULL`.
- `agent_skills(agent_id, skill_id, PRIMARY KEY(agent_id, skill_id))`.
- Transfer = copy the skill link to another agent
  (`POST /api/v1/agents/{id}/skills/{skill_id}/transfer`),
  audited, requires Admin/Moderator. The source keeps its copy;
  there is no destructive move in MVP.
- Skills are prompt templates only — never executable code, never
  credentials. A skill cannot contain an API key.

### 7.5 Team Activity Statistics
- Derived from `tickets` + `audit_logs` + `agent_usage_daily`:
  tickets completed per agent, avg first-response ms,
  avg time open→done, blocked count.
- `GET /api/v1/rooms/{id}/stats` returns aggregates only.
  No per-message content is included in stats.

### 7.6 Manual Proxy per Account
- `agents.proxy_url_encrypted` — Solo: encrypted with Keystore,
  applied per-adapter via OkHttp `Proxy` (one OkHttpClient per
  agent, so proxies never leak across agents).
  Remote: stored server-side encrypted (env key), applied per-agent
  in the adapter worker.
- Proxy credentials are never logged, never returned by `GET /agents`.
  UI shows only `proxy: set / not set` + host (no password).
- Empty proxy = direct. Invalid proxy = agent marked `error`,
  other agents unaffected.

### 7.7 VPN & IP Check (MVP: UI + hooks only)
- Settings → Network: `VPN & IP Check` row, `Check IP` button.
- Solo: `GET https://api.ipify.org?format=json` via the agent's
  proxy if set, else direct; shows public IP + country (if returned).
- Remote: `GET /api/v1/net/ip` — server returns its egress IP only.
- No VPN tunnel is created in MVP. The row is labelled
  "VPN: not configured — placeholder" until a real VPN provider
  is integrated. No VPN credentials are collected.

## 8. Language Settings (ID / EN)

- `strings.xml` (`values/`) = English, `values-in/` = Bahasa Indonesia.
- Preference in DataStore: `language = system | id | en`.
- Applied via `AppCompatDelegate.setApplicationLocales()` /
  `LocaleListCompat`, no app restart required in MVP target.
- All new strings for Broadcast / Monitor / Poll / Approval /
  Keep-Alive must exist in both locales before merge.

## 9. Session & Data Isolation (re-affirmed)

Musenatix isolates by WebView slot. Agent Workspace isolates by
adapter instance, NOT by WebView:

- Solo: one `OkHttpClient` + one Room `agent_id` partition per agent.
  No shared cookie jar, no shared cache dir. Session files under
  `files/sessions/<agent_id>/`. Deleting an agent deletes its
  session dir + Keystore key + Room rows for that agent.
- Remote: server-side, one adapter worker per agent, `agent_id`
  is a mandatory filter on every query (RLS-style check in code,
  plus Postgres row check). A token for agent A can never read
  agent B's messages.
- This preserves Solo/Remote isolation and the existing security
  model: API keys in Android Keystore (Solo) or server env
  (Remote); Room PIN hashed with Argon2; lockout after 5 failed
  attempts in 15 minutes; RBAC Admin/Member/Reviewer/Moderator.

## 10. What changes in the existing schema / code

New Room entities: `BroadcastEntity`, `BroadcastRecipientEntity`,
`AgentUsageEntity`, `PollEntity`, `PollVoteEntity`,
`ApprovalEntity`, `SkillEntity`, `AgentSkillCrossRef`,
`NotebookEntryEntity` (from Diehao doc, shared here).

New Postgres tables: `broadcasts`, `broadcast_recipients`,
`agent_usage_daily`, `polls`, `poll_votes`, `approvals`,
`skills`, `agent_skills`.

New API: `POST /broadcasts`, `GET /agents/{id}/usage`,
`GET /rooms/{id}/monitor`, `GET /rooms/{id}/stats`,
`POST /agents/{id}/heartbeat`, `POST /agents/{id}/avatar`,
`POST /polls`, `POST /polls/{id}/vote`,
`POST /approvals/{id}/decide`, `POST /agents/{id}/skills/{skill_id}/transfer`,
`GET /net/ip`.

New ViewModels: `MonitorViewModel`, `SessionViewModel`,
`BroadcastViewModel`, `PollViewModel`.
New UseCases: `BroadcastUseCase`, `SmartSwitchUseCase` (Diehao),
`KeepAliveUseCase`, `ApprovalUseCase`.

Out of scope for MVP: real VPN tunnel, in-app updater,
WebView-based Muse login, proxy subscription parsing.
