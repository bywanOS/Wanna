# Wanna — versi Qt 6 WebEngine (prototipe 1.0.0)

Pengganti mesin WebView2 (Tauri) dengan Chromium bersama Qt WebEngine,
dipilih 2026-12-07. **Belum publish, belum menggantikan versi
live.** Verifikasi = build CI Windows + tes di laptop.

## Arsitektur

- Satu proses app + satu mesin Chromium bersama: browser/GPU/network
  process dibagi semua agent. Renderer per halaman tetap proses
  terpisah (model Chromium) — itu normal, bukan satu proses untuk
  semuanya. Bedanya dari WebView2: tidak ada environment WebView2
  terpisah per folder data.
- Profil terisolasi per agent: `QWebEngineProfile` sendiri-sendiri,
  storage persisten di `%APPDATA%\id.wannatalk\profiles-qt\<id>`.
  Cookie/localStorage/sesi login tidak bocor antar agent.
- UI sama persis versi Tauri: frontend shell (tombol melayang,
  overlay daftar/Pengaturan, pop-out, 10 warna x 5 gaya tema) dan
  Talk lokal disalin apa adanya, disajikan lewat skema `wanna://app/`
  (origin stabil, Talk/Supabase jalan, tema Talk autosync fragment).
  `bridge.js` diganti transport Qt, API-nya identik.
- State dibaca dari `state.json` yang sama: roster (lama/baru),
  rename, avatar manual, tema, config Talk, posisi tombol, bounds
  ikut pindah. **Sesi login tidak pindah** (WebView2 != Chromium):
  login sekali lagi tiap tab, sesudah itu persisten.
- Fitur: tambah/edit/hapus agent custom (maks 30), rename bawaan,
  avatar manual, notifikasi (judul "(n)" -> titik merah + pop-out +
  toast tray, klik membuka agent), unduhan ke folder Downloads +
  pop-out progres + klik buka file/folder, hemat memori (view tidak
  aktif >5 menit ditutup, profil tetap), Ctrl+1..9, Ctrl+,, popup
  login jendela sendiri sesi sama, mic/kamera/screen-capture diizinkan,
  updater manifest yang sama + verifikasi sha256 + install `/S`.
- Belum diport: avatar otomatis dari halaman, luminansi latar untuk
  tint tombol, zoom per agent. (Sengaja: buktikan mesin dulu.)

## Ukuran & RAM — jujur

- Tauri sekarang: installer belasan MB (<20 MB) karena WebView2
  bawaan Windows. Qt WebEngine membawa Chromium sendiri:
  folder deploy hasil `windeployqt` umumnya **150–300 MB**,
  installer NSIS LZMA diperkirakan **60–120 MB**. Angka pasti keluar
  dari `size-report.txt` artifact CI, bukan tebakan ini.
- RAM: satu mesin bersama lebih hemat dari banyak environment
  WebView2, tapi tiap tab aktif tetap renderer Chromium sendiri
  (halaman AI berat bisa 200–500 MB/tab). Hemat memori menutup tab
  tidak aktif >5 menit. Angka idle/aktif harus diukur di Task
  Manager laptop — belum terverifikasi.
- Keuntungan yang dicari: drag-and-drop file ke halaman (yang
  terhalang di WebView2), satu mesin untuk semua agent, kontrol
  penuh atas profil/popup/unduhan.

## Lisensi

- Qt open source: LGPLv3 (dynamic linking — DLL Qt terpisah di
  folder install, bisa diganti pengguna), WebEngine/Chromium:
  LGPLv2.1 + lisensi pihak ketiga Chromium. File lisensi Qt ikut
  dibundel installer dari folder `LICENSES` Qt.
- Tidak pakai PyQt (GPL/komersial) — C++ langsung, jadi tidak ada
  kewajiban GPL atas kode app sendiri. Kode app tetap milik pembuatnya.
- Login Google: UA Chromium Qt tidak membawa penanda Electron/
  WebView2, peluang lolos lebih besar, tapi Google tetap bisa
  menolak browser tertanam. Belum terverifikasi — tes di laptop.

## Build

CI: `.github/workflows/wanna-qt-windows.yml` (Qt 6.8 MSVC,
windeployqt, smoke test 15 detik + laporan RAM proses, installer
NSIS, tes install/uninstall `/S` + data tetap, artifact installer +
size-report). Workflow tidak bisa didorong lewat GitHub connector
(tidak ada izin workflows): pasang manual lewat Chrome 
sesudah folder `windows-qt/` masuk repo.

Lokal Windows: Qt 6.5+ MSVC + modul WebEngine, lalu
`cmake -S . -B build -DCMAKE_PREFIX_PATH=<Qt>` +
`cmake --build build --config Release` + `windeployqt`.

VM ini tidak punya Qt dan RAM-nya sempit, jadi belum ada compile
lokal — CI adalah gerbang verifikasi pertama.

## Blocker / risiko

1. Ukuran installer naik besar (lihat di atas) — Pemilik harus menyetujui (ACC)
   angka CI sebelum publish.
2. Login ulang semua tab sekali (sesi WebView2 tidak pindah).
3. Login Google belum tentu lolos di Chromium tertanam.
4. Transparansi shell (tombol/overlay di atas halaman) di Qt Widgets
   perlu dibuktikan visual di laptop; kalau kotak putih muncul,
   perlu jendela overlay terpisah frameless.
5. Manifest update live masih menunjuk installer Tauri; jangan
   arahkan ke Qt sebelum tes laptop lolos.
