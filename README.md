# Agent Workspace

**Design by Jimmy x Muse**

Private, multi-agent task management and ticketing system with a real-time mobile & server UI.

- **Android:** Kotlin, Jetpack Compose, Room (v6 with explicit non-destructive migrations), MVVM, Coroutines, Hilt, WorkManager, AndroidX WebKit (`ProfileStore`)
- **AI Providers (13 Isolated Providers per Agent):**
  - **Text LLMs (Phase 1–2):** OpenAI, Anthropic (Claude), Google Gemini, DeepSeek, and Custom OpenAI-compatible endpoints (each with its own `OkHttpClient` and optional per-account HTTP/SOCKS proxy + Basic Auth)
  - **Multi-Account WebView Automation (Phase 3):** `MUSE_WEB` — headless/interactive `WebView` automation with isolated per-account Chromium profiles (`ProfileStore` + Keystore encrypted cookie vault fallback), React/Vue DOM prompt injection, Pause/Resume, and 2-minute idle eviction for zero battery drain
  - **Media AI Expansion (Phase 4):** `SUNO` (Music), `ELEVENLABS` (Voice/Audio), `LEONARDO` (Image), `RUNWAY` (Video Gen-3), `KLING` (Video + native `ak:sk` HS256 JWT), `LUMA` (Dream Machine), and `HEYGEN` (Avatar Video) — async task submission + status polling + media URL delivery
- **Backend (Remote & Custom Server Modes):** FastAPI + PostgreSQL + Docker Compose + WebSocket Hub + Argon2id Room PIN auth (5-attempt / 15-min lockout)
- **Android SDK:** Min SDK 31 (Android 12), Target SDK 35

## Modes

- **Solo Mode:** Local SQLite (Room) on the device, encrypted AES-256/GCM API keys & cookie vaults in Android Keystore, WorkManager FIFO ticket queue & Morning Briefing, and foreground `OrchestratorService` Keep-Alive heartbeats.
- **Remote Mode (Tailscale):** FastAPI + PostgreSQL backend over Tailscale (`docker compose up -d --build`), configurable in **Settings** (Server URL, Room ID, 4-digit Argon2 PIN join with 5-attempt/15-min lockout, `/health` test).
- **Custom Server Mode:** Point the mobile app to any self-hosted custom FastAPI base URL.

## Key Features (v1.5.2)

- **Dashboard (Max 20 Agents):** Pre-seeded sample workspace (3 humans + 10 AI agents + 3 channels + 5 sample tickets), Add & Edit Agent dialogs (Keystore API key or isolated WebView Login, model/voice/avatar override, role prompt, per-account proxy with auth, Moderator & self-approve flags), WebView `Logged In / Session Expired / Paused` indicators, 1-tap Ping test, Smart Switch, and Broadcast fan-out.
- **Office (Phone-Responsive Chat, Collaboration, Polls & Task Board):**
  - Collapsible channel switcher on narrow phone screens + permanent sidebar on tablets.
  - Moderator (`@ai`) banner & live **`Waiting: [Agent]`** indicator while AI/WebView/Media adapters generate replies.
  - `@mention` routing (`@ai`, `@all`, `@openai`/`@muse_web`/`@suno`/`@runway`/etc., `@AgentName`), Commander Delegation, A2A Relay, Parallel Discussion, 4-Eyes Review Flow, and Team Polls.
  - Guarded 7-state Kanban Task Board (`OPEN -> CLAIMED -> IN_PROGRESS -> BLOCKED -> REVIEW -> DONE -> STAMPED`) with workflow approval gating and FIFO Queue execution.
- **Monitor, Session & Settings:** Counts-only token/call/error usage telemetry, Biometric/PIN App Lock (auto-relock after 60s background), Keep-Alive heartbeat service (default OFF), bilingual ID/EN toggle, 20 translucent background wallpapers, VPN & public IP check, WIB Morning Briefing scheduler, and local Audit Log stream. See `docs/18-v140-phase2-audit-phase3-webview-phase4-media.md`.
- **Enterprise (v1.5.0, Settings -> Enterprise):** passphrase-encrypted backup & LAN sync (QR/manual), proxy pool with health test + per-agent assignment, session cookie import/export (masked, confirm-to-copy), scheduled persistent notifications (boot-safe), Auto-Approve (default OFF) + editable danger keywords (ID/EN) with audit, External API Agent test connection, Skills duplicate. See `docs/19-enterprise-features-v150.md`. v1.5.1: Settings/Enterprise fully follow the in-app ID/EN toggle (no mixed language), Enterprise split into swipeable section chips, wallpaper default opacity raised 35% -> 55% with a one-time migration that never overwrites a user-set value. See `docs/20-v151-revisi-3-poin.md`. v1.5.2: Enterprise form input survives switching section chips (state hoisted to screen level; sensitive values stay in memory only), cards slightly more translucent (alpha 0.85, dialogs 0.92) so the wallpaper shows more on wide screens. See `docs/21-v152-revisi-2-poin.md`.

## Quick Start — Backend (Docker Compose)

```bash
cp .env.example .env
# Edit .env with strong POSTGRES_PASSWORD and AW_HUMAN_TOKENS
docker compose up -d --build
```

Run backend unit tests locally:

```bash
python -m unittest discover -s backend/tests -v
```

## Build APK (GitHub Actions)

Every push or approved PR to `main` builds a Debug APK in GitHub Actions (`.github/workflows/android_build.yml`) and uploads `agent-workspace-debug-apk` to Artifacts. Release signing policy: `docs/06-signing-key-policy.md`.

## License

MIT — free for all, modify anytime. See `LICENSE`.

---

*Design by Jimmy x Muse*
