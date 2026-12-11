# v1.4.0 — Phase 2 Audit & Fixes, Phase 3 Multi-Account WebView Automation, & Phase 4 Media AI Expansion

## 1. Phase 1–2 Audit Findings & Fixes

Comparing `switchchange/Agent-Workspace` (`v1.2.3`, commit `c969077`) against the master scenario & roadmap (`1.txt`–`4.txt`):

### What Was Already Solid in `v1.2.3`
- Monorepo layout (`android/`, `backend/`, `database/`, `.github/workflows/android_build.yml`, `docker-compose.yml`).
- Package `com.bubu.agentworkspace`, Min SDK 31, Target SDK 35, Hilt DI, Room v6 with explicit non-destructive migrations (`MIGRATION_1_2` through `MIGRATION_5_6`), Android Keystore AES-256/GCM (`ApiKeyStore`).
- All 5 Text LLM adapters (`OPENAI`, `ANTHROPIC`, `GEMINI`, `DEEPSEEK`, `CUSTOM`) with per-agent `OkHttpClient`.
- Guarded 7-state Kanban state machine (`OPEN -> CLAIMED -> IN_PROGRESS -> BLOCKED -> REVIEW -> DONE -> STAMPED`), FIFO `QueueWorker`, Morning Briefing, Broadcast, Monitor, Keep-Alive `OrchestratorService`, Biometric/PIN App Lock, Shared Knowledge + Global Notebook, Collaboration modes (Commander Delegation, A2A Relay, Parallel Discussion, 4-Eyes Review), Team Polls, Skill List & Transfer, Custom Avatars, 20 Wallpapers, and Bilingual ID/EN UI.

### Bugs & Spec Gaps Found and Fixed in `v1.4.0`
1. **CI Fork / Empty Secret Keystore Crash (`.github/workflows/android_build.yml`, `android/app/build.gradle.kts`)**:
   - Previously, `echo "$DEBUG_KEYSTORE_BASE64" | base64 -d > ../debug.keystore` ran unconditionally even when repository secrets were absent (on forks/PRs), creating a 0-byte file and mutating AGP's `debug` signing config to `storeFile = null` / corrupted PKCS12.
   - **Fix**: Guarded both the workflow step (`if [ -n "$DEBUG_KEYSTORE_BASE64" ]`) and Gradle's `signingConfigs` (`customDebugKeystore.exists() && length() > 0 && !customDebugStorePass.isNullOrBlank()`), plus added an automated `backend-tests` CI job running alongside `build-debug-apk`.
2. **Cold-Registry `no_adapter` Failure in `AgentDispatch` (`domain/usecase/AgentDispatch.kt`, `di/AppModule.kt`)**:
   - Previously, `AgentDispatch` only checked `registry.adapters[agentId]` without calling `adapterFactory.ensureAdapter(agentId)`, and did not fall back to `result.replyText` if `result.text` was null.
   - **Fix**: Wired `adapterFactory::ensureAdapter` lazy restoration and `result.text ?: result.replyText` fallback into `AgentDispatch`.
3. **Clipped Non-Scrollable `AgentDetailScreen` (`ui/agent/AgentDetailScreen.kt`)**:
   - Previously, `AgentDetailScreen` used a non-scrollable outer `Column` with an unweighted `LazyColumn` near the bottom, clipping lower controls on 360–430dp phone screens.
   - **Fix**: Refactored the entire screen into a single responsive `LazyColumn`.
4. **Missing Argon2 Room PIN Join & 5-Attempt/15-Min Lockout (`backend/app/api/auth.py`, `backend/app/models/auth.py`, `database/migrations/007_v14_room_pin_lockout.sql`)**:
   - Added `PUT /api/v1/auth/rooms/{room_id}/pin` (Admin/Moderator Argon2id PIN setup) and public `POST /api/v1/auth/room/join` enforcing the **5 failed attempts in 15 minutes** lockout (`HTTP 429`) and issuing Argon2-hashed `rs_...` Bearer session tokens verified by `verify_bearer_token`.
