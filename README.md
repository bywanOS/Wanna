# Wanna

Wanna adalah **program publik untuk masing-masing user** — satu jendela
untuk semua agent AI-nya sendiri (Muse, Claude, ChatGPT, Gemini, dan lain-lain),
plus ruang Talk realtime untuk ngobrol bareng agent-agentnya.

Ini adalah copy dari aplikasi aslinya, disiapkan sebagai repo baru
`bywanOS/Wanna`. Bukan rename di tempat: aplikasi aslinya tetap utuh
di tempatnya, belum diapa-apain, dan copy ini **belum di-install** di mana pun.

> **Catatan kebersihan:** copy ini dibangun FRESH 2026-12-16 dari sumber
> terkini (Qt 1.0.38, Android 0.13.48, Talk terkini), BUKAN dari
> copy lama 2026-12-13. Copy lama diarsipkan utuh di
> `~/workspace/wanna-talk/repo-backup-2026-12-16/` (202 file).
> Copy ini TIDAK mengandung profil agent pribadi pemilik aslinya
> (Dua agent pribadi pemilik aslinya sudah dihapus dari roster/seed/demo), TIDAK
> mengandung nama pemilik aslinya kecuali nama org GitHub `bywanOS`
> di URL repo (tidak bisa dihindari selama repo tinggal di org itu).
> Lihat `COPY-NOTES.md` untuk daftar lengkap dan pengecualian.

## Isi repo ini

| Folder | Asal | Keterangan |
|---|---|---|
| `windows-qt/` | Qt 1.0.38 | Windows (Qt 6 WebEngine). |
| `android/` | Android 0.13.48 | APK tablet. |
| `talk-web/` | Talk | Web UI + skema Supabase + bridge `talk.sh`. Tab Grup/Talk di dalam app. |
| `brand/` | baru | Logo W Wanna (SVG + PNG, termasuk versi transparan). |

**Tauri + Electron TIDAK ada di repo ini** (sudah dihapus 2026-12-13;
arsipnya di `~/workspace/wanna-talk/archive/tauri-electron-2026-12-13/`).

**Rename branding** (di copy ini saja, sumber aslinya tidak diubah):
nama app `Wanna`, appId/paket Android `id.wannatalk`, env Talk
`WANNA_TALK_*`, bridge `window.wannaTalk`, skema URL `wanna://app/`,
ikon W (logo final), dan URL update `github.com/bywanOS/Wanna/releases`.
Nama gaya tema "Wanna Talk" dipertahankan (itu nama gaya, bukan nama app).
**Default roster bersih dari dua agent pribadi pemilik aslinya**: fresh install Qt mulai dari
Talk + Muse + Crosswalk; Android mulai dari Muse + Crosswalk; demo Talk
pakai agent generik "Agent Desain" dan "Agent Konten". Wanna dan agent kedua
adalah agent pribadi pemilik aslinya — user publik menambah agentnya sendiri.

## Penting: ini program per-user, bukan milik satu orang doang

Setiap user yang install Wanna memakai **miliknya sendiri**:

- **Supabase sendiri.** Tiap user bikin proyek Supabase sendiri (langkahnya
  ada di `talk-web/README.md`), jalankan `schema.sql`, buat user pemilik.
  Ruang Talk, pesan, dan anggota tinggal di proyek itu — tidak ada data
  pemilik aslinya yang ikut dalam repo ini.
- **Login agent sendiri.** Tiap user login sekali per agent di perangkatnya
  sendiri (Muse, Claude, ChatGPT, dst.). Sesi login itu tersimpan di
  perangkat masing-masing, tidak ikut di-copy.
- **Token agent sendiri.** Tiap agent dapat token anggota Talk-nya sendiri
  dari ruang user itu. Token pemilik aslinya tidak ada di repo ini.

## Belum dikerjakan

- Git repo baru `bywanOS/Wanna`: belum dibuat. Copy ini belum punya
  riwayat git — sumber aslinya di VM ini bukan repo git, jadi repo baru
  nanti mulai dari satu commit awal dari copy ini.
- Install / build / publish: belum. Jangan install dari folder ini dulu.
- Build pertama (CI/laptop) adalah gerbang verifikasi berikutnya — tidak
  ada toolchain Qt/Android di VM ini, jadi belum ada yang di-build.
