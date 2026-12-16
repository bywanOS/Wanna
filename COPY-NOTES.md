# Catatan copy aplikasi asli → Wanna

Disalin FRESH 2026-12-16, dari sumber terkini di `~/workspace/muse-bridge/`
ke `~/workspace/wanna-talk/repo/`. BUKAN dari copy lama 2026-12-13.
Tidak ada yang di-install, tidak ada yang diubah di sumber aslinya.
Copy lama diarsipkan utuh di `~/workspace/wanna-talk/repo-backup-2026-12-16/`
(202 file, tidak disentuh).

## Versi Android: 2.13.48 → 0.13.48 (2026-12-17)

Keputusan Mr Wan: rilis publik Wanna Android mulai dari **0.13.48**
(versionCode tetap **74**, package `id.wannatalk`). Yang diganti:
`AndroidManifest.xml` (versionName), `MainActivity.java`
(`CURRENT_VERSION`), `android/update.json` (`apk_version`),
`android/build.sh` (nama file APK), `.github/workflows/wanna-android.yml`
(nama file + cek badging), `README.md`, `android/README.md`.
Baris-baris "2.13.48" yang tersisa di dokumen ini adalah catatan
sejarah waktu copy (2026-12-16), bukan versi sekarang.
Alasan: Wanna package-nya `id.wannatalk`, beda dari Bywan Agent
(`id.bywan.agent`), jadi Wanna tidak bisa update in-app dari Bywan
Agent 2.13.48 yang terpasang di tablet — ke-install sebagai aplikasi
baru. Kunci debug lama (CN=Bywan Agent Debug) tetap dipakai supaya
rilis Wanna berikutnya bisa update in-app dari Wanna yang terpasang.

## Yang di-copy (278 file — sesudah rename + scrub)

- `windows-qt/` — Qt 1.0.55 (di-sync dari tag `qt-v1.0.55` GitHub
  2026-12-16; tadinya 1.0.38 — isi sumber lokal ternyata sudah 1.0.55,
  hanya string versinya yang ketinggalan, jadi sync = bump versi saja:
  `VERSION`, CMakeLists, NSIS OutFile + DisplayVersion, workflow,
  manifest — semua 1.0.55)
- `android/` — Android 2.13.48 (APK)
- `talk-web/` — Talk (web UI, schema.sql, patch SQL, talk.sh, mcp)
- `brand/` — logo W Wanna (baru: `wanna-talk-logo-final.*` + transparan)
- `README.md`, `COPY-NOTES.md` — dokumen ini (ditulis fresh)

## Yang sengaja TIDAK di-copy

- `build/`, `*.apk`, `*.class`, `*.dex`, `*.exe`, `*.zip`, `*.idsig`,
  `*.keystore` — hasil build / kunci signing.
- `config.local` dan file config berisi token — kredensial tidak ikut.
- `__pycache__`, `*.pyc` — cache Python.
- file logo B lama di semua copy Talk + Qt + Android — diganti
  `wanna-w.png` / `wanna-w-glyph.png` dari logo W final.
- `source/icon-official-b.png` (master logo B) — diganti
  `source/icon-official-w.png` dari logo W final.
- `talk-web/qc-dec16/` — folder kerja QC berisi deck keputusan pribadi
  pemilik aslinya (PDF + PNG), bukan bagian dari produk.
- Tauri + Electron — sudah tidak ada di sumber (dihapus 2026-12-13);
  arsipnya di `~/workspace/wanna-talk/archive/tauri-electron-2026-12-13/`.
- URL/host proyek Supabase milik pemilik aslinya: diganti
  `xxxx.supabase.co` (placeholder). Anon key / token di file-file itu
  sudah placeholder, bukan nilai asli. Tidak ada kredensial asli di repo ini.

## Rename branding → Wanna (2026-12-16)

Dilakukan di copy ini saja. Sumber aslinya tidak diubah.

- Nama app: `Wanna` (judul window Qt, tray, `setApplicationName`,
  label APK, judul Talk web `Wanna · Ruang Agent`, judul README).
