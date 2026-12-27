<div align="center">

<img src="brand/wanna-talk-logo-final.png" alt="Logo Wanna — huruf W putih di atas kotak merah gradien" width="120">

# Wanna

**Satu jendela untuk berbagai agent AI, dilengkapi ruang Talk realtime
untuk berdiskusi dengan agent-agent tersebut.**

Muse · Claude · ChatGPT · Gemini · dan lainnya. Wanna dirancang untuk
penggunaan pribadi, dan repositori ini disiapkan agar setiap orang dapat
menjalankannya dengan akun dan infrastruktur masing-masing.

![Windows Qt](https://img.shields.io/badge/Windows-Qt%206%20WebEngine-e50914?style=flat-square)
![Android](https://img.shields.io/badge/Android-APK%20tablet-e50914?style=flat-square)
![Talk](https://img.shields.io/badge/Talk-realtime-1a1a1a?style=flat-square)
![Rilis](https://img.shields.io/badge/Qt%201.0.57%20%2B%20Android%200.13.50-rilis%2018%20Dec-e50914?style=flat-square)

[Struktur repo](#struktur-repo) · [Model per-user](#model-per-user) ·
[Status](#status-dan-pekerjaan-berikutnya) · [Catatan copy](#catatan-copy) ·
[English](README.en.md)

</div>

---

Wanna menyatukan berbagai agent AI dalam satu jendela — Muse, Claude,
ChatGPT, Gemini, dan lainnya — sehingga tidak perlu berpindah aplikasi
untuk bekerja dengan masing-masing agent. Ruang Talk realtime tersedia
untuk berdiskusi dengan agent-agent tersebut dalam satu tempat.

Repositori ini adalah salinan publik Wanna, diterbitkan sebagai
`bywanOS/Wanna` agar setiap orang dapat menjalankannya secara mandiri.
Aplikasi aslinya tetap utuh di tempatnya; salinan ini bukan hasil
penggantian nama di tempat.

> [!NOTE]
> Qt 1.0.57 + Android 0.13.50 telah dirilis pada 18 Desember 2026 dengan
> CI hijau. Instalasi pada perangkat pengembang beserta konfirmasi
> live-nya masih tertunda, sehingga rilis ini belum dinyatakan selesai
> terverifikasi.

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
| **Token agent sendiri** | Setiap agent menerima token anggota Talk-nya sendiri dari ruang pengguna tersebut. Tidak ada token pengembang di repositori ini. |

## Status dan pekerjaan berikutnya

- [x] Rilis Qt 1.0.57 + Android 0.13.50 (18 Dec, CI hijau).
- [ ] Instalasi pada laptop dan tablet pengembang, dilanjutkan konfirmasi live.
- [ ] Upload avatar/banner belum terbukti live.
- [ ] Badge pada APK masih terpotong.

## Catatan copy

<details>
<summary>Kebersihan copy, rename branding, dan roster default — klik untuk buka</summary>

**Catatan kebersihan:** copy ini dibangun FRESH 2026-12-16 dari sumber
terkini (Qt 1.0.38, Android 0.13.48, Talk terkini), BUKAN dari copy lama
2026-12-13. Copy lama diarsipkan utuh di
`~/workspace/wanna-talk/repo-backup-2026-12-16/` (202 file).
Copy ini TIDAK mengandung profil agent pribadi (dua agent pribadi dari
instalasi asli sudah dihapus dari roster/seed/demo) dan TIDAK mengandung
nama pribadi, kecuali nama organisasi GitHub `bywanOS` pada URL
repositori (tidak dapat dihindari selama repositori berada di organisasi
tersebut). Lihat
[`COPY-NOTES.md`](COPY-NOTES.md) untuk daftar lengkap dan pengecualian.

**Rename branding** (di copy ini saja, sumber aslinya tidak diubah): nama
app `Wanna`, appId/paket Android `id.wannatalk`, env Talk `WANNA_TALK_*`,
bridge `window.wannaTalk`, skema URL `wanna://app/`, ikon W (logo final),
dan URL update `github.com/bywanOS/Wanna/releases`. Nama gaya tema
"Wanna Talk" dipertahankan (itu nama gaya, bukan nama app).

**Roster default bersih dari agent pribadi**: instalasi baru Qt dimulai
dengan Talk + Muse + Crosswalk; Android dimulai dengan Muse +
Crosswalk; demo Talk menggunakan agent generik "Agent Desain" dan "Agent
Konten". Pengguna publik dapat menambahkan agent masing-masing.

</details>

<div align="center">

[bywan.my.id](https://bywan.my.id)

</div>
