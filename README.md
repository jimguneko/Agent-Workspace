# Agent Workspace

**Design by Jimmy x Muse**

Private, multi-agent task management and ticketing system with a real-time mobile & server UI.

- **Android:** Kotlin, Jetpack Compose, Room (v3 with explicit migrations), MVVM, Coroutines, Hilt, WorkManager
- **AI Providers (Isolated per Agent):** OpenAI, Anthropic (Claude), Google Gemini, DeepSeek, and Custom OpenAI-compatible endpoints (each with its own `OkHttpClient` and optional per-account HTTP/SOCKS proxy)
- **Backend (Remote Mode):** FastAPI + PostgreSQL + Docker Compose + WebSocket Hub
- **Android SDK:** Min SDK 31 (Android 12), Target SDK 35

## Modes

- **Solo Mode:** Local SQLite (Room) on the device, encrypted AES-256/GCM API keys in Android Keystore, WorkManager FIFO ticket queue & Morning Briefing, and foreground `OrchestratorService` Keep-Alive heartbeats.
- **Remote Mode:** FastAPI + PostgreSQL backend over Tailscale (`docker compose up -d --build`), configurable in the **Settings** tab (Server URL, Room ID, 4-digit PIN, `/health` test).

## Key Features (v1.1)

- **Dashboard (Max 20 Agents):** Pre-seeded sample workspace (3 humans + 10 AI agents + 3 channels + 5 sample tickets), Add & Edit Agent dialogs (API key in Keystore, model override, role prompt, per-account proxy, Moderator & self-approve flags), 1-tap Ping test, and Broadcast fan-out.
- **Office (Phone-Responsive Chat & Task Board):**
  - Collapsible channel switcher on narrow phone screens + permanent sidebar on tablets.
  - Moderator (`@ai`) banner & live **`Waiting: [Agent]`** indicator while AI adapters generate replies.
  - `@mention` routing (`@ai`, `@all`, `@openai`/`@gemini`/etc., `@AgentName`) with real AI replies in chat, inline quoted replies, SAF file attachments (max 20 MB), ticket attachments, and `+ Task` real ticket creation.
  - Guarded 7-state Kanban Task Board (`OPEN -> CLAIMED -> IN_PROGRESS -> BLOCKED -> REVIEW -> DONE -> STAMPED`) with phone-friendly state filters and FIFO AI Queue execution.
- **Monitor, Session & Settings:** Counts-only token/call/error usage telemetry, Biometric/PIN App Lock (auto-relock after 60s background), Keep-Alive heartbeat service (default OFF), bilingual ID/EN toggle, VPN & public IP check, WIB Morning Briefing scheduler, and local Audit Log stream.
- **Wallpaper (v1.2.2):** 20 faint background wallpapers behind every screen, pickable in Settings with an opacity slider (0–80%, default No. 3 at 35%); full-bleed Crop on every phone/tablet resolution. See `docs/16-v122-wallpaper.md`.
- **v1.2.3 revisions:** slightly translucent cards over the wallpaper, centered wide-screen content (max 1024dp), fully bilingual ID/EN UI with no mixed strings, kanban swipe hint + responsive columns, and language choice that no longer resets after update. See `docs/17-v123-revisi-5-poin.md`.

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