- AppId: `id.wannatalk` (Qt, Android). Paket Android:
  paket lama → `src/id/wannatalk/MainActivity.java`.
- Installer Qt: exe `Wanna.exe`, folder install
  `%LOCALAPPDATA%\Programs\Wanna`, shortcut `Wanna.lnk`.
- Env Talk: `WANNA_TALK_*`; config bridge `~/.config/wanna-talk/config`
  dan `talk.sh` ikut. Config lama tidak terbaca lagi.
- Bridge JS: `window.wannaTalk`; marker internal `__WANNA_CMD__`,
  `WANNA_BLOB_*`, `WANNA_PLAY_VIDEO`, `WANNA_DIAG` (kedua sisi,
  frontend + native, supaya tetap nyambung).
- Tema: gaya key `wanna`, label gaya pertama `Wanna Talk` (nama gaya,
  dipertahankan). Skema URL Qt: `wanna://app/`.
- Ikon: semua ikon B diganti logo W final — app icon Qt (ICO multi-ukuran
  + PNG), launcher Android 5 density, `wanna-w.png` + `wanna-w-glyph.png`
  (4 copy Talk + Qt frontend), ikon notifikasi Android (W putih),
  `source/icon-official-w.png`.

## Logo v2 — revisi Mr Wan sendiri (2026-12-16)

Mr Wan menggambar ulang logo W di Inkscape (`Wanna_Logo.svg`) — dipakai
verbatim, bukan redesign. Yang berubah dari v1 (W hitam di merah datar):

