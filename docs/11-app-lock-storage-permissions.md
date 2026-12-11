# v1.1 — App Lock + Storage Permissions (Android 12–17+)

Tanggal: 11 Des 2026
Versi aplikasi: 1.1.0 (versionCode 2)
Dasar: audit video v1 — `docs/10-video-audit-v1.md` §4 bug 1–2
(File/Ticket hanya snackbar "next iteration", + Task menambah "Attached:" kosong).

## 1. App lock (kunci aplikasi saat dibuka)

### Alur
- **First run setelah update:** layar setup muncul SEBELUM konten apa pun.
  Master memilih: **fingerprint / face** (bila HP mendukung) atau **PIN aplikasi
  4–6 digit**, atau "Not now" (kunci mati, bisa dinyalakan belakangan dari
  tab Session).
- **Setiap cold start** — dan setiap kembali dari background setelah idle
  **60 detik** — layar kunci muncul lagi sebelum Dashboard terlihat.
- **Biometrik:** `BiometricPrompt` dengan
  `BIOMETRIC_STRONG or DEVICE_CREDENTIAL`, jadi fingerprint/face jatuh
  otomatis ke PIN / pola / password sistem bila biometrik gagal atau
  tidak ada. Tidak ada secret yang disimpan aplikasi untuk metode ini —
  Android yang memverifikasi.
- **PIN aplikasi:** hanya hash tersimpan (lihat §1.1). Layar kunci
  menampilkan sisa percobaan dan lockout.
- **Session screen:** kartu "App lock" dengan toggle + ganti metode
  (PIN ↔ fingerprint/face) + "Change PIN". **Mematikan kunci wajib
  re-auth dulu** (biometrik/PIN) — tidak bisa dimatikan diam-diam oleh
  orang yang memegang HP Master dalam keadaan terbuka.

### 1.1 Penyimpanan PIN — penyimpangan yang disengaja dari Argon2
Aturan Room PIN memakai Argon2 di backend Python. Di Android tidak ada
Argon2 di standard library; membundel library Argon2 JVM native akan
menambah blob `.so` ke APK untuk PIN 4–6 digit yang sudah dilindungi
lockout. Yang dipakai: **PBKDF2-HMAC-SHA256, 210.000 iterasi, salt acak
16 byte, kunci 32 byte**, disimpan sebagai `pbkdf2-sha256-v1:<base64>`
di DataStore `app_settings` (satu DataStore dengan keep-alive).
Perbandingan constant-time (`MessageDigest.isEqual`). Format hash
berversi, jadi bila nanti ada library Argon2 native, hanya fungsi
`hashPin()` di `security/AppLock.kt` yang berubah.

### 1.2 Lockout
Sama seperti aturan Room PIN: **5x salah → kunci 15 menit**.
Percobaan gagal direset saat berhasil. Tidak ada backdoor dan tidak ada
"lupa PIN" di dalam aplikasi: PIN yang lupa hanya bisa dihapus dengan
clear data / reinstall — dan itu ikut menghapus database Room lokal.
Trade-off ini tertulis di layar kunci, bukan disembunyikan.

### 1.3 File yang terlibat
- `security/AppLock.kt` — `AppLockManager` (DataStore), `LockMethod`,
  `PinResult`, lockout, PBKDF2.
- `ui/lock/LockScreens.kt` — `LockSetupScreen`, `PinCreateForm`, `AppLockScreen`.
- `MainActivity.kt` — `FragmentActivity` (BiometricPrompt wajib ini,
  bukan ComponentActivity), `AppLockGate`, `BiometricPrompt` +
  `requestBiometricAuth()`, re-lock 60 detik via lifecycle observer,
  overlay Session (setup / verify-disable / verify-change-PIN /
  verify-switch-method).
- `ui/session/SessionScreen.kt` — kartu "App lock".
- Dependensi baru: `androidx.biometric:biometric:1.1.0` (stabil).
  `androidx.security:security-crypto` TIDAK dipakai — hash PIN di
  DataStore sudah cukup (hash tanpa PIN tidak berguna), dan
  EncryptedSharedPreferences alpha menambah risiko gagal di
  Keystore device tertentu; kunci yang rawan (API key provider) tetap
  di Android Keystore sesuai desain awal.

## 2. Storage — izin baca/tulis per versi Android

