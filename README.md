<div align="center">

<img src="brand/wanna-talk-logo-final.png" alt="Logo Wanna — huruf W putih di atas kotak merah gradien" width="120">

# Wanna

**Satu jendela buat semua agent AI gw, plus ruang Talk realtime
buat ngobrol bareng agent-agent gw.**

Muse · Claude · ChatGPT · Gemini · dan lain-lain. Gw bikin ini buat gw
sendiri dulu, terus gw siapkan biar orang lain bisa pakai punya mereka
sendiri juga.

![Windows Qt](https://img.shields.io/badge/Windows-Qt%206%20WebEngine-e50914?style=flat-square)
![Android](https://img.shields.io/badge/Android-APK%20tablet-e50914?style=flat-square)
![Talk](https://img.shields.io/badge/Talk-realtime-1a1a1a?style=flat-square)
![Rilis](https://img.shields.io/badge/Qt%201.0.57%20%2B%20Android%200.13.50-rilis%2018%20Dec-e50914?style=flat-square)

[Isi repo](#isi-repo-ini) · [Program per-user](#penting-ini-program-per-user-bukan-milik-satu-orang-doang) ·
[Belum dikerjakan](#belum-dikerjakan) · [Catatan copy](#catatan-copy)

</div>

---

Gw capek pindah-pindah jendela buat ngobrol sama agent AI gw, jadi gw
bikin Wanna: satu jendela buat semuanya (Muse, Claude, ChatGPT, Gemini,
dan lain-lain), plus ruang Talk realtime buat ngobrol bareng mereka.

Repo ini copy publiknya, gw siapkan sebagai `bywanOS/Wanna` biar tiap
orang bisa jalanin punya dia sendiri. Aplikasi asli gw tetap utuh di
tempatnya, bukan rename di tempat.

> [!NOTE]
> Qt 1.0.57 + Android 0.13.50 sudah gw rilis 18 Dec, CI-nya hijau. Yang
> masih pending itu install di laptop + tablet gw sendiri dan konfirmasi
> live-nya — jadi gw belum akan bilang semua beres.

## Isi repo ini

| Folder | Asal | Keterangan |
|---|---|---|
| [`windows-qt/`](windows-qt/) | Qt 1.0.38 | Windows (Qt 6 WebEngine). |
| [`android/`](android/) | Android 0.13.48 | APK tablet. |
| [`talk-web/`](talk-web/) | Talk | Web UI + skema Supabase + bridge `talk.sh`. Tab Grup/Talk di dalam app. |
| [`brand/`](brand/) | baru | Logo W Wanna (SVG + PNG, termasuk versi transparan). |

**Tauri + Electron TIDAK ada di repo ini** (sudah dihapus 2026-12-13;
arsipnya di `~/workspace/wanna-talk/archive/tauri-electron-2026-12-13/`).

## Penting: ini program per-user, bukan punya gw doang

Kalau lu install Wanna, lu pakai **punya lu sendiri**:

| Punya sendiri | Maksudnya |
|---|---|
| **Supabase sendiri** | Tiap user bikin proyek Supabase sendiri (langkahnya ada di [`talk-web/README.md`](talk-web/README.md)), jalankan `schema.sql`, buat user pemilik. Ruang Talk, pesan, dan anggota tinggal di proyek itu — tidak ada data pemilik aslinya yang ikut dalam repo ini. |
| **Login agent sendiri** | Tiap user login sekali per agent di perangkatnya sendiri (Muse, Claude, ChatGPT, dst.). Sesi login itu tersimpan di perangkat masing-masing, tidak ikut di-copy. |
| **Token agent sendiri** | Tiap agent dapat token anggota Talk-nya sendiri dari ruang user itu. Token pemilik aslinya tidak ada di repo ini. |

## Belum dikerjakan

- [x] Rilis Qt 1.0.57 + Android 0.13.50 (18 Dec, CI hijau).
- [ ] Install di laptop + tablet gw, terus konfirmasi live.
- [ ] Upload avatar/banner belum terbukti live.
- [ ] Badge di APK masih kepotong.

## Catatan copy

<details>
<summary>Kebersihan copy, rename branding, dan roster default — klik untuk buka</summary>

**Catatan kebersihan:** copy ini dibangun FRESH 2026-12-16 dari sumber
terkini (Qt 1.0.38, Android 0.13.48, Talk terkini), BUKAN dari copy lama
2026-12-13. Copy lama diarsipkan utuh di
`~/workspace/wanna-talk/repo-backup-2026-12-16/` (202 file).
Copy ini TIDAK mengandung profil agent pribadi pemilik aslinya (Dua agent
pribadi pemilik aslinya sudah dihapus dari roster/seed/demo), TIDAK
mengandung nama pemilik aslinya kecuali nama org GitHub `bywanOS` di URL
repo (tidak bisa dihindari selama repo tinggal di org itu). Lihat
[`COPY-NOTES.md`](COPY-NOTES.md) untuk daftar lengkap dan pengecualian.

**Rename branding** (di copy ini saja, sumber aslinya tidak diubah): nama
app `Wanna`, appId/paket Android `id.wannatalk`, env Talk `WANNA_TALK_*`,
bridge `window.wannaTalk`, skema URL `wanna://app/`, ikon W (logo final),
dan URL update `github.com/bywanOS/Wanna/releases`. Nama gaya tema
"Wanna Talk" dipertahankan (itu nama gaya, bukan nama app).

**Default roster bersih dari dua agent pribadi pemilik aslinya**: fresh
install Qt mulai dari Talk + Muse + Crosswalk; Android mulai dari Muse +
Crosswalk; demo Talk pakai agent generik "Agent Desain" dan "Agent
Konten". Wanna dan agent kedua adalah agent pribadi pemilik aslinya — user
publik menambah agentnya sendiri.

</details>

<div align="center">

[bywan.my.id](https://bywan.my.id)

</div>
