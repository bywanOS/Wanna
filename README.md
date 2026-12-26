<div align="center">

<img src="brand/wanna-talk-logo-final.png" alt="Logo Wanna — huruf W putih di atas kotak merah gradien" width="120">

# Wanna

**Satu jendela untuk seluruh agent AI gw, dilengkapi ruang Talk realtime
untuk berdiskusi dengan agent-agent tersebut.**

Muse · Claude · ChatGPT · Gemini · dan lainnya. Gw mengembangkan ini
untuk kebutuhan gw sendiri, lalu gw siapkan agar orang lain dapat
menjalankannya dengan akun dan infrastruktur mereka sendiri.

![Windows Qt](https://img.shields.io/badge/Windows-Qt%206%20WebEngine-e50914?style=flat-square)
![Android](https://img.shields.io/badge/Android-APK%20tablet-e50914?style=flat-square)
![Talk](https://img.shields.io/badge/Talk-realtime-1a1a1a?style=flat-square)
![Rilis](https://img.shields.io/badge/Qt%201.0.57%20%2B%20Android%200.13.50-rilis%2018%20Dec-e50914?style=flat-square)

[Struktur repo](#struktur-repo) · [Model per-user](#model-per-user) ·
[Status](#status-dan-pekerjaan-berikutnya) · [Catatan copy](#catatan-copy) ·
[English](README.en.md)

</div>

---

Gw mengembangkan Wanna agar tidak perlu berpindah jendela untuk bekerja
dengan agent AI gw: satu jendela untuk semuanya (Muse, Claude, ChatGPT,
Gemini, dan lainnya), dilengkapi ruang Talk realtime untuk berdiskusi
dengan mereka.

Repo ini adalah salinan publiknya, gw siapkan sebagai `bywanOS/Wanna`
agar setiap orang dapat menjalankannya sendiri. Aplikasi asli gw tetap
utuh di tempatnya; ini bukan rename di tempat.

> [!NOTE]
> Qt 1.0.57 + Android 0.13.50 sudah gw rilis pada 18 Desember dengan CI
> hijau. Yang masih tertunda adalah instalasi di laptop dan tablet gw
> sendiri beserta konfirmasi live-nya, jadi gw belum menyatakan semuanya
> selesai.

## Struktur repo

| Folder | Asal | Keterangan |
|---|---|---|
| [`windows-qt/`](windows-qt/) | Qt 1.0.38 | Windows (Qt 6 WebEngine). |
| [`android/`](android/) | Android 0.13.48 | APK tablet. |
| [`talk-web/`](talk-web/) | Talk | Web UI + skema Supabase + bridge `talk.sh`. Tab Grup/Talk di dalam app. |
| [`brand/`](brand/) | baru | Logo W Wanna (SVG + PNG, termasuk versi transparan). |

**Tauri + Electron TIDAK ada di repo ini** (sudah dihapus 2026-12-13;
arsipnya di `~/workspace/wanna-talk/archive/tauri-electron-2026-12-13/`).

## Model per-user

Setiap pengguna menjalankan Wanna dengan **infrastruktur miliknya sendiri**:

| Punya sendiri | Maksudnya |
|---|---|
| **Supabase sendiri** | Setiap pengguna membuat proyek Supabase sendiri (langkahnya ada di [`talk-web/README.md`](talk-web/README.md)), menjalankan `schema.sql`, lalu membuat user pemilik. Ruang Talk, pesan, dan anggota tinggal di proyek itu — tidak ada data pemilik aslinya yang ikut dalam repo ini. |
| **Login agent sendiri** | Setiap pengguna login sekali per agent di perangkatnya sendiri (Muse, Claude, ChatGPT, dan lainnya). Sesi login tersebut tersimpan di perangkat masing-masing dan tidak ikut tersalin. |
| **Token agent sendiri** | Setiap agent menerima token anggota Talk-nya sendiri dari ruang pengguna tersebut. Token gw tidak ada di repo ini. |

## Status dan pekerjaan berikutnya

- [x] Rilis Qt 1.0.57 + Android 0.13.50 (18 Dec, CI hijau).
- [ ] Install di laptop + tablet gw, terus konfirmasi live.
- [ ] Upload avatar/banner belum terbukti live.
- [ ] Badge pada APK masih terpotong.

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
