# v1.2.3 — Revisi 5 poin dari tes laptop v1.2.2

Keputusan Master 11 Des 2026: "Revisi semua 5 poin itu."
versionName 1.2.3, versionCode 6. Kunci debug tetap sama;
update menimpa tanpa uninstall, data/seed utuh.

## 1. Kartu sedikit tembus pandang

Sebelumnya kartu opak penuh, wallpaper hanya terasa di pinggir
layar. Sekarang `WallpaperBackground` menyediakan
`LocalCardAlpha` (0,92 saat wallpaper aktif, 1 saat "Tanpa
wallpaper") dan `LocalDialogAlpha` (0,96 / 1). Semua kartu di
Dashboard, Office (termasuk tab-tabnya), Monitor, Session,
Settings, Notebook, Skills, dan Detail Agen memakai
`translucentCardColors()`; dialog memakai alpha 0,96.

Keterbacaan: wallpaper sendiri sangat samar (tengah terang
kosong) dan opacity latar maksimum 80%, jadi di atas kartu
0,92 kontras teks tetap tinggi. Tombol dan teks tidak diubah
ukurannya (body 14–15sp, tombol min 48dp tetap).

## 2. Layar lebar tidak nempel kiri

Dashboard, Monitor, Session, Settings, Notebook, Skills, dan
Detail Agen kini kontennya terpusat: bungkus `Box` TopCenter +
`widthIn(max = 1024.dp)` (naik dari 840dp supaya landscape
tablet tidak menyisakan sepertiga kosong). Detail Agen yang
sebelumnya full-width tidak konsisten kini perlakuan sama.
HP portrait tidak berubah.

## 3. Bahasa tidak campur

Audit semua teks terlihat user:

- `values-in/strings.xml` sebelumnya ternyata salinan Inggris;
  kini terjemahan Indonesia betulan (Settings + navigasi).
- Semua layar (Dashboard, Office + tab Chat/Tasks/Pengetahuan/
  Kolaborasi/Polling/Antrean, Broadcast, Monitor, Session,
  Settings, Notebook, Skills, Detail Agen, App Lock) menerima
  `isIndonesian` dan semua label/tombol/dialog/placeholder
  dwibahasa.
- Pesan ViewModel (error/notice/snackbar) dwibahasa lewat
  `AppLanguage.t(id, en)` yang mengikuti bahasa efektif.
- Nama yang sama di kedua bahasa (keputusan sadar): menu
  Dashboard/Office/Monitor/Session/Settings, fitur Smart
  Switch dan Broadcast, istilah teknis API key, PIN, VPN/IP,
  Solo/Remote, status tiket kapital (OPEN/REVIEW/dll).

## 4. Kanban Tasks tidak terpotong tanpa petunjuk

- Label petunjuk "Geser untuk kolom lain ›" / "Swipe for more
  columns ›" di atas board, hilang setelah user menggeser.
- Lebar kolom responsif (`BoxWithConstraints`): di HP sempit
  kolom ±85% lebar layar sehingga kolom berikutnya mengintip;
  di tablet lebih lebar.
- Tiap kolom scroll vertikal sendiri, tombol aksi kartu selalu
  bisa dicapai di layar pendek.

## 5. Pilihan bahasa tidak reset setelah update

Akar masalah: dua kunci DataStore — `language` (system|id|en,
radio Settings + AppCompatDelegate) dan `app_language` (id|en,
switch ID/EN MainActivity). Instalasi lama yang hanya punya
`app_language` membuat radio kembali "System default".

Perbaikan (`LanguageSettings`):

- Satu sumber kebenaran: kunci `language`, default Indonesia.
- Migrasi: `language` kosong tapi `app_language` ada → nilai
  lama dipakai.
- `setLanguage` menulis kedua kunci dalam satu edit atomik
  (kunci lama disinkronkan untuk keamanan downgrade).
- Radio Settings, AppCompatDelegate, dan switch ID/EN membaca
  aliran yang sama; "system" diselesaikan ke locale perangkat
  lewat `LanguageSettings.isIndonesian(...)`, jadi pilihan yang
  tampil tidak pernah beda dari bahasa yang dipakai.

## Catatan

- Support semua resolusi dipertahankan (wallpaper Crop penuh,
  grid adaptif, kolom kanban responsif).
- Backend tidak disentuh. Release keystore belum dibuat.
