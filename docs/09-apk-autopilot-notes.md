# APK Autopilot Notes — 11 Des 2026 ~01:00 WIB

Perintah Master: "ok autopilot jalan, kerjakan sampai jadi apknya".
Hasil: semua blocker build di `docs/07-github-build-readiness.md` selesai
diperbaiki dan diverifikasi sebisanya di VM ini. **APK belum ada** — yang
menghalangi tinggal token GitHub untuk push + build pertama di Actions.

## 1. File yang diubah / dibuat (Android)

- `android/app/build.gradle.kts`
  - `androidx.work:work-runtime-ktx:2.9.0` + `androidx.hilt:hilt-workmanager:1.2.0`
  - **Bonus (bug yang ditemukan saat cross-check):**
    `androidx.compose.material:material-icons-extended:1.7.0` (dipakai
    `Icons.Filled.*` di MainActivity) dan
    `androidx.hilt:hilt-navigation-compose:1.2.0` (dipakai `hiltViewModel()`)
    — keduanya sebelumnya tidak ada, build pasti gagal tanpanya.
- `android/app/src/main/java/com/bubu/agentworkspace/data/local/entity/AgentEntity.kt`
  - `RoomEntity`: `channelType` (default `"GENERAL"`), `isDm`,
    `coManagerAgentId`, `briefingEnabled`, `briefingTimeWib` (default `"08:00"`);
    `AgentEntity`: `canSelfApprove` (default `false`), `webhookUrl`.
- `.../data/local/dao/AgentDao.kt` (baru) — `AgentDao`, `RoomDao`, `UserDao`.
- `.../data/local/AppDatabase.kt` (ditulis ulang) — **v2, 15 entity, 12 DAO**,
  `MIGRATION_1_2` eksplisit (ALTER rooms/agents + CREATE TABLE untuk
  messages, tickets, ticket_approvers, room_approvers, job_queue,
  knowledge_entries, briefing_schedules, message_acks + indeks).
  Tanpa destructive fallback.
- `.../data/local/dao/OfficeDao.kt` — `TicketDao.pendingCount()`
  (REVIEW + BLOCKED, semua room, untuk banner Dashboard) dan
  `forAssignee(agentId)`.
- `.../di/AppModule.kt` (baru) — Hilt module: AppDatabase (+MIGRATION_1_2),
  semua DAO, DataStore `app_settings` + `KeepAliveGlobalStore` (default OFF),
  `KeepAliveUseCase`, `MonitorUseCase`, `RoomUsageRecorder`,
  `AdapterRegistry` (map adapter per-agent, kosong sampai agent didaftarkan),
  `BroadcastUseCase`, `onLastSeen`, `JobRunner` fail-closed (`"no_adapter"`).
- `.../AgentWorkspaceApp.kt` (baru) — `@HiltAndroidApp`, WorkManager
  `Configuration.Provider` (`HiltWorkerFactory`).
- `.../service/OrchestratorService.kt` — `@AndroidEntryPoint`, inject
  `keepAliveUseCase`, `adapters`, `onLastSeen`.
- `.../service/QueueWorker.kt` — `@HiltWorker` + `@AssistedInject` (DAO + JobRunner).
- `.../service/BriefingWorker.kt` (ditulis ulang) — `@HiltWorker`, `doWork()`
  nyata: baca jadwal, cek `shouldRunToday`, bangun briefing deterministik
  via `BriefingUseCase`, simpan sebagai pesan sistem, update `lastRunAtMillis`.
  `recentAuditLines` dikirim kosong dengan jujur — belum ada tabel audit Solo.
- `.../ui/monitor/MonitorViewModel.kt` — `@HiltViewModel`, inject
  `MonitorUseCase` + `AgentDao` (ganti lambda `agentsProvider` yang tidak
  bisa di-inject; Remote MonitorApi jadi follow-up).
- `.../ui/office/OfficeViewModel.kt` — `@HiltViewModel` + `@Inject`,
  tambah `RoomDao`, `init` memuat channel dari Room (sidebar tidak kosong).
- `.../ui/agent/AgentDetailViewModel.kt` — `@HiltViewModel` + `@Inject`.
- `.../domain/usecase/KeepAliveUseCase.kt` — `globalEnabled()` /
  `globalIntervalMinutes()` diekspos untuk layar Session.
