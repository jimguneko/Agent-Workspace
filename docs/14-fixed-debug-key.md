# Kunci debug tetap (fixed debug keystore)

Tanggal: 11 Des 2026. Perintah Master ~12:11 WIB: "ok gpp deh pake kunci debug,
nanti kunci release juga ada tersendiri".

## Masalah

APK debug v1.0–v1.2 tidak bisa update langsung di HP Master. Penyebab: setiap build
GitHub Actions jalan di mesin runner baru, dan AGP membuat debug keystore acak di
mesin itu. Setiap APK dikunci dengan kunci berbeda → Android menolak update.

## Solusi (debug saja, BUKAN release)

- Satu keystore debug dibuat sekali (PKCS#12, RSA 2048, alias `androiddebugkey`,
  berlaku 10.000 hari, CN "Agent Workspace Debug", O "Jimmy x Muse").
- Fingerprint SHA-256 sertifikat: `90:B8:3D:48:4F:E9:F0:CE:D5:95:DB:47:88:5B:18:28:4A:25:8E:13:B5:42:61:9B:7F:C3:AA:7D:A2:F6:C8:3D`
- Keystore disimpan di **GitHub Secrets** repo (bukan di Git):
  `DEBUG_KEYSTORE_BASE64`, `DEBUG_KEYSTORE_PASSWORD`, `DEBUG_KEY_ALIAS`,
  `DEBUG_KEY_PASSWORD`. Nilai password tidak dicatat di dokumen/chat manapun.
- File keystore + kunci privatnya disimpan di luar repo:
  `~/workspace/Agent-Workspace-signing/` (hanya di VM Muse, mode 600).
  File `.keystore` sudah masuk `.gitignore` — jangan pernah commit.
- Workflow (`.github/workflows/android_build.yml`) mendekode secret ke
  `debug.keystore` sebelum build; `app/build.gradle.kts` memakai signing config
  debug itu bila env `DEBUG_KEYSTORE_PATH` diisi.
- PR dari fork tanpa secrets otomatis fallback ke debug key bawaan AGP
  (build tetap jalan, hanya kuncinya acak seperti dulu).

## Penting: SATU kali uninstall terakhir

APK v1.2.0 yang sudah terpasang di HP Master dikunci kunci acak lama, jadi APK
berikutnya (kunci tetap) **tetap tidak bisa menimpa v1.2.0**. Master perlu uninstall
sekali lagi, pasang APK baru, dan sejak itu semua update debug berikutnya bisa
langsung menimpa tanpa uninstall — selama kunci debug ini tidak diganti.

## Bukan kunci release

Ini HANYA kunci debug. Kunci release (docs/06) tetap terpisah, HARUS TETAP SAMA
untuk v1/v2/v3, dan **BELUM dibuat**. Jangan pernah memakai keystore debug ini
untuk release, dan jangan pernah mengganti kunci debug ini tanpa mencatatnya —
kalau diganti, semua instalasi debug yang ada harus uninstall lagi.
