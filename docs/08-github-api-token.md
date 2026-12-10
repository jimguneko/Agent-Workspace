# GitHub Developer API Token — Agent Workspace

Perintah Master, 11 Des 2026 ~00:29 WIB:
"jangan lupa buat api developer dan ambil api nya"

## Maksudnya
Buat GitHub Personal Access Token (Developer Settings → Personal access
tokens) untuk akun yang dipakai repo ini, supaya kode lokal bisa di-push
lewat git/API — terutama karena pembuatan repo lewat browser GitHub
berulang kali gagal ("Something went wrong!").

## Rencana (dikerjakan SETELAH login GitHub berhasil)
Login saat ini masih menunggu kode verifikasi sekali pakai dari GitHub.
Setelah login berhasil:

1. Buka Settings → Developer settings → Personal access tokens →
   Fine-grained tokens → Generate new token.
2. Nama token: `Agent-Workspace-push`
3. Expiration: 90 hari (atau sesuai pilihan Master — catat tanggalnya di sini).
4. Repository access: hanya `Agent-Workspace` (bukan All repositories).
5. Permissions: Contents = Read and write (untuk push).
   TIDAK perlu permission lain.
6. Token HANYA tampil sekali saat dibuat — salin dan simpan di Secure Vault,
   JANGAN ditulis di chat, file, atau memory.
7. Pakai token itu untuk push lokal:
   `git remote add origin https://github.com/<akun>/Agent-Workspace.git`
   lalu push dengan token sebagai password (via credential helper / env,
   bukan di URL yang tercatat di git log).

## Aturan keamanan
- Token TIDAK BOLEH masuk Git, file `.env`, atau `MEMORY.md`.
- Kalau token bocor / sudah tidak dipakai: revoke di GitHub, buat baru.
- Token ini BUKAN signing key APK — itu aturan terpisah di
  `docs/06-signing-key-policy.md` (keystore tetap sama v1/v2/v3).

## Status
- 11 Des 2026 ~00:31 WIB: **DIBUAT** — Fine-grained PAT `Agent-Workspace-push`,
  akun switchchange (gdrivereborn@gmail.com), repo
  https://github.com/switchchange/Agent-Workspace
- Expiration: 90 hari, berakhir **11 Mar 2027**
- Scope: Only select repositories — hanya switchchange/Agent-Workspace
- Permissions: Contents Read and write, Metadata Read-only (otomatis GitHub)
- Status: "Never used" (belum pernah dipakai)
- Nilai token TIDAK dicatat di file ini / chat — hanya tampil sekali di
  GitHub. Master harus salin sendiri dari tab yang masih terbuka, lalu
  simpan di Secure Vault. Kalau tab sudah ditutup sebelum disalin, token
  harus dibuat ulang.
- **Token pertama HILANG (tab tertutup sebelum disalin, 11 Des ~00:37 WIB):**
  `Agent-Workspace-push` tetap terdaftar "Never used" tapi nilainya
  tidak bisa dilihat lagi — jangan dipakai, revoke saja bila sudah
  ada penggantinya.
- **Token pengganti DIBUAT 11 Des 2026 ~00:42 WIB:** `Agent-Workspace-push-2`,
  90 hari sampai 11 Mar 2027, hanya switchchange/Agent-Workspace,
  Contents Read and write. Tab dibiarkan TERBUKA di halaman token —
  Master salin dulu, lalu input lewat tautan aman (bukan di chat).