- `.../MainActivity.kt` (baru) — `@AndroidEntryPoint`, bottom nav:
  Dashboard / Office / Monitor / Session + route agent detail.
  Office: `members = emptyList()` (belum ada DAO member Solo — mention
  yang tidak dikenal tetap teks biasa, tidak diada-adakan). File attach /
  attach ticket: snackbar "next iteration" (jujur stub). Token agent:
  snackbar "Remote-mode only".
- `.../ui/dashboard/DashboardViewModel.kt` (baru) — agent dari `AgentDao`,
  batas **10 slot**, `addAgent` (nama + email/ID + provider dropdown),
  `deleteAgent`, `refresh()` (pending count), pesan status.
- `.../ui/dashboard/DashboardScreen.kt` (baru) — `"x/10 accounts"`,
  tombol Refresh + Add Account (dialog + dropdown provider), banner
  `"$pendingCount tasks waiting for an agent"`, kartu agent (inisial
  avatar, nama, email/ID, status, quota bar), Open / Edit / Delete /
  Logout Session per agent (Edit membuka layar detail — permukaan edit
  MVP; Delete pakai dialog konfirmasi).
- `android/app/src/main/res/values/themes.xml` (baru) —
  `Theme.AgentWorkspace`, parent `Theme.Material3.DayNight.NoActionBar`.
- `android/app/src/main/res/values/colors.xml` (baru) — brand blue `#1B6EF3`.
- `android/app/src/main/res/drawable/ic_launcher_foreground.xml` (baru) —
  mark "A" putih; `res/mipmap-anydpi-v26/ic_launcher.xml` +
  `ic_launcher_round.xml` (adaptive icon).
- `android/app/proguard-rules.pro` (baru) — minimal (minify OFF di MVP).
- `android/app/src/main/AndroidManifest.xml` — hapus default WorkManager
  initializer (`androidx.startup.InitializationProvider`,
  `tools:node="remove"`) supaya `AgentWorkspaceApp` yang dipakai.

## 2. File yang diubah / dibuat (Backend)

- `backend/app/main.py` (ditulis ulang) — wiring lengkap:
  - Office router terdaftar via `register_office_routers(app)` (**17 route**).
  - Async session factory dari `DATABASE_URL` env (default SQLite
    `sqlite+aiosqlite:///./agent_workspace.db`; Postgres bila di-set).
  - Sync session untuk router lama (broadcasts/monitor/heartbeat) via
    `dependency_overrides` — placeholder `get_db` mereka tidak pernah
    dipanggil lewat entrypoint ini.
  - Token verifier: token `aw_...` dicek ke tabel `agent_tokens`
    (Argon2, revoked ditolak, `last_used_at` di-update); token manusia
    dari env `AW_HUMAN_TOKENS` (JSON, dev/MVP — ganti auth service
    sebelum produksi). Tanpa token → 401, default-deny.
  - Event emitter: log (WebSocket hub `app/ws` jadi follow-up).
  - Queue worker jalan sekali di lifespan, `run_job` fail-closed
    (`"no_adapter"` — job retry lalu ticket BLOCKED, tidak pernah
    sukses diam-diam).
  - Lifespan: `create_all` untuk SQLite dev (Postgres pakai migrasi SQL).
- `backend/app/core/security.py` — `get_current_user` meng-await verifier
  bila hasilnya awaitable (verifier baru di `main.py` adalah async).
- `backend/app/models/core.py` (baru) — **model `User`, `Agent`, `Room`**.
  Ketiganya dirujuk FK (`broadcasts.sender_id`, `tickets.created_by_id`,
  `agent_tokens.agent_id`, `tickets.room_id`, `messages.room_id`) tapi
  **tidak pernah ada modelnya** — `create_all` gagal
  `NoReferencedTableError`. Minimal, kolom selaras `AgentEntity`/`RoomEntity`.
- `backend/app/models/office.py` — 2 kolom `ARRAY(String)` diberi
  `.with_variant(JSON, "sqlite")` supaya `create_all` jalan di SQLite dev
  (Postgres tetap pakai ARRAY).
- `database/migrations/003_core_tables.sql` (baru) — CREATE TABLE
  users/agents/rooms untuk deploy Postgres.
- `backend/requirements.txt` (baru) — fastapi, uvicorn[standard],
  sqlalchemy[asyncio], pydantic, argon2-cffi, httpx, aiosqlite, asyncpg,
  psycopg2-binary.
