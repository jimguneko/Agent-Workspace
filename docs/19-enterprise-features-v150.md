# Enterprise Features v1.5.0 (di atas PR #4 v1.4.0)

Dua tahap terpisah: (A) PR #4 jimguneko di-merge sungguhan ke main
(merge commit `df4bdaa`, dari v1.2.3 `c969077`), build hijau sebagai
v1.4.0. (B) Dokumen ini: 7 fitur enterprise Master di atasnya,
v1.5.0 versionCode 8, Room v6 -> v7 (migrasi non-destruktif:
`agents.proxyId`, tabel `proxy_pool`, `scheduled_notifications`).

## Audit: sudah ada vs baru

| Fitur | Sudah ada | Baru di v1.5.0 |
|---|---|---|
| Backup & Sync | — | Export/import terenkripsi passphrase + LAN sync QR/manual |
| Proxy | Proxy manual per akun + VPN/IP check + ProxyClientBuilder | Proxy Pool CRUD, Test Proxy (exit IP/latency/health), assign per agen, WebView ProxyController |
| Cookie | Cookie vault terenkripsi (fallback WebView) | Export/import cookie string dengan masking + konfirmasi |
| Notifikasi | WorkManager (queue/briefing), POST_NOTIFICATIONS | Jadwal pengingat user, harian, RECEIVE_BOOT_COMPLETED |
| Approval | ApprovalPolicy 4-eyes, self-approve per agen | Auto-Approve global (default OFF) + Danger Detection kata kunci ID/EN yang bisa diedit + audit |
| External Agent | Provider CUSTOM + Base URL + model + API key Keystore, ikut chat/tiket/broadcast | Label "External API Agent" + Test Connection |
| Skills | CRUD, assign, transfer, validasi anti-API-key | Tombol Duplikat; assign banyak agen lewat picker |

## 1. Encrypted Backup & LAN Sync
Bundle JSON (file database Room + semua secret Keystore yang
didekripsi sesaat) dienkripsi AES-256-GCM, kunci dari passphrase
user via PBKDF2-HMAC-SHA256 210.000 iterasi + salt acak 16 byte.
Kunci Android Keystore tidak bisa pindah perangkat, jadi passphrase
yang membuat file portabel — API key/cookie di dalamnya hanya
seaman passphrase-nya. Import memulihkan DB dan mengenkripsi ulang
secret ke Keystore perangkat tujuan; aplikasi perlu dibuka ulang.
LAN sync: server TCP sekali pakai di Wi-Fi yang sama, token acak,
batas 5 menit, QR berisi `host:port:token` (input manual + scan
kamera tersedia). Bundle tetap terenkripsi passphrase selama
transfer; server mati setelah satu unduhan/timeout.

## 2. Advanced Proxy Management
Settings -> Enterprise -> Proxy Pool: tambah HTTP/SOCKS5
(host/port/user/pass), Tes Proxy (exit IP via api.ipify.org,
latency, health tersimpan), pasang ke agen individual (field agen +
slot password Keystore diperbarui, jadi panggilan API agen itu lewat
proxy tersebut), hapus. Password proxy hanya di Keystore
(`proxypool_<id>` / `proxypass_<agentId>`), tidak tampil, tidak di
log, masuk backup hanya dalam bundle terenkripsi passphrase.
Batasan jujur WebView: AndroidX `ProxyController` bersifat
process-global, bukan per-profil — tombol "Pakai di WebView"
menerapkannya global selama agen itu aktif, bukan isolasi penuh
per agen.

## 3. Session Cookie Import/Export
Untuk agen MUSE_WEB: export header Cookie aktif (masking default,
tampilkan hanya atas aksi eksplisit, salin wajib konfirmasi),
import string `nama=nilai; ...` untuk masuk instan. Nilai tidak
pernah di-log; audit hanya mencatat jumlah pasang. Peringatan
dwibahasa di UI. Cookie hasil import disimpan terenkripsi di vault
Keystore + CookieManager profil agen.

## 4. Scheduled Persistent Notifications
Judul/isi/jeda menit/harian, WorkManager one-time/periodic,
`RECEIVE_BOOT_COMPLETED` memasang ulang jadwal aktif setelah
reboot. Izin `POST_NOTIFICATIONS` diminta saat menjadwalkan.

## 5. Auto-Approve & Safety Rules
Toggle di Enterprise (default OFF). Nyala: antre tiket risiko
rendah otomatis disetujui. Kata bahaya (delete/transfer/execute/
pay/password + hapus/kirim uang/eksekusi/bayar/kata sandi/dll,
daftar bisa diedit) SELALU wajib approval manual manusia.
Keputusan tercatat audit log (`auto_approve.approved`,
`auto_approve.blocked_danger`, `auto_approve.changed`).

## 6. External Agent Integration
Sudah ada sebagai provider CUSTOM; kini berlabel "External API
Agent (OpenAI-compatible)" di Add Agent: Base URL + model + API
key (Keystore). Ikut group chat/@mention/tiket/broadcast lewat
adapter yang sama. Enterprise menyediakan Test Connection
(`GET {base}/models`, latency + status HTTP, diaudit).

## 7. Shared Skills & Role Templates
Sudah ada di Settings -> Skills: template CRUD, assign ke agen,
transfer antar-agen, validasi menolak template berisi API key.
Baru: tombol Duplikat. Template hanya prompt, bukan kode.

## Keamanan & izin baru
`RECEIVE_BOOT_COMPLETED` (jadwal notifikasi), `CAMERA` hanya untuk
scan QR LAN (fitur kamera tidak wajib). Tidak ada secret masuk
Git/log. Default-deny tetap: auto-approve OFF, cookie masking,
backup wajib passphrase.