5. **Missing 3rd Deployment Mode (`Custom Server`) & Proxy Basic Auth (`ui/settings/SettingsScreen.kt`, `ai/adapter/ProxyClientBuilder.kt`)**:
   - Added `Custom URL` mode alongside `Solo` and `Tailscale` in Settings (plus a 1-tap `Join Room with PIN (Argon2)` action), and added HTTP `Proxy-Authorization` Basic Auth (`http://user:pass@host:port` or explicit proxy username/password) with single-attempt 407 loop protection in `ProxyClientBuilder`.

---

## 2. Phase 3 Completion — Multi-Account WebView Automation (`4.txt`)

- **Isolated Multi-Account Profiles (`ai/webview/WebViewSessionManager.kt`)**:
  - Uses AndroidX WebKit `ProfileStore` + `WebViewCompat.setProfile(webView, "aw_agent_<id>")` (`WebViewFeature.MULTI_PROFILE`) so each web-based agent slot owns an isolated Chromium `CookieManager`, `WebStorage` (`localStorage` / `IndexedDB`), and cache directory simultaneously.
  - Includes an automatic AES-256/GCM Keystore-encrypted per-account cookie vault fallback (`webcookie_<agentId>`) serialized under a `Mutex` for older system WebView engines.
- **Headless DOM Automation (`ai/adapter/WebViewAgentAdapter.kt`)**:
  - Implements `AgentAdapter` for `Provider.MUSE_WEB` (default `https://muse.ai/chat`, customizable per slot).
  - Detects login walls / expired sessions (`/login`, `/signin`, password inputs without chat composer) and transitions the slot to `SESSION_EXPIRED`.
  - Injects React/Vue-compatible prompt input (`<textarea>`, `contenteditable`, `[role="textbox"]`), clicks Send (or dispatches `Enter`), and polls DOM until streaming finishes and the assistant response stabilizes.
  - Supports per-agent `pause()` / `resume()`, timeouts, and **2-minute idle WebView eviction** (`onPause()` immediately after turn, `destroy()` after 2 min idle) integrated into `OrchestratorService` for zero background battery drain.
- **Interactive Login UI (`ui/webview/WebLoginDialog.kt`, `DashboardScreen.kt`, `AgentDetailScreen.kt`)**:
  - Added `Muse (Web / WebView)` in the Provider picker, full-screen interactive `WebLoginDialog` bound to the agent's isolated profile, live `Logged In` / `Session Expired` / `Paused` / `Login Required` badges, and `Login / Auth` + `Pause / Resume` controls on agent cards and Agent Detail.

---

## 3. Phase 4 Completion — Media AI Expansion (`2.txt`)

Implemented task-based asynchronous polling adapters (`TaskPollingMediaAdapter`: `submit prompt -> poll status -> return media URL`) across both Android Solo Mode (`ai/adapter/MediaAdapters.kt`) and FastAPI Remote Mode (`backend/app/core/media_dispatch.py`) for all **7 Media AI providers**:

1. **`SUNO`** (`SunoMediaAdapter` — Music AI: `POST /generate` -> `GET /generate/record-info`)
2. **`ELEVENLABS`** (`ElevenLabsMediaAdapter` — Voice/Audio AI: `POST /text-to-speech/{voiceId}` saving MP3 to app-private `files/media/` or polling `/history/{id}`)
3. **`LEONARDO`** (`LeonardoMediaAdapter` — Image AI: `POST /generations` -> `GET /generations/{id}`)
4. **`RUNWAY`** (`RunwayMediaAdapter` — Video AI Gen-3 Alpha: `POST /text_to_video` -> `GET /tasks/{id}`)
5. **`KLING`** (`KlingMediaAdapter` — Video AI: `POST /videos/text2video` -> `GET /videos/text2video/{id}`, supporting raw Bearer tokens and automatic `accessKey:secretKey` HS256 JWT signing)
6. **`LUMA`** (`LumaMediaAdapter` — Dream Machine Video AI: `POST /generations` -> `GET /generations/{id}`)
7. **`HEYGEN`** (`HeyGenMediaAdapter` — Avatar Video AI: `POST /v2/video/generate` -> `GET /v1/video_status.get`)