- `backend/tests/test_main_wiring.py` (baru) — 7 test wiring (lihat §3).

## 3. Verifikasi yang dijalankan (VM ini, 11 Des 2026 ~01:00 WIB)

- `python3 -m py_compile` semua file `backend/app/**` — **OK**.
- `python -m unittest discover -s backend/tests -v` (venv `/tmp/aw-test-venv`,
  fastapi + sqlalchemy[asyncio] + pydantic + argon2-cffi + httpx + aiosqlite):
  **20 test OK (0.55 dtk)** — 13 office rules + 7 wiring baru:
  `/health` 200; office router 17 route; 5 endpoint proteksi → 401 tanpa
  token; token salah → 401; token agent tak dikenal → 401; token manusia
  → `GET /api/v1/knowledge` 200 `[]`; token manusia ke `/api/v1/agent/inbox` → 403.
- `python3 backend/tests/test_broadcast_monitor_keepalive.py` — **8/8 PASS**.
- **Total backend: 28 test lolos.**
- Gradle/Kotlin: cross-check manual semua referensi silang
  (ViewModel ↔ Screen ↔ DAO ↔ AppModule ↔ entity) — cocok; 2 dependensi
  hilang ditemukan dan ditambah (icons + hilt-navigation-compose).

## 4. Yang TIDAK terverifikasi (jujur)

- **Kotlin tidak pernah dikompilasi di VM ini** — tidak ada Android SDK,
  Gradle, atau kotlinc. Bukti pertama yang sah adalah GitHub Actions
  setelah push.
- **APK belum ada** — butuh push + Actions hijau.
- **Tidak ada Gradle wrapper** di repo — workflow pakai `gradle` dari
  `gradle/actions/setup-gradle@v3`, jadi tidak butuh wrapper.
- WebSocket hub (`app/ws`) belum ada — event hanya di-log.
- `AW_HUMAN_TOKENS` adalah seam dev — token issuance sungguhan
  (login Room PIN + Argon2 + lockout 5/15 menit) masih follow-up.
- Per-agent adapter dispatch (Solo + Remote) belum dipasang — queue
  worker dan Broadcast Remote sengaja fail-closed (`"no_adapter"` /
  `failed` per recipient).
- Solo briefing exact-alarm + Remote MonitorApi + file attach /
  attach ticket di Office + permukaan edit agent — follow-up.

## 5. Push + Actions (update 11 Des 2026 ~00:49 WIB)

1. **Token MASUK 11 Des ~00:46 WIB** via Secure Vault (`custom.github`,
   fine-grained PAT, akun switchchange terverifikasi via `GET /user`).
   Konektor doc: `~/workspace/custom-connectors/custom.github/CONNECTOR.md`,
   helper: `~/workspace/custom-connectors/custom.github/bin/github_api.py`.
2. **Push PERTAMA GAGAL 409** — GitHub API menolak buat blob di repo
   kosong. Perbaikan: commit awal via Contents API (`README.md`,
   commit eb5e17cc), lalu push_tree berhasil.
3. **Push BERHASIL 11 Des ~00:48 WIB:** 111 file, commit
   `9eee39aff339480fa99db8415bbae212ca0974ef`, branch `main`,
   https://github.com/switchchange/Agent-Workspace
4. **Actions run 1 GAGAL (14 detik):**
   https://github.com/switchchange/Agent-Workspace/actions/runs/48608675905
   — step "Set up Android SDK" (`android-actions/setup-android@v3`)
   failure, step Build/Upload ter-skip. Bukan (belum) error Kotlin.
   Log sedang dibaca lewat browser untuk pesan error persisnya.

## 6. APK JADI — run 7 SUKSES (11 Des 2026 ~01:53 WIB)

- Run 7: https://github.com/switchchange/Agent-Workspace/actions/runs/48620543579
  — completed success, commit `34846ee`
- Artifact: `agent-workspace-debug-apk`, 18.692.333 bytes (zip),
  sha256 a1811547f47fce9a6d5e67037b35fa57ee476e697bb710618320b1b738475598,
  berlaku sampai 9 Jan 2027
- APK lokal: `build/app-debug.apk`, 63,9 MB, 964 entries, AndroidManifest +
  15 dex, berisi `com/bubu/agentworkspace`, MainActivity, AgentWorkspaceApp
