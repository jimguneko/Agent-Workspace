# GitHub Build Readiness — Agent Workspace

Keputusan Master, 11 Des 2026 ~00:09 WIB: build Kotlin/Gradle/Jetpack
LEWAT GITHUB ACTIONS saja, nanti saat login. TIDAK pasang Android SDK
di sandbox (RAM sandbox tinggal ~500 MB kosong, VM diganti berkala).

## Sudah siap (lokal)
- `.github/workflows/android_build.yml` — build Debug APK, upload artifact 30 hari.
  Pakai `gradle` langsung (bukan `./gradlew`) supaya jalan tanpa wrapper.
- `android/settings.gradle.kts`, `android/build.gradle.kts`,
  `android/app/build.gradle.kts` (minSdk 31, targetSdk 35,
  package `com.bubu.agentworkspace`, version 1.0.0),
  `android/gradle.properties`, `android/app/src/main/AndroidManifest.xml`.
- `.gitignore` — `*.keystore`, `*.jks`, `keystore.properties`, `.env`
  tidak akan ter-commit.
- Kode Broadcast/Monitor/Keep-Alive + Office/Queue/Briefing sudah ada.
  Test Python: 8/8 + 13 test lolos.

## Status 11 Des 2026 ~01:00 WIB — blocker 1–4 SELESAI (autopilot)
Lihat `docs/09-apk-autopilot-notes.md` untuk rincian.

1. ✅ **WorkManager dep** — `work-runtime-ktx:2.9.0` + `hilt-workmanager:1.2.0`
   di `app/build.gradle.kts`. (Bonus: `material-icons-extended:1.7.0`
   dan `hilt-navigation-compose:1.2.0` juga ditambah — dipakai
   MainActivity, sebelumnya tidak ada.)
2. ✅ **AppDatabase v2** — 15 entity + 12 DAO terdaftar, `MIGRATION_1_2`
   eksplisit (tanpa destructive fallback).
3. ✅ **MainActivity / AgentWorkspaceApp / Hilt module / tema** — dibuat:
   `MainActivity.kt` (bottom nav Dashboard/Office/Monitor/Session +
   agent detail), `AgentWorkspaceApp.kt`, `di/AppModule.kt`,
   `ui/dashboard/` (ViewModel + Screen), `res/values/themes.xml`,
   `res/values/colors.xml`, launcher icon, `proguard-rules.pro`.
   Manifest: default WorkManager initializer dihapus (`tools:node="remove"`).
4. ✅ **Backend `main.py`** — Office router terdaftar (17 route),
   session factory + token verifier (`aw_...` + `AW_HUMAN_TOKENS`) +
   event emitter (log) + queue worker jalan di lifespan. Test wiring
   baru: 7 test, total backend 28 test lolos (20 unittest + 8 skrip).
   Bonus: model `users`/`agents`/`rooms` ditambah (`models/core.py` +
   migrasi `database/migrations/003_core_tables.sql`) — sebelumnya
   tidak ada sehingga `create_all` gagal.
5. **Gradle wrapper (opsional)** — tetap tidak ada; workflow pakai
   `gradle` dari `gradle/actions/setup-gradle@v3`, tidak butuh wrapper.
6. **Signing release (nanti, sebelum v1)** — keystore SAMA untuk
   v1/v2/v3, via GitHub Secrets. Lihat `docs/06-signing-key-policy.md`.
   Build Debug tidak butuh ini.

## Yang masih menghalangi APK (11 Des 2026 ~01:00 WIB)
- **Token GitHub belum masuk ke Muse** — PAT `Agent-Workspace-push`
  (akun switchchange, habis 11 Mar 2027) dibuat di browser, nilainya
  tidak pernah ditampilkan ke Muse. Tanpa token, push tidak bisa jalan.
  Lihat `docs/PUSH-CHECKLIST.md`.
- **Kotlin belum pernah dikompilasi** — tidak ada Android SDK / Gradle
  di VM ini. Build pertama yang benar-benar membuktikan semuanya
  adalah GitHub Actions setelah push.

## Saat login GitHub nanti
1. Repo sudah dibuat: Public `Agent-Workspace` (akun **switchchange**,
   bukan jimguneko) — https://github.com/switchchange/Agent-Workspace
2. Push isi `~/workspace/Agent-Workspace/` ini (lihat `docs/PUSH-CHECKLIST.md`).
3. Buka tab Actions → lihat build Debug APK → unduh dari Artifacts.
4. Kalau merah, baca log Actions — kemungkinan besar dari kode Kotlin
   yang belum pernah dikompilasi di VM ini.
