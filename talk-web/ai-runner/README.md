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

## Dev runner — perluasan tool-use (Dev room)

Agent dengan division `Dev` (Reviewer / Developer / Tester, sub-agent
dari satu Muse — lihat `../dev-room-spec.md` §3) menjalankan
tool-use lewat modul `dev_runner.py`, bukan cuma balas chat:

- **Pemicu:** pesan manusia (`kind='human'`) di Dev room yang
  menargetkan sub-agent Dev. Pesan agent/sistem tidak pernah
  menjalankan perintah. Polling tetap yang sudah ada (15 dtk/agent).
- **Tool:** `read_file`, `write_file`, `run_command`, `list_dir`,
  `search_text`. Model membalas JSON tool-call; runner memvalidasi,
  mengeksekusi, lalu memberi hasil kembali ke model (maks 12 langkah).
- **Eksekusi di laptop via WannaRunner** (VM tidak pegang file laptop):
  `BridgeExecutor` menulis task kind `dev-*` ke tabel Supabase
  `runner_tasks` (`approved_by='mr-wan'`) dan menunggu hasilnya.
  `LocalExecutor` hanya aktif kalau env `WANNA_DEV_LOCAL_ROOT`
  terisi (tes + dev VM).
- **Batas keamanan** (dua lapis: di sini + di laptop):
  path harus di bawah `rooms.project.local_path`, traversal dan
  file sensitif ditolak; perintah tanpa shell dengan allowlist
  program (git baca saja, cargo test/check/build/clippy,
  python -m pytest/py_compile, pytest, npm, node); peran
  membatasi tool (Reviewer baca saja, Tester baca + uji,
  Developer penuh); git tulis tidak ada di v1.
- **Hasil ke Talk** sebagai pesan `card.dev` (renderer di
  `../app.js`): `diff` (+/- per file, >16 KB jadi lampiran),
  `terminal` (output dipotong), `task` (perintah/dibaca/dicari/durasi).
- **Artifact (§8 spek):** tool `artifact_list` / `artifact_get` /
  `artifact_save` lewat RPC `talk_artifact_*`
  (`../patch-artifact.sql`, file saja — belum dijalankan di live).
  Save yang berhasil langsung mem-posting pointer
  `card.dev='artifact'` ke room; batas 100 KB per versi, ringkasan
  maks 200 karakter; konflik `versi sudah berubah` -> baca ulang.
  Peran: Reviewer list/get saja, Tester list/get saja, Developer
  penuh. Panel + renderer artifact ada di keempat salinan `app.js`.
- **Aktivasi (belum jalan di live):** jalankan
  `../patch-dev-runner.sql` di Supabase (ACC Mr Wan, sesudah
  `patch-dev-room.sql`) + gabungkan `laptop-whitelist-dev.py` ke
  whitelist WannaRunner di laptop. Sebelum itu DevSession nonaktif
  dan runner tetap membalas chat biasa.
- Env: `WANNA_DEV_LOCAL_ROOT` (lokal saja), `WANNA_DEV_MAX_STEPS`
  (default 12), `WANNA_DEV_TASK_TIMEOUT` (default 900 dtk).
- Tes: `python3 test_dev_runner.py` (mock: whitelist ditolak,
  diff besar jadi lampiran, timeout perintah, sesi tool-use,
  artifact: peran, pointer, konflik, batas 100 KB) — 46 tes.
