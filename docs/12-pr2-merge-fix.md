# PR #2 merge + perbaikan build — v1.1 lanjut (11 Des 2026)

## Ringkasan

PR #2 dari jimguneko (`audit-v1.1-fixes`) di-merge ke main, lalu build-nya
diperbaiki. Hasil akhir: **run 10 HIJAU**, APK debug v1.1.0 baru yang
sudah berisi fitur PR #2 (adapter OpenAI + API key di Keystore, + Channel
di fresh install).

## Yang terjadi, urut

1. **PR #2 disetujui Master, run-nya jalan, GAGAL** — run
   `48690162866` (job `149686566943`, 1 mnt 36 dtk), tepat 2 error Kotlin:
   - `MainActivity.kt:487:39` — Unresolved reference `adapterRegistry`
   - `MainActivity.kt:488:35` — Unresolved reference `apiKeyStore`
   - Klaim di badan PR bahwa "build diverifikasi lewat GitHub Actions"
     ternyata salah: sebelum disetujui, run itu berstatus
     `action_required` dan tidak ada job yang pernah jalan (PR dari fork
     ditahan GitHub sampai pemilik repo menyetujui).
2. **Merge PR #2** — `PUT /pulls/2/merge`, berhasil.
   Merge commit `86c93d0745a7a20ebda8dea3ca9e390776b29c56`
   ("Merge pull request #2 from jimguneko/audit-v1.1-fixes").
   Tidak bisa push perbaikan ke fork jimguneko (PAT Muse hanya punya
   akses ke repo switchchange), jadi perbaikan dilakukan di main setelah
   merge, sesuai rencana.
3. **Run merge commit ikut GAGAL** — run `48697379603` di commit
   `86c93d0`, error yang sama (sudah diduga: merge tidak mengubah kode
   yang rusak).
4. **Perbaikan (commit `b7f9bbc8dc8e8eee384d613d25a940f0992b889a`)** —
   hanya `MainActivity.kt`, 8 baris ditambah, tidak ada yang diubah
   selain itu (lihat § "Akar masalah" di bawah).
5. **Run 10 HIJAU** — run `48697634066`, job `149688827552`
   "Build Debug APK", completed success.

## Akar masalah

`adapterRegistry` dan `apiKeyStore` memang sudah di-inject sebagai field
`MainActivity` (`@Inject lateinit var`, baris 127–128) dan provider-nya
ada di `AppModule` (`provideAdapterRegistry`, `provideApiKeyStore`).
Tapi baris 487–488 yang memakainya berada di dalam composable
`AppNav(...)` — sebuah fungsi top-level, BUKAN member `MainActivity`.
Field activity tidak terlihat dari sana. `AppLockGate` dan `AppNav`
menerima `agentDao`, `roomDao`, `ticketDao`, `keepAliveUseCase`,
`monitorUseCase` sebagai parameter, tapi PR lupa meneruskan dua yang
baru ini.

## Perbaikan

Diteruskan sebagai parameter, mengikuti pola yang sudah ada:

- `setContent` → `AppLockGate(..., adapterRegistry, apiKeyStore)`
- `AppLockGate` menerima keduanya, meneruskan ke `AppNav`
- `AppNav` menerima keduanya, meneruskan ke `SessionTab` (baris
  487–488 yang tadinya error)

Tidak ada redesign, tidak ada file lain yang disentuh.

## APK hasil (run 10)

- Run: https://github.com/switchchange/Agent-Workspace/actions/runs/48697634066
  — completed success, commit `b7f9bbc`
- Artifact: `agent-workspace-debug-apk` id `16479497830`,
  18.851.121 bytes (zip), berlaku sampai 10 Jan 2027
- APK lokal: `build/app-debug.apk` (v1.1.0, versionCode 2 — **tidak
  naik versi**, menimpa APK v1.1 lama di path yang sama), 65 MB,
  975 entries, AndroidManifest + 15 dex.
  Zip tersimpan terpisah: `build/agent-workspace-debug-apk-v12.zip`
  (zip v1.1 lama tetap ada: `build/agent-workspace-debug-apk-v11.zip`).
- Verifikasi marker di dex APK — semua ADA: `OpenAiAdapter`,
  `ApiKeyStore`, `gpt-4o-mini`, `api.openai.com`, `belum tersedia`
  ("Adapter untuk $provider belum tersedia"), `Belum ada channel`,
  `AppLockManager`, `BiometricPrompt`, `com/bubu/agentworkspace`,
  `MainActivity`.

## Yang sekarang bisa dilakukan aplikasi (fitur PR #2)

- **Adapter OpenAI sungguhan** — `OpenAiAdapter.kt` (POST ke
  `api.openai.com/v1/chat/completions`, model default `gpt-4o-mini`).
  Dialog Add Account punya kolom API key (gaya password); key disimpan
  terenkripsi AES-256/GCM di Android Keystore, adapter didaftarkan ke
  `AdapterRegistry`. Saat agent dihapus / logout sesi: adapter
  di-unregister dan key dihapus dari Keystore. Adapter dibangun ulang
  dari key tersimpan saat cold start.
- **Provider lain jujur** — Anthropic / Gemini / DeepSeek / Custom
  menampilkan "adapter belum tersedia", tidak pura-pura jalan.
- **+ Channel di fresh install** — pemilik Solo dijadikan ADMIN saat
  layar Office dibuka, jadi tombol "+ Channel" muncul. `sendMessage()`
  tanpa channel menampilkan error "Belum ada channel — buat channel
  dulu", bukan diam-diam gagal.

## Yang BELUM berubah / belum terverifikasi

- `JobRunner` Solo masih `"no_adapter"` — sengaja (PR #2): dispatch
  antrean butuh pemetaan ticket → agent → prompt, dikerjakan terpisah.
- Belum terverifikasi di HP sungguhan: tambah agent OpenAI + isi API
  key, kirim pesan dan dibalas adapter, buat channel di fresh install,
  logout menghapus key. Uji di HP Master adalah verifikasi
  sesungguhnya.
- Release keystore **tetap BELUM dibuat** (docs/06); ini debug APK
  dengan suffix `.debug`, package name tidak berubah.
