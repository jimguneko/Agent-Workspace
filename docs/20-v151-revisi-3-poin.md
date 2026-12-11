# v1.5.1 — Revisi 3 poin dari tes laptop v1.5.0

Keputusan Master 11 Des 2026 21:08 WIB: "Revisi semua 3 poin itu".
versionName 1.5.1, versionCode 9. Kunci debug tetap sama, package
`com.bubu.agentworkspace` tidak berubah, tidak ada fitur dihapus.

## 1. Bahasa Settings & Enterprise tidak campur lagi

Akar masalah sisa bahasa campur di tes v1.5.0: sebagian teks
Settings memakai `stringResource`, yang mengikuti locale
perangkat, bukan toggle bahasa aplikasi. Di perangkat ber-locale
Inggris, teks itu tetap Inggris walau mode aplikasi Indonesia
(Global Notebook, Skills, Morning briefing, dll.).

Perbaikan: semua teks Settings kini mengikuti toggle bahasa
aplikasi (`isId`) seperti layar lain, dan diterjemahkan penuh:
Buku Catatan Global, Keahlian & Prompt Peran, Ringkasan pagi,
Pengaturan, Mode Ruang Kerja, URL Kustom, ID Ruangan, Tes
/health, Gabung Ruangan, Mode Solo, Catatan Audit Terbaru, dll.
Enterprise diaudit juga: Cadangan Terenkripsi & Sinkron LAN,
Ekspor/Impor cadangan, Pindai QR, Kumpulan Proxy, Nama
pengguna/Kata sandi, Impor/Ekspor Cookie, Persetujuan Otomatis,
Agen API Eksternal, Perpustakaan Keahlian. Mode English tetap
Inggris penuh. `values-in/strings.xml` diselaraskan.

Yang sengaja tetap sama di kedua bahasa: nama menu
Dashboard/Office/Monitor/Session, istilah teknis (proxy, cookie,
API, PIN, VPN/IP, Solo/Remote, QR, Wi-Fi, Keystore, WorkManager).

## 2. Enterprise dibagi per bagian (chip)

Kartu Enterprise yang sangat panjang kini dibagi 7 bagian lewat
chip yang bisa digeser mendatar di atas layar: Cadangan &
Sinkron, Proxy, Cookie, Notifikasi, Persetujuan Otomatis, Agen
Eksternal, Keahlian. Satu bagian tampil sekali waktu, jadi di HP
portrait tidak scroll sangat jauh; ada petunjuk "Geser chip
untuk bagian lain ›". Chip minimal 48dp. Semua fungsi, tombol,
dan daftar (proxy, notifikasi) tetap utuh di bagiannya masing-
masing. Catatan: isian form yang belum disimpan di satu bagian
ter-reset bila pindah bagian lalu kembali.

## 3. Opacity bawaan wallpaper 35% → 55% + migrasi sekali jalan

Master sempat bertanya "walpaper emang ga ada?" karena bawaan
35% terlalu samar. Bawaan baru 55% (slider tetap 0–80%,
wallpaper bawaan tetap No. 3 Poodle Merah Muse).

Migrasi instalasi lama: penanda DataStore
`wallpaper_opacity_migrated_v151`. Saat aplikasi pertama dibuka
di v1.5.1, nilai tersimpan yang persis bawaan lama 35% dinaikkan
ke 55% lalu penanda dipasang. Nilai lain yang Master atur
sendiri tidak pernah ditimpa, dan pilihan sesudah migrasi
(termasuk kembali ke 35% lewat slider) tersimpan normal.
Tampilan juga langsung benar sejak frame pertama lewat
`WallpaperSettings.effectiveOpacity`, yang dipakai latar dan
slider Settings. Instalasi baru langsung 55%.
