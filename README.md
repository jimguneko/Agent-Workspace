# Agent Workspace

**Design by Jimmy x Muse**

Private, multi-agent task management and ticketing system with a rich,
real-time UI.

- Android: Kotlin, Jetpack Compose, Room, MVVM, Coroutines, Hilt
- Backend: FastAPI + PostgreSQL + Docker Compose + WebSocket
- Min SDK 31 (Android 12), Target SDK 35+

## Modes

- **Solo Mode:** local SQLite (Room) on the device, foreground-service
  local orchestrator.
- **Remote Mode:** FastAPI backend via Tailscale, join by Room ID + 4-digit PIN.

## Security

- PIN hashed with Argon2, lockout after 5 failed attempts in 15 minutes.
- API keys in Android Keystore (Solo) or server env (Remote).
- Role-Based Access Control: Admin, Member, Reviewer, Moderator.
- Release signing key stays the SAME for v1/v2/v3 — see
  `docs/06-signing-key-policy.md` — so APK updates install over the
  old version without uninstalling.

## Build (GitHub Actions)

Every push to `main` builds a Debug APK in GitHub Actions
(`.github/workflows/android_build.yml`). Download it from
Actions → Artifacts. No Android SDK needed locally.

## Status

Phase 1 in progress (local): Broadcast + Monitor + Keep-Alive done,
Office UI + ticket queue + morning briefing done. Kotlin not yet
compiled — see `docs/07-github-build-readiness.md` before the first push.

## License

MIT — free for all, modify anytime. See `LICENSE`.

---

*Design by Jimmy x Muse*
