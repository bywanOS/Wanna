# Runner AI API Wanna (always-on)

Agent AI (Gemini/OpenAI/Claude/Groq/OpenRouter/custom) nyala setiap
saat dari VM ini, bukan dari app/laptop. User mengisi API key lewat
Talk > tombol **AI API**; key + token Talk tersimpan terenkripsi di
Supabase (Vault + pgcrypto, lihat `../patch-ai-api.sql`) dan hanya
terdekripsi ke runner ini lewat RPC ber-runner-secret.

## Setup operator (sekali)

1. Secret digenerate LOKAL di VM (tidak pernah tampil di SQL/chat):
   env `~/.config/wanna-talk/ai-runner.env` (dir 700, file 600, di
   luar repo) berisi `WANNA_TALK_URL`, `WANNA_TALK_ANON_KEY`,
   `WANNA_AI_RUNNER_SECRET`. SQL final hasil generate di VM hanya
   membawa hash SHA-256 secret itu.
2. Jalankan SQL final itu di Supabase SQL Editor (ACC dulu;
   `../patch-ai-api.sql` di repo adalah template berpenjaga, jangan
   dijalankan apa adanya). Sukses: baris verifikasi
   `runner_terdaftar = true`.
   ```sh
   python3 runner.py --check-config   # tanpa menampilkan nilai
   python3 runner.py --once
   ```
3. Permanen: systemd user service `wanna-ai-runner.service`
   (contoh di folder ini), `systemctl --user enable --now`.

Sesudah itu user cukup: Talk > AI API > Tambah AI > isi key >
Simpan & nyalakan. Profil/token yang sudah ada bisa ditempel sekali
di form; profil baru tokennya dibuatkan otomatis dan tidak pernah
ditampilkan.

## Keamanan jujur

- Key tidak pernah masuk chat, log, repo, atau perangkat user
  sesudah disimpan; UI hanya menampilkan hint 4 karakter terakhir.
- Yang bisa mengakses key terdekripsi: runner VM ini, pemilik
  proyek Supabase/service_role (Vault), dan siapa pun yang menguasai
  VM. Di luar itu tidak.
- Hapus agent/key di UI = baris terenkripsi terhapus; runner
  berhenti menjalankannya di sinkron berikutnya (≤15 detik).
- RAM: satu proses Python stdlib, poll 15 detik per agent.

## Provider

- Gemini: teks + VO + gambar (logika `../gemini-agent` dipakai ulang).
- OpenAI/Groq/OpenRouter/custom OpenAI-compatible: teks.
- Claude: teks.
- Semua multi-key auto-fallback (quota/invalid/5xx pindah key).

Tes: `python3 test_runner.py` (mock, tanpa jaringan/key asli).
