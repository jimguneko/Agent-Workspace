# v1.2.1 — App Lock Bahasa Indonesia + 20 slot agen (11 Des 2026)

Dua temuan tes visual di laptop (Waydroid) + perintah Master "tambahkan bisa 20 slot".

## 1. Layar App Lock ikut toggle bahasa ID/EN
- Sebelumnya `LockSetupScreen`, `PinCreateForm`, dan `AppLockScreen`
  (`ui/lock/LockScreens.kt`) teksnya Bahasa Inggris semua, padahal
  Dashboard default Bahasa Indonesia.
- Sekarang ketiganya menerima `isIndonesian` (default `true`) dan
  seluruh teksnya dwibahasa. `AppLockGate` di `MainActivity.kt`
  membaca bahasa dari DataStore (`SettingsViewModel.KEY_LANGUAGE`,
  default `"id"` — sama dengan default di `AppNav`) dan meneruskannya
  ke semua pemanggilan layar kunci, termasuk judul form ganti PIN.

## 2. Batas slot agen 10 -> 20
- `DashboardViewModel.MAX_AGENTS = 20` (validasi tambah akun dan
  teks "x/20 akun agen" + tombol "+ Tambah Akun" otomatis ikut).
- Teks slot penuh di `DashboardScreen` sekarang memakai
  `${MAX_AGENTS}/${MAX_AGENTS}`, tidak lagi hardcode 10/10.
- Broadcast ikut longgar supaya bisa menjangkau semua slot:
  `BroadcastLimits.MAX_RECIPIENTS = 20` (Android) dan
  `MAX_BROADCAST_RECIPIENTS = 20` (backend
  `app/core/broadcast_rules.py` + tesnya 21 penerima ditolak).
- Teks lain disamakan: status kosongkan slot `(0/20)` di
  `SettingsViewModel`, komentar + isi seed di
  `SeedDataInitializer`, dan README "Max 20 Agents".
- Seed TIDAK dikurangi: tetap 10 agen contoh. Fresh install tampil
  10/20 dengan 10 slot kosong; instalasi lama yang DB-nya sudah
  berisi 10 seed langsung longgar jadi 10/20 tanpa menghapus data
  apa pun (batas slot hanya konstanta UI/validasi, bukan skema DB).

## Versi
- versionCode 3 -> 4, versionName 1.2.0 -> 1.2.1, supaya APK baru
  bisa update menimpa yang lama dengan kunci debug tetap yang sama.
- Build via GitHub Actions (keputusan Master 11 Des 2026 sore).