- W putih gradien (#ffffff → #d6a8ab) di kotak merah gradien
  (#e50914 → #000000), + bayangan gelap #2f0204, + hairline #f2c078.
- Varian inverse (W merah gradien di kotak terang) + glyph merah transparan.
- Geometri W digambar ulang: 22 verteks (v1: 21), puncak tengah lebih
  tinggi/rata (IoU vs v1 = 0,87).
- Semua ikon turunan diganti ke v2: `brand/` (8 file + README), Qt assets +
  ICO 7 ukuran, 4 copy Talk, mipmap 5 density, `ic_agent_talk`,
  `ic_floating_button(_rounded)`, `ic_notification` (W putih polos, tanpa
  gradien/bayangan — Android mewarnai dari alpha), `source/icon-official-w.png`
  + `icon-pixel.png`, 7 screenshot preview Talk (tile-nya saja).
- Catatan: 7 screenshot preview itu aslinya masih menampilkan tile B
  pra-rename (bukan W hitam) — tile-nya sudah diganti W v2, tapi teks
  "BYWAN TALK" yang menempel di screenshot tetap (konten statis screenshot).
- v1 diarsipkan di `~/workspace/wanna-talk/archive/logo-v1-tegak-2026-12-13/`.
- URL update: `github.com/bywanOS/Wanna/releases`; manifest Qt
  `raw.githubusercontent.com/bywanOS/Wanna/main/windows-qt/manifest/qt-update.json`;
  manifest Android `raw.githubusercontent.com/bywanOS/Wanna/main/android/update.json`
  (file `android/update.json` baru, versi 2.13.48 — lihat "Belum" di bawah).
- Repo: `bywanOS/Wanna` (bukan nama lama).
- Konsekuensi: appId baru = app baru di perangkat, folder data baru,
  login tiap agent diulang sekali.

## Default roster tanpa dua agent pribadi pemilik aslinya (2026-12-16)

Dua agent itu adalah agent pribadi pemilik aslinya — user publik
menambah agentnya sendiri. Yang dihapus:

- Qt (`windows-qt/src/main.cpp`, roster legacy): entri `wanna` dan
  `agent kedua` dihapus. Fresh install memang sudah bersih
  (Talk + Muse + Crosswalk saja).
- Android (`MainActivity.java`): entri `Wanna` (idx 1) dan `agent kedua`
  (idx 2) dihapus dari `AGENTS`; diganti Muse generik di idx 1
  (id `muse`, url muse.ai, profil `wanna` — profil sesi internal,
  lihat bawah). `FIRST_CUSTOM` 8 → 7, `TALK_INDEX` 20 → 19,
  `MAX_AGENTS` 21 → 20; slot kustom 7..18; `WannaActivity` →
  `MuseActivity`, activity agent kedua dihapus (class + manifest +
  proses agent kedua); array `ACTIVITY` 20 entri; `agentIconRes`
  case `muse`; teks notifikasi "Muse dan kawan-kawan"; teks bantuan
  "kirim ke kami". Fresh install: Muse + Crosswalk.
- Talk web (demo/preview, 4 copy `app.js` — `talk-web/`,
  `talk-web/hosting/wanna/`, `android/assets/talk/`,
  `windows-qt/frontend/talk/`): anggota demo `Wanna` → "Agent Desain",
  `agent kedua` → "Agent Konten", `GPT Wan` → "ChatGPT", nama pemilik demo
  nama pemilik demo → "Pemilik". Semua pesan demo dan targetnya ikut diganti.
  `node --check` keempat file lolos.
- SQL: `patch-project-status.sql` — baris seed duplikat dihapus, baris
  produk di-rename; komentar di semua patch disesuaikan. Tidak ada
  seed INSERT agent/ruang/member lain.
- Dok: dok integrasi lama → `INTEGRASI-WANNA.md` (di-rename +
  di-scrub); folder hosting lama → `wanna/`; README hosting
  ditulis ulang generik (domain contoh `<domain-anda>`).
- `BRAND_AVATARS` di keempat `app.js`: kunci agent kedua dihapus.

Yang SENGAJA dipertahankan (bukan agent, cuma nama internal):
- Profil sesi internal `wanna` di Android (proses `:wanna`, folder sesi)
  yang dipakai bareng Grup + Muse — bukan nama agent. Menggantinya
  memutus sesi login yang sudah ada.
- Nama gaya tema "Wanna Talk" (key di `THEME_SHORT`/`STYLE_FALLBACK` +
  daftar gaya) — ganti ini merusak preferensi tema tersimpan.
- `window.wannaTalk`, env `WANNA_TALK_*`, key `wanna-talk-*`.

## Label seksi Talk di Pengaturan → "Talk" (2026-12-16)

Rename literal "Wanna Talk" → "Wanna" sempat membuat header seksi
konfigurasi Talk di Pengaturan berbunyi "Wanna" (`Pengaturan > Wanna`),
padahal isinya konfigurasi Talk (URL + anon key Supabase, "Simpan Talk").
Seksi itu + baris panduan Talk + teks "kirim ke Wanna" diubah jadi
"Talk" / "kirim ke kami" (Qt overlay.html/overlay.js + Android, ID + EN).
Judul panduan app ("Cara pakai Wanna") tetap "Wanna" — itu panduan app,
bukan seksi Talk.

## Pengecualian — yang TIDAK bisa nol

Targetnya nol untuk nama pemilik aslinya dan nama agent kedua
(case-insensitive) di seluruh copy.
Hasil akhir: nama agent kedua 0 hit. Nama pemilik aslinya 24 hit, dan
**semuanya adalah nama org GitHub `bywanOS`** di URL repo
`github.com/bywanOS/Wanna` /
`raw.githubusercontent.com/bywanOS/Wanna` (workflow, overlay.html,
qt-update.json, main.cpp MANIFEST_URL, MainActivity UPDATE_MANIFEST +
pack URL, android/update.json, app.js demo card ×4, README ×4,
COPY-NOTES ×9). Tidak ada kemunculan
nama pemilik aslinya yang lain (nama, slug, host, key) di mana pun.
Pengecualian ini tidak bisa
dihindari selama repo tinggal di org itu — repo-nya memang `bywanOS/Wanna`.

## Yang masih perlu perhatian (bukan blocker copy)

- **Crosswalk bridge `wannabridge`.** Nama bridge diubah dari nama lama
  jadi `wannabridge` (Qt + Android + Talk). Sisi Crosswalk harus kenal
  bridge `wannabridge`, atau user konfigurasi sendiri — jangan klaim
  deep link Crosswalk jalan tanpa itu.
- **Host MCP placeholder.** `mcp.contoh.id` di wrangler.toml /
  .env.example / mcp README — bukan domain asli; user harus set
  domain sendiri / `TALK_MCP_PUBLIC_URL`.
- **`android/update.json` belum lengkap.** `apk_version` 2.13.48 dan
  `apk_url` ke halaman releases sudah ada; `apk_sha256` belum ada
  (diisi saat release). Update ditolak kalau SHA kosong — tidak masalah
  sekarang karena 2.13.48 == versi terpasang, jadi tidak ada update
  yang ditawarkan.
- **Versi Qt sudah selaras 1.0.55 (2026-12-16).** `VERSION` main.cpp,
  CMakeLists, NSIS OutFile + DisplayVersion, workflow, dan manifest
  `qt-update.json` semua 1.0.55. `sha256` manifest masih kosong — diisi
  saat release pertama (sama seperti `android/update.json`).
  **Koreksi saat sync:** `DEFAULT_TALK_URL` di `main.cpp:114` ternyata
  masih URL Supabase asli pemilik aslinya (lolos dari scrub copy fresh)
  — sudah diganti placeholder `https://xxxx.supabase.co`. Anon key
  tidak pernah di-hardcode (dibaca dari state user). Sesudah koreksi:
  0 hit URL Supabase asli di seluruh copy.
- **Belum ada verifikasi build.** Tidak ada toolchain Qt/Android di VM
  ini; build pertama di CI/laptop adalah gerbang verifikasi berikutnya.
  `node --check` lolos untuk semua JS yang diubah (app.js ×4, overlay.js,
  blob-video.js, bridge.js, button.js, icons.js, popout.js, theme-apply.js).
  Tes Talk tetap lolos sesudah edit (gemini-agent 11 tes, ai-runner
  unittest, mcp `node --test` 1 pass).
- **Jalur dokumen.** Path di README Talk / mcp / ai-runner service sudah
  diarahkan ke `~/workspace/wanna-talk/repo/` (lokasi copy ini).

## Bisa nggak nanti tinggal pindahin ke repo baru?

Bisa. Caranya nanti:

1. `git init` di folder `repo/` ini, commit awal.
2. Buat repo baru di GitHub (`bywanOS/Wanna`), push.
3. Itu saja — tidak perlu copy ulang.

Catatan jujur: riwayat git aplikasi aslinya tidak ikut, karena sumber di
VM ini memang bukan repo git. Repo baru mulai dari satu commit awal.

## Bisa nggak sesi aplikasi aslinya dipakai di Wanna?

Jawaban singkat: **kode-nya bisa, sesi login-nya tidak otomatis ikut.**

| Sesi | Di mana tinggalnya | Bisa dipakai di Wanna? |
|---|---|---|
| Ruang Talk (rooms, members, messages) | Database Supabase proyek pemilik aslinya | Ya, KALAU Wanna diarahkan ke proyek Supabase yang sama. Tapi untuk program publik, tiap user harus pakai proyek Supabase sendiri — jadi ruang pemilik aslinya tidak ikut ke user lain. |
| Login Talk pemilik (email/password Supabase Auth) | Supabase Auth proyek pemilik aslinya | Tidak ikut. User baru login dengan akunnya sendiri di proyeknya sendiri. |
| Login agent (Muse, Claude, ChatGPT, dst.) | Folder profil di perangkat | Tidak ikut. Wanna adalah app dengan appId/nama berbeda, jadi folder datanya berbeda. Tiap user login ulang sekali per agent. |
| Roster, tema, config Talk (state.json) | `state.json` di data app | Secara teknis bisa di-copy — tapi config Talk di dalamnya menunjuk Supabase pemilik aslinya, jadi untuk user publik harus dikosongkan / diisi lewat setup pertama. |
| Token bridge agent | Di luar repo, di mesin agent | Tidak ikut dan tidak boleh ikut. Tiap agent bikin token baru di ruang user itu. |
