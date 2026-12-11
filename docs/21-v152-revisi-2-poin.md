# v1.5.2 — Revisi 2 poin dari tes laptop v1.5.1

Disetujui Master 11 Des 2026 malam ("ok kerjakan revisinya").
`versionName 1.5.2`, `versionCode 10`, kunci debug tetap sama,
package tidak berubah, backend tidak disentuh.

## 1. Isian form Enterprise tidak ter-reset saat pindah chip

Sejak v1.5.1 Enterprise dibagi per bagian lewat chip; hanya satu
bagian tampil sekali waktu. Isian form tiap bagian sebelumnya
dideklarasikan di dalam blok `if (section == …)`, jadi begitu
Master pindah chip, composable bagian itu keluar dari komposisi
dan isiannya hilang.

Perbaikan: semua isian form diangkat ke tingkat layar
(`EnterpriseScreen`), di luar blok per-bagian:

- Cadangan & Sinkron: passphrase, kode LAN manual (sudah di
  tingkat layar sejak awal, tetap).
- Proxy: nama, tipe, host, port, nama pengguna, kata sandi.
- Cookie: teks cookie yang ditempel, agen WebView terpilih,
  status tampil/sembunyi dan dialog konfirmasi salin.
- Notifikasi: judul, isi, jeda, saklar harian.
- Persetujuan Otomatis: editan kata bahaya (belum disimpan).
  Nilai awal tetap dari yang tersimpan; editan Master tidak
  ditimpa saat state dimuat ulang.
- Pilihan agen pada pemilih "Pasang ke agen" per kartu proxy
  dan pemilih agen WebView juga dipertahankan (pemilih kini
  dikendalikan state tingkat layar).

Keamanan: nilai sensitif (passphrase, kata sandi proxy, cookie)
tetap hanya hidup di memori layar selama layar Enterprise
terbuka — tidak di-log, tidak ditulis ke penyimpanan permanen
tanpa aksi simpan Master, dan hilang saat layar ditutup.
Perilaku simpan tidak berubah (mis. kata sandi proxy tetap
dikosongkan setelah proxy ditambahkan, cookie dikosongkan
setelah impor).

## 2. Kartu sedikit lebih tembus pandang

Supaya wallpaper lebih terasa, terutama di layar lebar yang
kartunya besar:

- `LocalCardAlpha` saat wallpaper aktif: 0,92 → **0,85**.
- `LocalDialogAlpha` saat wallpaper aktif: 0,96 → **0,92**
  (dialog tetap lebih opak karena berisi form).
- Mode "Tanpa wallpaper" (atau opacity 0): kartu dan dialog
  kembali opak penuh (alpha 1), sama seperti sebelumnya.

Berlaku konsisten untuk semua kartu yang memakai
`translucentCardColors()` (Dashboard, Office + tab, Monitor,
Session, Settings, Enterprise, Notebook, Skills, Detail Agen).
Wallpaper sendiri sangat samar dan opacity latar maks 80%,
jadi teks tetap terbaca; bila terasa terlalu tembus, Master
bisa menurunkan slider kejelasan wallpaper di Settings.
