# Signing Key Policy — Agent Workspace (WAJIB, TIDAK BOLEH GANTI)

Perintah Master, 11 Des 2026 ~00:01 WIB:
"jangan lupa key kamu pegang seterusnya misal update v1 v2 v3 key tetap sama
bisa langsung update apk tanpa uninstall versi lama"

## Aturan

1. **SATU keystore release untuk selamanya.** v1, v2, v3, dst. memakai
   keystore + key alias + password yang SAMA.
2. **Jangan pernah ganti / regenerate key** hanya karena ganti versi,
   ganti laptop/VM, atau ganti CI. Kalau key hilang/berganti, Android
   menolak update (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`) dan user
   WAJIB uninstall dulu — data lokal (Room) ikut hilang. Itu yang
   harus dicegah.
3. **Keystore TIDAK BOLEH masuk Git.** Tidak di-commit ke repo publik
   `Agent-Workspace` (MIT, Public). File `.keystore` / `.jks` masuk
   `.gitignore`.
4. **Penyimpanan keystore:**
   - Satu salinan utama di Secure Vault / penyimpanan aman Master
     (bukan di chat, bukan di file biasa, bukan di memory).
   - Satu salinan backup terenkripsi di tempat aman kedua yang hanya
     Master yang tahu.
   - Password keystore + key password disimpan di tempat yang sama
     amannya — TIDAK ditulis di repo, di `MEMORY.md`, atau di chat.
   - Di sini hanya dicatat: lokasi penyimpanan dan fingerprint-nya,
     bukan password / isi key-nya.
5. **CI (GitHub Actions `android_build.yml`):** build release memakai
   keystore yang sama dari GitHub Secrets (base64 keystore + alias +
   password sebagai secret). Build debug boleh pakai debug key bawaan,
   tapi APK release / APK yang dibagikan ke user HARUS pakai key ini.
   Ganti secret CI = ganti key = DILARANG tanpa perintah eksplisit Master.
6. **Verifikasi sebelum rilis v-baru:** sebelum publish v2/v3, cek
   fingerprint SHA-256 signing key APK baru SAMA dengan APK v1:
   `apksigner verify --print-certs app-release.apk`
   Kalau fingerprint beda → STOP, jangan rilis, lapor ke Master.
7. **Package name juga tetap:** `com.bubu.agentworkspace` tidak boleh
   ganti. Ganti package + key sama pun tetap dianggap aplikasi beda.

## Status saat ini (11 Des 2026)

- Keystore release **BELUM dibuat** — repo baru sampai tahap kode
  (Broadcast/Monitor/Keep-Alive selesai, Office sedang jalan).
  Belum ada file `*.keystore` / `*.jks` di repo, belum ada Gradle /
  AndroidManifest / Hilt module.
- Langkah berikutnya sebelum rilis v1: buat SATU keystore release,
  simpan sesuai aturan di atas, catat fingerprint SHA-256-nya di
  dokumen ini (bukan password-nya), lalu kunci aturan ini.
- Sampai keystore itu dibuat, JANGAN klaim APK release sudah bisa
  update tanpa uninstall.

## Checklist rilis

- [ ] Keystore release dibuat (satu kali, selamanya)
- [ ] Backup terenkripsi di tempat aman kedua
- [ ] Fingerprint SHA-256 dicatat di sini
- [ ] GitHub Secrets CI diisi dari keystore yang sama
- [ ] `apksigner verify` v-baru vs v-lama: fingerprint SAMA
- [ ] Update APK diuji install di atas v-lama tanpa uninstall
