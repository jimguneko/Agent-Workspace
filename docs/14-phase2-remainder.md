# Phase 2 — 19-item remainder: final audit (11 Des 2026)

Resume of the 19-item list after the PR #3 merge + fix (main
`4ed1103`, run 48715718182 green, v1.2.0). Groups A–C did most of
the work; Groups D–E (this resume) finished items 9 and 17.
Nothing here is faked: every "Done" names the file:line where it
lives, and every green run is linked. Kotlin is verified only by
GitHub Actions after push (no Android SDK on this VM).

Base for this resume: local HEAD `4ed1103` (synced to
`origin/main`, working tree clean). The four Group C stash files
in `/tmp/aw-19item-stash/` were restored as described below.
`docs/13-pr3-merge-fix.md` was included in the first push of this
resume (Group D, commit `69797c79`).

**PUSH HOLD (11 Des 2026 ~12:14 WIB):** after the Group E run
went green, the parent ordered a push hold — Master ordered a
fixed debug keystore (one debug keystore for all GitHub Actions
builds, stored in GitHub Secrets) and the parent is preparing the
keystore + secrets + workflow changes. No further pushes were
made after commit `40f6c21`. This doc, the docs/13 Group D/E
sections, and the docs/09 run history below are written locally
and NOT yet pushed. The APK below was built with the OLD random
debug key — see the signing note at the end.

## Per-item verdict (19 items, in list order)

| # | Item | Verdict | Evidence |
| --- | --- | --- | --- |
| 1 | Kotlin build readiness | Done | Run 48718855863 green (commit `40f6c21`); Debug APK artifact produced every green run. |
| 2 | Workflow & Approval (Draft → Pending Approval → Queued → Posted; Approve delegation; Self-Approve; FIFO + auto-retry) | Done | Group A (docs/13): `Ticket.workflowLabel`, `QueueScreen`, `TicketQueueUseCase`, approvers UI + backend, `can_self_approve` default false. Queued is an `isQueued` flag, never a new ticket state. |
| 3 | Shared Knowledge & Brand Rules | Done | Group A: `KnowledgeScreen` + `KnowledgeViewModel`, `PromptBuilder` injection order (room → notebook → role → message), audited by entry ID. |
| 4 | Agent Detail & performance recap | Done | Group A + PR #3: online/last seen, assigned channels, ticket stats, AI usage (counts only), recent activity (Solo audit log), `aw_…` token + webhook (Remote-only). |
| 5 | Commander Delegation / A2A Relay / Parallel Discussion / Review Flow | Done | Group B (docs/13): `CollaborationUseCase`, Room v4, `CollaborationScreen`, backend record-keeping routes + tests. No-adapter steps fail visibly (`no_adapter`), never invented. |
| 6 | Quota bar + Smart Switch + reset countdown | Done | Group B: `SmartSwitchUseCase`, quota bar on agent cards, live 60s reset-countdown ticker in Dashboard + Monitor. |
| 7 | Session & data isolation | Done (verified this resume) | Per-agent isolated `OkHttpClient` (`ProxyClientBuilder.build`, new client per adapter instance, no shared pool); per-agent Keystore entries (`ApiKeyStore.keyFor` = `key_<agentId>`); per-agent adapter instances in `AdapterRegistry` (`ConcurrentHashMap` keyed by agentId); per-agent system prompt in `AdapterFactory`. No WebView login/cookie model (per docs/03 — deliberately not copied). |
| 8 | Shared Global Notebook (Markdown) | Done | Group C: `NotebookScreen` + `NotebookViewModel` under Settings, hand-rolled Markdown renderer (`MarkdownText`), `PromptBuilder` loads `globalOnce()` on every dispatch (verified). |
| 9 | Shared Skills + Role Prompts + Skill Transfer | Done (this resume, Group D) | Restored stash UI `ui/settings/SkillsScreen.kt` + `SkillsViewModel.kt`, adapted (`SkillDao.linksForSkill` added — the stash called a non-existent `linksForAgentIds`); route `settings/skills` wired in `MainActivity.kt`; role prompt editor card in `AgentDetailScreen.kt` → `AgentDao.updateRolePrompt` + audit; `PromptBuilder.build(skills=…)` appends assigned skill templates after the role prompt; `AgentDispatch` loads them per dispatch via `SkillDao` (DAO failure never blocks dispatch). Transfer = copy, source keeps its copy. `SkillRules` rejects credential-like templates. |
| 10 | @mention routing | Done | Group A: `MentionParser` + `AgentDispatch`, @name/@ai/@all, 10-recipient fan-out cap, visible `no_adapter` system message. |
| 11 | Polling | Done | Group B: `PollUseCase`, Room v5, `PollScreen`, agent voting via `VOTE:<n>`, backend routes + tests. |
| 12 | Approval Permissions | Done | Group A: Approve/Reject on REVIEW tickets, 4-eyes rule, delegation, backend `POST /tickets/{id}/approve`. |
| 13 | Team Activity Statistics | Done | Group A: tickets completed, avg open→done, avg response per agent (Monitor + Agent Detail); "—" when no data, never invented. |
| 14 | Manual proxy per account | Done | PR #3 + Group C: Dashboard Edit/Key `proxyUrl` field → `AdapterFactory` → `ProxyClientBuilder.build(entity.proxyUrl)` (per-agent client, HTTP/SOCKS); `proxyHost`/`proxyPort`/`proxyUsername` columns + `AgentDao.updateProxy` exist. Gap: proxy **auth** (username/password) is not supported — `Proxy.kt` (`ProxyConfig`) from the stash was deliberately NOT restored (nothing referenced it; the `ApiKeyStore` proxy-secret methods its comment promised do not exist). A `proxyUrl` with embedded credentials (`http://user:pass@host:port`) is passed through as typed. |
| 15 | VPN & IP Check | Done (MVP) | Settings inline section: `SettingsViewModel.checkVpnAndPublicIp` (transport type via ConnectivityManager + public IP via `https://api.ipify.org`), button "Check VPN & Public IP". No tunnel — UI + hooks only, as specified for MVP. Note: the separate `settings/network` route/card does not exist (`onOpenNetwork` is never passed, so the card stays hidden); the check lives in the Settings "Network, Proxy & VPN/IP Check" card instead. |
| 16 | Language Settings (ID/EN) | Done (partial translation) | Group C + PR #3: Settings toggle (system/id/en, `LanguageSettings.kt`, applied on start), `values/strings.xml` (EN) + `values-in/strings.xml` (ID). Honest gap: only Settings + bottom-nav strings are translated; feature screens still render hardcoded text. |
| 17 | Custom avatars per slot | Done (this resume, Group E) | Restored stash `ui/common/AvatarImage.kt`; Dashboard `AgentCard` renders it (was plain initials); Agent Detail shows it (56.dp) with "Change avatar" / "Remove avatar" (`MainActivity` `AgentDetailTab`, `GetContent("image/*")` → copy to app-private `files/avatars/<agentId>.jpg` → `AgentDao.updateAvatarUri`); audited (`avatar.changed` / `avatar.removed`). Note: images are stored as-is, no downscale yet. |
| 18 | Working status indicator | Done | Group A + PR #3: `WorkingTracker`, pulsing "● Working" badge on Dashboard cards + Agent Detail, "Waiting:" above Office chat. |
| 19 | Default-deny + Bearer auth | Done | Group A verified + all later endpoints (collaboration, polls) are default-deny with tests (401 without token). Only `GET /health` and `POST /auth/room/join` are public. |

