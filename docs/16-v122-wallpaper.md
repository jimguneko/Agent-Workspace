# v1.2.2 — Wallpaper latar (20 pilihan + opacity)

Keputusan Master, 11 Desember 2026 (~17:07–17:08 WIB): *"Pasang semua 20
sebagai pilihan wallpaper di Settings"* + *"harus support semua resolusi
hape ya"*. Wallpaper tampil samar tipis-tipis di belakang seluruh
aplikasi; desainnya diambil dari perjalanan Master bersama Muse
(Semarang, gereja, sekolah, forum, laptop Waydroid, Agent Workspace, …).

## 20 wallpaper

| No | Nama (ID) | Name (EN) |
|----|-----------|-----------|
| 1 | Fajar Semarang | Semarang Dawn |
| 2 | Cahaya Pagi Gereja | Church Morning Light |
| 3 | Poodle Merah Muse | Red Poodle Muse |
| 4 | Dua Puluh Agen | Twenty Agents |
| 5 | Kampus Sekolah Biru | Blue School Campus |
| 6 | Kantor Jimmy x Muse | Jimmy x Muse Office |
| 7 | Laptop Waydroid | Waydroid Laptop |
| 8 | Misi Harian | Daily Missions |
| 9 | Gelembung Forum | Forum Bubbles |
| 10 | Vinyl & Piano Balada | Vinyl & Ballad Piano |
| 11 | Jalan Semarang–Solo | Semarang–Solo Road |
| 12 | Siluet Senja | Sunset Silhouette |
| 13 | Koleksi Perangkat | Device Collection |
| 14 | Cabang Kode & Build Hijau | Code Branches & Green Build |
| 15 | Desktop Cloud Box | Cloud Box Desktop |
| 16 | Folder Drive Sekolah | School Drive Folders |
| 17 | Palem Malam & Laut Badai | Night Palm & Storm Sea |
| 18 | Peta Rute Tiga Kota | Three-City Route Map |
| 19 | Matahari Terbit Mimpi Besar | Big-Dream Sunrise |
| 20 | Garis Waktu Chat Kita | Our Chat Timeline |

Ditambah pilihan **Tanpa wallpaper** (id 0). Aset JPG ada di
`android/app/src/main/assets/wallpapers/wp01.jpg … wp20.jpg`, lebar maks
1080px kualitas 80, total ±2,8 MiB supaya APK tidak membengkak.

## Cara kerja

- **Default pertama kali:** No. 3 (Poodle Merah Muse), opacity **35%**
  (samar). Master langsung melihat hasilnya dan bisa ganti kapan saja.
- **Settings → Wallpaper Latar:** grid thumbnail 20 pilihan + Tanpa
  wallpaper (tanda ✓ dan bingkai tebal pada yang terpilih), nama
  dwibahasa ID/EN mengikuti toggle bahasa, dan slider opacity
  **0%–80%** dengan label persen. 0% = tidak terlihat, 80% = paling jelas.
- Pilihan tersimpan persisten di DataStore yang sama dengan preferensi
  bahasa (`wallpaper_id`, `wallpaper_opacity`) dan **langsung berlaku
  tanpa restart**.
- Wallpaper digambar di belakang **semua layar** (App Lock, Dashboard,
  Office, Monitor, Session, Settings) di atas warna surface tema.
  Scaffold dan Surface overlay kunci dibuat transparan; kartu tetap
  opak supaya teks/tombol tetap enak dibaca (aturan v1.2.1 tidak
  berubah: font body 14–15sp, tombol min 48dp, konten tablet maks
  840dp, slot 20).

## Dukungan semua resolusi

- Latar: `fillMaxSize` + `ContentScale.Crop` — selalu memenuhi layar
  penuh di HP portrait kecil (±360×640dp) sampai besar, tablet
  portrait & landscape (Galaxy Tab S8/S6), dan foldable. Tidak ada
  gambar gepeng/tertarik dan tidak ada celah kosong di tepi; yang
  terpotong hanya kelebihan rasio gambar.
- Alignment dibias ke bawah (`BiasAlignment` vertikal 0,45) karena
  detail penting gambar ada di tepi/bawah: di rasio sangat lebar
  (tablet landscape) bagian bawah tetap terlihat, yang terpotong
  bagian atas yang memang kosong.
- Grid thumbnail adaptif: jumlah kolom mengikuti lebar layar
  (min 3 di HP kecil, sampai 8 di tablet lebar), sel ±104dp.
- Decode aman: `BitmapFactory` dengan `inSampleSize` (latar maks
  lebar 1080px, thumbnail maks 256px), decode di IO dispatcher dan
  di-`remember` per aset — tidak OOM, tidak decode ulang tiap frame.
  Bila aset gagal dibaca, aplikasi tetap jalan tanpa wallpaper.

## Berkas yang diubah

- Baru: `ui/wallpaper/Wallpaper.kt`, 20 aset `assets/wallpapers/*.jpg`,
  dokumen ini.
- `MainActivity.kt`: bungkus `AppLockGate` dengan `WallpaperBackground`,
  Scaffold transparan, NavigationBar sedikit tembus (alpha 0,88),
  Surface overlay kunci transparan.
- `ui/settings/SettingsScreen.kt`: kartu Wallpaper Latar (grid +
  slider). `SettingsViewModel.kt`: `wallpaperId`/`wallpaperOpacity`
  di `SettingsPrefs` + setter.
- `build.gradle.kts`: versionName 1.2.2, versionCode 5. Kunci debug
  tetap dari GitHub Secrets tidak diubah; backend tidak disentuh.
