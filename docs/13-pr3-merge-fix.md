# PR #3 merge + build fix (v1.2.0)

Tanggal: 11 Des 2026. Repo: `switchchange/Agent-Workspace`.

## Merge

- PR #3 (`jimguneko:v1.1-complete`, head `2e6c993`, 40 file +3774/−783) di-merge via API
  (PUT merge) — merge commit `da6c61182097209b56079e4d85565ed9327b9f02`.
- Sebelum merge, PR #3 mergeable true (sudah rebase ke main `fccca02`), tetapi build-nya
  merah — klaim "build terverifikasi" di body PR belum terbukti, pola yang sama seperti PR #2.
- Perintah Master 11 Des ~11:17 WIB: adopsi dan merge PR #3; perintah STOP PUSH 11:08 WIB
  dicabut untuk merge ini, dan 11:18 WIB Master memerintahkan lanjut kerja.

## Build merah → hijau (4 putaran perbaikan)

Semua error adalah kesalahan kompilasi Kotlin di `main`, bukan klaim kosong:

| Putaran | Run | Error | Perbaikan |
| --- | --- | --- | --- |
| merge | 48712239853 | KSP `[MissingType]`: `AppDatabase` merujuk tipe yang tidak ada | — (diagnosis) |
| 1 | 48713166405 | KSP cascade `error.NonExistentClass` | +1 baris: `import ...dao.RoomDao` di `AppDatabase.kt` (commit `1b00196`) |
| 2 | 48714044057 | KSP cascade, root baru: `DashboardViewModel` param ke-6 `error.NonExistentClass` | +1 baris: `import ...ai.adapter.UsageRecorder` di `DashboardViewModel.kt` (commit `3f1f770`) |
| 3 | 48714935546 | KSP cascade, semua trace → `provideRoomDao` return type `error.NonExistentClass` | +1 baris: `import ...dao.RoomDao` di `AppModule.kt` (commit `5d65bbb`) |
| 4 | 48715718182 | **SUCCESS** ✅ | 2 error Kotlin biasa: `val infoError` ganda di `OfficeViewModel.kt` (baris 443 & 517, yang kedua diganti `infoError2`, commit `4ed1103`) + `LocaleListCompat.getEmpty()` tidak ada di core-ktx 1.13.1 → `LocaleListCompat.create()` di `LanguageSettings.kt` |

Pola yang berulang: file yang memakai `RoomDao` / `UsageRecorder` tapi lupa meng-import-nya
(`RoomDao` dideklarasikan di `AgentDao.kt`, `UsageRecorder` di `AgentAdapter.kt`).
`ApiKeyStore.kt` sempat dicurigai memakai `UsageRecorder`, ternyata hanya disebut di komentar —
tidak perlu import.

Catatan: putaran 2 sempat diawali Gradle daemon yang mati mendadak saat startup
("The daemon has terminated unexpectedly on startup attempt #1") — build tetap jalan
setelah retry, bukan penyebab error.

## APK hasil (v1.2.0)

- Run hijau: **48715718182**, commit `4ed1103bcbe7a7f6a3c39e224cbe4cad48d58cbe`.
- Artifact id `16487823004` (`agent-workspace-debug-apk`, 19.390.893 byte, berlaku s.d.
  10 Jan 2027), zip `build/agent-workspace-debug-apk-v12-pr3.zip`.
- APK `build/app-debug.apk`: **66 MB**, 976 entries, 17 dex, manifest ada,
  versionCode 3 / versionName **1.2.0**, package `com.bubu.agentworkspace.debug`
  (update langsung menimpa v1.1).
- Marker terverifikasi di dex: `AnthropicAdapter`, `GeminiAdapter`, `OpenAiAdapter`,
  `SettingsScreen`, `SeedDataInitializer`, `AuditLog`, `AppLockManager`,
  `BiometricPrompt`, `MainActivity` — semua ADA.

## Isi PR #3 yang sekarang ada di APK

- 5 adapter provider: OpenAI / DeepSeek / Custom (OpenAI-compatible), Anthropic
  (Messages API), Gemini (`generateContent`).
- Live Office chat: `@ai` / `@all` / `@openai` / `@gemini` / `@NamaAgen` memicu adapter,
  indikator `Waiting: <NamaAgen>`, balasan AI diposting ke room; `+ Task` membuat
  `TicketEntity` sungguhan; Moderator Banner; Broadcast Dashboard & Office;
  `JobRunner` mengeksekusi tiket antrean pakai adapter nyata (`IN_PROGRESS → REVIEW`).
- Settings: bahasa ID/EN, Solo/Remote + Tailscale URL + Room ID + PIN + tes `/health`,
  cek VPN & IP publik, jadwal Morning Briefing WIB, kontrol seed data, stream Audit Log.
- Seed data: 3 manusia, 10 agen contoh, 3 channel, knowledge SOP, 5 tiket contoh.
- Room v3+ (di main sudah v6, 22 entities) + tabel `audit_logs`; Docker Compose +
  Dockerfile + WebSocket hub `/ws/rooms/{room_id}`.
- Perbaikan: HiltWorker/KSP, `ApiKeyStore` `.setKeySize(256)` + trim, `AdapterRegistry`
  `ConcurrentHashMap`, perbaikan coroutine leak.

## Syarat perangkat (Master, 11 Des 2026 ~11:32 WIB)

APK boleh besar, RAM minimal **6 GB** (awalnya Master bilang 8 GB, lalu dikoreksi jadi 6 GB).

## Belum terverifikasi di HP sungguhan

Tambah agent (OpenAI/Anthropic/Gemini) + isi API key, chat dibalas adapter, buat channel
di fresh install, Settings (ganti bahasa, cek IP), seed data di first launch, App Lock,
pemilih file. Antrean tiket Solo via `JobRunner` kini memakai adapter nyata (bukan lagi
`no_adapter` klaim PR #3) — perlu tes kirim tiket dan lihat pindah ke REVIEW.