### 2.1 Manifest (`AndroidManifest.xml`)
| Izin | Berlaku |
|---|---|
| `READ_EXTERNAL_STORAGE` + `maxSdkVersion="32"` | Android 12 ke bawah saja |
| `READ_MEDIA_IMAGES` / `READ_MEDIA_VIDEO` / `READ_MEDIA_AUDIO` | Android 13+ (API 33+) |
| `READ_MEDIA_VISUAL_USER_SELECTED` | Android 14+ (API 34+, akses "selected photos only") |
| `USE_BIOMETRIC`, `USE_FINGERPRINT` | Kunci aplikasi |
| `android.hardware.fingerprint` `required="false"` | HP tanpa fingerprint tetap bisa install |

**Sengaja TIDAK diminta:** `WRITE_EXTERNAL_STORAGE` (legacy, diabaikan
Android modern) dan `MANAGE_EXTERNAL_STORAGE` ("All files access" —
risiko kebijakan Play, aplikasi ini tidak butuh). Tidak ada izin tulis
luas; baca/tulis lewat jalur scoped di bawah.

### 2.2 Alur runtime (`security/StoragePermissions.kt`)
- **Android 13+:** TIDAK ada prompt izin sama sekali sebelum file picker.
  Picker SAF (`OpenDocument`) memberi akses per-file sendiri.
- **Android 12 ke bawah:** minta `READ_EXTERNAL_STORAGE` dulu
  (`RequestMultiplePermissions`), baru picker dibuka.
- **Android 14+ partial grant:** bila user hanya memberi "selected
  photos", aplikasi mendeteksi `READ_MEDIA_VISUAL_USER_SELECTED`
  tanpa media penuh, memberi tahu lewat snackbar, dan tetap jalan —
  picker SAF tetap bisa memilih satu file apa pun.
- **File yang dipilih:** `takePersistableUriPermission` (bonus; bila
  gagal, grant sekali-pakai tetap cukup), nama + ukuran dibaca lewat
  `ContentResolver` (`OpenableColumns`), **maks 20 MB** (aturan lama,
  ditegakkan sebelum attach + di ViewModel saat kirim), disimpan
  **by reference (content URI)** — tidak pernah base64 inline.

### 2.3 Simpan / export
Aplikasi v1.1 belum punya fitur export/simpan file, jadi tidak ada
kode tulis yang ditambahkan (tidak ada dead code). Aturan yang
ditetapkan: saat fitur export ada, file yang disimpan HARUS lewat
**MediaStore** (mis. Downloads) atau **SAF** (`CreateDocument`) —
tanpa izin tulis luas, dan tetap jalan di Android 12–17+.

### 2.4 Tombol File / Ticket / + Task — sekarang
- **📎 File:** membuka pemilih file Android (SAF `OpenDocument`,
  `*/*`). File terpilih muncul sebagai "Attached: \<nama file\>".
- **🎫 Ticket:** membuka dialog pilih tiket yang sudah ada (judul +
  state). Bila belum ada tiket sama sekali, muncul pesan jujur
  "No tickets yet — create a task first" — tidak ada picker palsu.
- **+ Task:** **disabled saat kolom pesan kosong** dan dijaga juga di
  handler — bug "Attached:" kosong dari audit v1 (§4.1) hilang.
  Render lampiran juga diperbaiki: nama kosong jatuh ke nama jenis
  ("file"/"Task") alih-alih string kosong.

## 3. Yang TIDAK berubah
- Package `com.bubu.agentworkspace` (+ `.debug` untuk debug) — tetap.
- Keystore release: **BELUM dibuat** (docs/06). v1.1 ini debug APK;
  aturan "satu keystore selamanya" tetap berlaku saat release dibuat.
- Ticket state machine, Solo/Remote isolation, RBAC, Argon2 backend —
  tidak disentuh.

## 4. Yang belum terverifikasi di HP sungguhan
- Build CI (GitHub Actions) adalah verifikasi yang dijalankan di sini:
  kompilasi Kotlin + dex + manifest. **Perilaku runtime belum diuji
  di HP**: prompt biometrik di HP Master (fingerprint/face + fallback
  PIN sistem), alur setup PIN pertama, lockout 5x/15 menit, re-lock
  60 detik, picker SAF di Android Master, dan partial-access Android 14+.
  Uji pertama di HP Master adalah verifikasi sesungguhnya — bila prompt
  biometrik tidak muncul / PIN ditolak, laporkan dan v1.1.1 menyusul.
- Perangkat uji yang dipakai Master sebelumnya merekam video di
  07:30 WIB; versi Android HP Master belum dicatat — mohon konfirmasi
  saat uji v1.1 (pengaturan → tentang ponsel) supaya perilaku
  per-versi di atas bisa dicentang.