## This resume — pushes + Actions

| Push | Commit | Run | Result |
| --- | --- | --- | --- |
| Group D (item 9) | `69797c79d7f7392c381459ceb12cf3632be2699e` (179 files, incl. `docs/13-pr3-merge-fix.md`) | 48716907719 | **success** |
| Group E (item 17) | `4df9f46727aebbfdadcf16ce21ab8c37f71642bb` | 48717630404 | **failure** — 2 Kotlin errors: `MainActivity.kt:676` unresolved `reloadTick` (avatar launcher declared before `var reloadTick`) |
| Group E fix | `a033836fec25f085f4c892c81b5b46b7cbc7d37f` | 48718245247 | **failure** — 2 Kotlin errors: `MainActivity.kt:681-682` conflicting declarations (fix duplicated the `val workingIds` line) |
| Group E fix 2 | `40f6c212782bc1ce3bd20965573f64996dad07c5` | 48718855863 | **success** ✅ |

## Final APK (run 48718855863, commit `40f6c21`)

- Artifact id `16489566063` (`agent-workspace-debug-apk`, 19,448,809 bytes zip, expires 10 Jan 2027).
- Local: `build/agent-workspace-debug-apk-v12-phase2.zip`, `build/app-debug-phase2.apk` — **69,175,081 bytes (~66 MB)**, 976 entries, 17 dex files, manifest present with package `com.bubu.agentworkspace` and versionName `1.2.0` (versionCode 3, unchanged).
- Dex markers verified present: `SkillsScreen`, `SkillsViewModel`, `linksForSkill`, `AvatarImage`, `avatar.changed`, `role_prompt`, `SmartSwitchUseCase`, `CollaborationUseCase`, `PollUseCase`, `WorkingTracker`, `OpenAiAdapter`, `AnthropicAdapter`, `GeminiAdapter`, `SettingsScreen`, `NotebookScreen`, `ProxyClientBuilder`, `AppLockManager`, `BiometricPrompt`.
- Backend test suite run locally after the resume (no backend changes in Groups D/E): **59 discoverable tests OK + 8 standalone PASS = 67 passing** (venv `/tmp/aw-test-venv-v12`).

## Still NOT done / not verified (do not claim otherwise)

- **Signing (push hold):** this APK was built with the OLD random debug key. After the parent installs the fixed debug keystore in GitHub Secrets, Master needs **ONE final uninstall** of the v1.2.0 APK on her phone — after that one reinstall, later updates install directly over the old version. Do NOT promise direct update from v1.2.0.
- Nothing in Groups D/E was verified on a real phone: Skills screen (create/assign/transfer), role prompt save, skill injection into a live reply, avatar pick/change/remove, quota countdown ticking, collaboration runs, polls.
- Remote backend `run_job` is still the `"no_adapter"` placeholder (`backend/app/main.py`) — only the Solo `JobRunner` and Solo `CollaborationUseCase` dispatch real adapters. The collaboration/poll backend endpoints persist runs recorded by the Solo client; the server executes nothing.
- Proxy auth (username/password) is not supported (item 14 gap above).
- Only Settings + bottom-nav strings are translated (item 16 gap above).
- Avatar images are stored as-is, no downscale (item 17 note above).
- No backend audit-log table (audit log is Solo/Room only).
- `RoomEntity.requireApproval` defaults to `false` while docs/04 says rooms default to requiring approval (pre-existing, Group A note).
- The `settings/network` route does not exist (item 15 note above); the VPN/IP check lives inline in Settings.
