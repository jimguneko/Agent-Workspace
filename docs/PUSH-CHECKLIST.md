# Push Checklist — Agent Workspace → switchchange/Agent-Workspace

Repo sudah dibuat (Public, kosong): https://github.com/switchchange/Agent-Workspace
Akun: **switchchange** (gdrivereborn@gmail.com).
Token: fine-grained PAT **`Agent-Workspace-push`** (90 hari, habis 11 Mar 2027),
Contents Read/write, hanya repo ini. **Nilainya tidak pernah ditampilkan ke
Muse** — jangan tanya nilainya di chat biasa, jangan tulis di file mana pun.
Masukkan lewat Secure Vault / API-access card di chat utama.

## Keadaan lokal (11 Des 2026 ~01:00 WIB)
- `~/workspace/Agent-Workspace/` — semua file siap push (README, LICENSE MIT,
  .gitignore, workflow, kode Android + backend + docs).
- **Belum** `git init` / commit / push — sengaja, menunggu token masuk.
- `.gitignore` sudah mengecualikan `*.keystore`, `*.jks`,
  `keystore.properties`, `.env`, `*.apk`, `*.aab`, `build/`, `__pycache__/`.

## Langkah push (jalankan di chat utama, bukan sesi privat)
```bash
cd ~/workspace/Agent-Workspace

# 1. Inisialisasi repo lokal + remote (sekali saja)
git init -b main
git remote add origin https://github.com/switchchange/Agent-Workspace.git

# 2. Cek apa yang akan masuk — PASTIKAN tidak ada *.keystore / *.jks /
#    .env / *.apk di daftar ini. Kalau ada, berhenti dan laporkan.
git status --short
git add -A --dry-run | head -100

# 3. Commit
git add -A
git commit -m "Agent Workspace v1.0.0 — Android + FastAPI (Solo/Remote, Office, Broadcast, Monitor, Keep-Alive)"

# 4. Push — PAT dipakai sebagai PASSWORD (username: switchchange).
#    JANGAN tulis token di perintah / file. Cara aman:
git config credential.helper store
git push -u origin main
#    -> saat diminta username: switchchange
#    -> saat diminta password: tempel nilai PAT Agent-Workspace-push
#    (credential.helper store menyimpan di ~/.git-credentials agar
#    push berikutnya tidak minta lagi; file itu di luar repo.)
```

## Setelah push
1. Buka https://github.com/switchchange/Agent-Workspace/actions
2. Workflow **Android Build** harus jalan otomatis (push ke main, path `android/**`).
3. Tunggu selesai → unduh artifact **`agent-workspace-debug-apk`**
   (retention 30 hari) → `app-debug.apk` di dalamnya.
4. Kalau merah: baca log Actions, laporkan ke Muse (kemungkinan besar
   error kompilasi Kotlin — kode Kotlin belum pernah dikompilasi di VM ini).

## Kalau PAT hilang / tab token sudah ditutup sebelum disalin
- Token GitHub hanya ditampilkan sekali saat dibuat. Kalau tidak sempat
  disalin: buat PAT baru di https://github.com/settings/personal-access-tokens
  (nama bebas, 90 hari, Only select repositories → switchchange/Agent-Workspace,
  Contents Read/write, Metadata Read-only) lalu ulangi langkah 4.
- PAT lama yang hilang tidak bisa dilihat lagi — buat baru, jangan cari di file/chat.
