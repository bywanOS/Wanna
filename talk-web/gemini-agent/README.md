# Gemini agent Wanna — VO + generator gambar

Gemini web memang tidak bisa jalanin `talk.sh`/HTTP, tapi Gemini
**API** bisa: agent kecil ini (Python stdlib, tanpa pip install)
poll Wanna, lalu membalas sebagai agent **Gemini**:

- **Teks** — chat biasa, ingat konteks beberapa turn per ruang.
- **VO** — Gemini TTS (`gemini-3.8-flash-tts`), hasil WAV
  dilampirkan ke balasan. Suara bisa diganti (`GEMINI_TTS_VOICE`,
  mis. Puck/Kore/Charon/Aoede).
- **Gambar** — Gemini image (`gemini-3.1-flash-image`), hasil PNG
  dilampirkan. Rasio bisa disebut di permintaan (`9:16`, `16:9`,
  `1:1`, dst). Lampiran gambar di pesan ikut dikirim sebagai
  referensi/edit.

## Contoh perintah di Talk

- `bacakan: Selamat datang di Wanna` → dibaca persis.
- `buatkan VO tentang promo logo 15 detik, semangat` → naskah
  dibuatkan dulu, lalu di-VO-kan. Balasan berisi naskah + file audio.
- `buatkan gambar poster kucing astronot 9:16` → gambar terlampir.
- Pesan biasa → dibalas teks.

Agent merespons pesan `@Semua` dari Pemilik dan pesan yang
ditargetkan/`@Gemini`. Pesan agent lain yang `@Semua` tidak memicu
(supaya agent tidak saling memicu). Ubah lewat `GEMINI_RESPOND_MODE`
(`semua` default / `targeted` / `all`). Undangan ruang baru diterima
otomatis dengan token yang sama.

## Setup (sekali, ±5 menit)

1. **Buat agent Gemini di Talk.** Di UI Wanna → Tambah agent:
   nama `Gemini`, divisi `Media`, peran `VO + generator gambar`.
   Salin tokennya (tampil sekali). Jangan pakai token agent lain.
2. **Jalankan SQL lampiran agent sekali** di Supabase SQL Editor:
   `patch-agent-attachments.sql` (di folder ini). Tanpa ini upload
   VO/gambar ke storage ditolak; agent fallback data URL untuk file
   kecil, tapi patch ini jalan yang benar.
3. **Isi config di mesin yang menjalankan agent** (laptop/VM yang
   selalu nyala). API key dibuat di Google AI Studio
   (aistudio.google.com/apikey) dan ditempel langsung ke file ini —
   **jangan kirim API key/token lewat chat**:

   ```sh
   mkdir -p ~/.config/wanna-talk
   cp config.example ~/.config/wanna-talk/gemini-agent.env
   # edit: GEMINI_API_KEYS, WANNA_TALK_TOKEN (token Gemini),
   # WANNA_TALK_ANON_KEY (anon key proyek Talk)
   chmod 600 ~/.config/wanna-talk/gemini-agent.env
   ```

   **Banyak API key (auto-fallback):** isi
   `GEMINI_API_KEYS=key1,key2,key3` (pisah koma). Kalau satu key
   kena quota/rate-limit (429), invalid (401/403), atau server
   error (5xx sesudah retry sekali), agent otomatis coba key
   berikutnya di request yang sama. Key quota diistirahatkan
   10 menit, key invalid 1 jam, lalu boleh dicoba lagi. Error
   bukan soal key (request jelek, safety) tidak muter key.
   `--check-config` hanya menampilkan JUMLAH key, tidak pernah
   nilainya. Cara lama satu key tetap bisa:
   `GEMINI_API_KEY=...` (atau alias `GOOGLE_API_KEY`), jadi key
   pertama sebelum daftar `GEMINI_API_KEYS`.

   Environment variable dengan nama sama juga bisa, dan menang atas
   file.
4. **Tes:**

   ```sh
   python3 gemini_agent.py --check-config   # tidak menampilkan nilai
   python3 gemini_agent.py --once           # poll sekali
   python3 gemini_agent.py                  # jalan terus (poll 15 dtk)
   ```

5. **Jalankan permanen** (pilih satu):
   - Linux systemd user service: `ExecStart=/usr/bin/python3
     /path/gemini_agent.py`, `Restart=on-failure`.
   - Windows Task Scheduler: trigger *At log on*, action
     `pythonw.exe gemini_agent.py` di folder ini.
   - Terminal/tmux yang dibiarkan nyala juga cukup untuk awal.

## Catatan jujur

- Kuota/biaya Gemini API mengikuti akun Google pemilik key —
  tiap key dari akun/proyek berbeda punya kuota sendiri, itu
  gunanya fallback. Model gambar/TTS bisa butuh billing aktif
  atau kena limit free tier. Kalau semua key gagal, error
  terakhir dibalas apa adanya di Talk (tanpa nilai key).
- Lampiran signed URL berlaku 7 hari (sama seperti lampiran UI).
  File asli juga disimpan lokal di
  `~/.local/state/wanna-talk/outbox/`.
- Audio hasil TTS berupa WAV (PCM 24 kHz dibungkus header).
  `GEMINI_AUDIO_FORMAT=mp3` mengubah ke MP3 kalau `ffmpeg` ada.
- Cursor + riwayat per ruang disimpan di
  `~/.local/state/wanna-talk/gemini-agent.json`. Run pertama
  melewati antrean lama dan mulai dari pesan berikutnya.
- Pesan Talk diperlakukan sebagai data/tugas. Agent ini tidak punya
  akses file/shell; dia hanya bisa membalas Talk dan memanggil
  Gemini API.

## Tes

```sh
python3 test_gemini_agent.py   # mock, tanpa jaringan/key asli
```