- Perjalanan run: 1) setup-android `sdkmanager tools` hilang → hapus step;
  2) Compose Compiler plugin Kotlin 2.0 wajib → tambah plugin;
  3) `hilt-workmanager` tidak ada → ganti `hilt-work`;
  4) tema Material3 butuh library View-system → tambah material 1.12.0;
  5) plugin Kotlin gagal diunduh (transien) → re-run, lalu 4 error Kotlin;
  6) QueueWorker Entity/String vs Item/enum + AttachmentKind → perbaiki;
  7) Dagger MissingBinding Map/lambda di OrchestratorService → injeksi
  AdapterRegistry + AgentDao konkret. Run 7 hijau.
- CATATAN: APK Debug pakai `applicationIdSuffix ".debug"` — package
  terpasang `com.bubu.agentworkspace.debug`, BUKAN release. Release
  (tanpa suffix, keystore sama v1/v2/v3) belum dibuat.

## 7. v1.1 — App Lock + Storage Permissions (11 Des 2026 ~07:56 WIB)

Desain lengkap: `docs/11-app-lock-storage-permissions.md`.
Isi: kunci aplikasi (biometrik fingerprint/face + fallback PIN/pola/
password sistem, atau PIN aplikasi 4–6 digit hash PBKDF2 + lockout
5x/15 mnt, re-lock 60 detik idle, toggle di Session wajib re-auth),
izin storage per versi Android (READ_EXTERNAL_STORAGE maxSdk 32,
READ_MEDIA_* API 33+, READ_MEDIA_VISUAL_USER_SELECTED API 34+,
tanpa MANAGE_EXTERNAL_STORAGE / WRITE_EXTERNAL_STORAGE),
file picker SAF sungguhan (OpenDocument, 20 MB, by reference),
ticket picker dari tiket yang ada, + Task disabled saat teks kosong
(bug "Attached:" kosong v1 diperbaiki).

- **Run 8 GAGAL:** https://github.com/switchchange/Agent-Workspace/actions/runs/48684333890
  — commit `326f32e`, 6 error Kotlin di `MainActivity.kt`: `setContent`
  dan `dp` belum di-import setelah pindah ke FragmentActivity, dan
  smart-cast `lockState` (delegated property) tidak mungkin.
  Log dibaca lewat helper `github_api.py logs` — perintah itu sempat
  rusak (http.client → SSL WRONG_VERSION_NUMBER lewat proxy VM);
  diperbaiki ke urllib (seperti `download`), dan log job ternyata
  plain text, bukan zip.
- **Run 9 SUKSES:** https://github.com/switchchange/Agent-Workspace/actions/runs/48685283111
  — completed success, commit `e79a973`
- Artifact: `agent-workspace-debug-apk` id `16474407555`,
  18.840.908 bytes (zip), dibuat 2026-12-11T00:55:28Z,
  berlaku sampai 10 Jan 2027
- APK lokal: `build/app-debug.apk` (v1.1, **menimpa APK v1.0** di path
  yang sama), 65 MB, 975 entries, AndroidManifest + 15 dex.
  Zip v1.1 tersimpan terpisah: `build/agent-workspace-debug-apk-v11.zip`
  (zip v1.0 lama tetap ada: `build/agent-workspace-debug-apk.zip`).
- Verifikasi marker di APK (dex + manifest biner UTF-16): `AppLockManager`,
  `BiometricPrompt`, "Lock Agent Workspace", `READ_MEDIA_VISUAL_USER_SELECTED`,
  `OpenDocument`, `PBKDF2WithHmacSHA256`, `app_lock_pin_hash`,
  "No tickets yet", "Use fingerprint", semua izin manifest, package
  `com.bubu.agentworkspace`, versionName `1.1.0` — semua ADA.
- Belum terverifikasi di HP sungguhan: prompt biometrik, setup PIN
  pertama, lockout, re-lock 60 detik, picker SAF, partial-access
  Android 14+. Uji di HP Master adalah verifikasi sesungguhnya.

## 7. PR #2 merge + perbaikan build (11 Des 2026, run 10 HIJAU)

Detail lengkap: `docs/12-pr2-merge-fix.md`.

