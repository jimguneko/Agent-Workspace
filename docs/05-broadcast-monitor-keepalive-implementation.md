# Implementation Notes — Broadcast + Monitor + Keep-Alive

Date: 2026-12-10. Design source: `docs/03-reference-musenatix-integration.md`
§1–§3 (not modified). Package `com.bubu.agentworkspace`, min SDK 31 /
target 35 (per spec; no Gradle files exist yet in this repo — see below).

## What was implemented

### 1. Broadcast
- Android: `domain/model/Broadcast.kt` (limits 2000 chars / 10 recipients /
  60 s, `BroadcastError` sealed class), `domain/usecase/BroadcastUseCase.kt`
  (RBAC Admin/Moderator only, sequential fan-out, 30 s per-agent timeout,
  one agent failing never fails the others, per-recipient audit hook,
  counts-only usage recording), `data/local/entity/BroadcastEntity.kt`,
  `data/local/dao/BroadcastDao.kt`, `ui/broadcast/BroadcastDialog.kt`
  (dialog with live char count + recipient cap, delivery-report dialog).
- Backend: `app/models/broadcast.py`, `app/services/broadcast_service.py`
  (same validation + fan-out contract), `app/api/broadcasts.py`
  (`POST /api/v1/broadcasts`, 201, Admin/Moderator only).
- Shared rules: `app/core/broadcast_rules.py` — the Android and server
  enforce the same limits from this one definition.
- Postgres: `database/001_broadcast_monitor_keepalive.sql`
  (`broadcasts`, `broadcast_recipients`, CHECK body 1–2000 chars).

### 2. Monitor
- Android: `domain/model/AgentUsage.kt`, `data/local/entity/AgentUsageEntity.kt`
  (one row per agent per day), `data/local/dao/AgentUsageDao.kt`
  (delta upsert), `data/local/RoomUsageRecorder.kt`,
  `domain/usecase/MonitorUseCase.kt` (range aggregation),
  `ui/monitor/MonitorViewModel.kt` + `MonitorScreen.kt` (range chips
  Today/7d/30d, quota progress bar + reset countdown, tokens/messages/
  API calls/errors/avg response ms). Counts only — no message text.
- Backend: `app/models/usage.py` (`agent_usage_daily`),
  `app/api/monitor.py` (`GET /api/v1/agents/{id}/usage`,
  `GET /api/v1/rooms/{id}/monitor`, range 1/7/30 days).
- Remote API client: `data/remote/RemoteApis.kt`
  (BroadcastApi, MonitorApi, HeartbeatApi — Retrofit).

### 3. Keep-Alive
- Android: `domain/model/KeepAlive.kt` (intervals 0/15/30/60, default 0=OFF,
  idle-away threshold 30 min), `data/local/entity/AgentSettingsEntity.kt`,
  `domain/usecase/KeepAliveUseCase.kt` (global DataStore facade +
  per-agent Room override, `heartbeat()` = `adapter.ping()` only),
  `service/OrchestratorService.kt` (foreground service, persistent
  notification, per-minute tick, pings only on interval-aligned minutes),
  `ui/session/SessionScreen.kt` (global + per-agent toggles, mandatory
  battery warning when enabled, last-seen + "away (idle > 30 min)").
- Backend: `app/api/heartbeat.py` (`POST /api/v1/agents/{id}/heartbeat`,
  updates `agents.last_seen_at` only; body carries no key/text),
  `app/models/usage.py` (`agent_settings` table), SQL migration adds
  `agents.last_seen_at`.
- Strings EN + ID: `res/values/strings_broadcast_monitor.xml`,
  `res/values-in/strings_broadcast_monitor.xml`.

### Shared / supporting
- `domain/model/Agent.kt` (Role, AgentStatus incl. AWAY, Provider,
  quota helpers, `isAway()`), `ai/adapter/AgentAdapter.kt`
  (`sendMessage` / `ping`, `UsageRecorder`, counts-only `AgentUsageDelta`),
  `data/local/AppDatabase.kt` (Room v1, all 7 entities),
  `app/core/security.py` (default-deny Bearer auth, `require_role`),
  `app/models/base.py`, `app/main.py` (routers + `/health`),
  `backend/tests/test_broadcast_monitor_keepalive.py`.

## Verification actually run
- `python3 backend/tests/test_broadcast_monitor_keepalive.py` — **8/8 PASS**
  (RBAC reject/allow, 2000-char + 11-recipient + blank + empty limits,
  60 s rate limit, keep-alive intervals, 30-min away threshold,
  usage aggregation).
- `python3 -m py_compile` on all 11 backend Python files — **OK**.
- `python3 -m pytest …` — **NOT run: pytest is not installed** in this VM.
  Run it after `pip install pytest fastapi sqlalchemy` (or in CI).
- **Android build NOT run: no Android SDK / kotlinc / Gradle in this VM,
  and no Gradle files exist yet in this repo.** Kotlin files are written
  as compilable-intent code, not verified by a compiler. Do not claim
  the APK builds until `./gradlew :app:assembleDebug` passes.

## Known gaps / still to do (not hidden)
1. No Gradle build files, AndroidManifest, or Hilt module yet — the
   `OrchestratorService` lateinit deps (`keepAliveUseCase`, `adapters`,
   `onLastSeen`) and the `KeepAliveGlobalStore` DataStore implementation
   must be wired in `di/AppModule` when the app shell lands.
2. Backend `get_db()` in each API module is a deliberate placeholder
   raising NotImplementedError; wire it to the real session factory and
   call `security.set_token_verifier(...)` before serving — without it
   every endpoint returns 401 (default-deny, by design).
3. `broadcasts.py::_deliver_placeholder` always returns False — replace
   with the real per-agent adapter dispatch; until then Remote broadcasts
   persist as `failed` per recipient (correctly, not silently).
4. `monitor.py::room_monitor` does not yet filter agents by room
   membership — the full app must add the rooms↔agents join.
5. `SessionScreen` takes an `onLogout` callback that is not yet rendered
   as a button; logout wiring (clear adapter session + Keystore entry)
   belongs to the Session screen's caller.
6. SQL migration assumes `agents`/`rooms`/`users` tables already exist
   and was not run against a live Postgres instance.
7. `docs/04-reference-kontenhub-integration.md` was already present in
   the repo when this work ran (created in parallel, not by this task);
   it was not read or modified here.