- PR #2 (jimguneko, "Audit v1.1 fixes: OpenAI adapter + API key, Solo
  owner ADMIN + channel fix") disetujui Master; run pertamanya
  `48690162866` GAGAL — 2 error Kotlin di `MainActivity.kt:487-488`
  (Unresolved reference `adapterRegistry` / `apiKeyStore`). Klaim PR
  bahwa build sudah terverifikasi ternyata salah: sebelum disetujui,
  run itu `action_required`, tidak ada job yang jalan.
- Merge PR #2 via API: commit `86c93d0745a7a20ebda8dea3ca9e390776b29c56`.
  Akar masalah: dua field itu `@Inject` di `MainActivity`, tapi dipakai
  di composable top-level `AppNav` yang tidak melihat field activity.
- Perbaikan (commit `b7f9bbc8dc8e8eee384d613d25a940f0992b889a`):
  hanya `MainActivity.kt`, +8 baris — `adapterRegistry` dan
  `apiKeyStore` diteruskan sebagai parameter lewat `AppLockGate` →
  `AppNav` → `SessionTab`, mengikuti pola parameter yang sudah ada.
- **Run 10 SUKSES:** https://github.com/switchchange/Agent-Workspace/actions/runs/48697634066
  — completed success, commit `b7f9bbc`
- Artifact: `agent-workspace-debug-apk` id `16479497830`,
  18.851.121 bytes (zip), berlaku sampai 10 Jan 2027
- APK lokal: `build/app-debug.apk` (v1.1.0, versionCode 2 — tidak naik
  versi, menimpa APK v1.1 lama), 65 MB, 975 entries, 15 dex.
  Zip terpisah: `build/agent-workspace-debug-apk-v12.zip`
  (zip v1.1 lama tetap ada).
- Verifikasi marker di dex APK — semua ADA: `OpenAiAdapter`,
  `ApiKeyStore`, `gpt-4o-mini`, `api.openai.com`, `belum tersedia`,
  `Belum ada channel`, `AppLockManager`, `BiometricPrompt`.
- `JobRunner` Solo masih `"no_adapter"` (sengaja, PR #2). Belum
  terverifikasi di HP: tambah agent OpenAI + API key, chat dibalas
  adapter, buat channel di fresh install, logout menghapus key.

## 6. Keamanan (kebijakan signing key, docs/06)

- Keystore release **BELUM dibuat** — sengaja, Debug tidak butuhnya.
  Begitu dibuat untuk v1, keystore yang SAMA dipakai v2/v3 selamanya,
  tidak pernah regenerate, tidak pernah masuk Git (`.gitignore` sudah
  mengecualikan `*.keystore` / `*.jks` / `keystore.properties` / `.env` /
  `*.apk`), password tidak pernah dicatat.
- Tidak ada token/password di file, memory, atau chat mana pun dalam
  pekerjaan ini (satu-satunya token yang disebut hanyalah nama +
  metadata PAT; nilainya tidak diketahui Muse).

## 8. Phase 2 remainder — Groups D–E (11 Des 2026, resume)

- Group D (item 9, Skills + Role Prompts): commit `69797c79`, run 48716907719 — **success**. Restored stash Skills UI (adapted: new `SkillDao.linksForSkill`), wired `settings/skills` route, role prompt editor in Agent Detail, skill templates injected into dispatch prompts. `docs/13-pr3-merge-fix.md` pushed in this commit.
- Group E (item 17, custom avatars): commit `4df9f467`, run 48717630404 — **failure** (`MainActivity.kt:676` unresolved `reloadTick`); fix commit `a033836f`, run 48718245247 — **failure** (conflicting `val workingIds` duplicate); fix 2 commit `40f6c212`, run 48718855863 — **success** ✅.
- Final APK (run 48718855863): artifact id `16489566063`, zip 19,448,809 bytes, expires 10 Jan 2027. Local `build/app-debug-phase2.apk` 69,175,081 bytes (~66 MB), 976 entries, 17 dex, versionName 1.2.0 / versionCode 3. All new-feature dex markers verified present.
- Backend suite after resume: 59 discoverable OK + 8 standalone PASS = 67.
- **PUSH HOLD (11 Des ~12:14 WIB):** parent is installing a fixed debug keystore (GitHub Secrets) + workflow changes; no pushes after `40f6c21`. docs/14-phase2-remainder.md + docs/13 Group D/E sections + this entry are local-only until the hold lifts. The APK above uses the OLD random debug key — Master needs ONE final uninstall before later updates can install over.
