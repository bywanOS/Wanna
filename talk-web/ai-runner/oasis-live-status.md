# Live Status Oasis dari Laptop — Desain + Prosedur Refresh

> Dibangun 2026-12-18 16:30–17:00 WIB (subagent, copy repo). Mr Wan 16:08 WIB:
> "oasisnya bukan yang live di laptop gw cuy, cuma bisa klik-klik doang."
> Pilihannya yang dia gas 16:29 WIB: "live status dari laptop".
> App Oasis asli itu Win32 native — tidak bisa jalan di dalam tab browser.
> Jadi artifact ini BUKAN app-nya, melainkan **status live-nya**: data nyata
> dari proses Oasis di laptop, di-refresh oleh runner.

## 1. Bukti investigasi (read-only, 2026-12-18 16:30 WIB, via lap.sh)

- **Oasis SEDANG TIDAK JALAN** saat dicek: `Get-CimInstance Win32_Process`
  (Name `Oasis.exe`) kosong, `Get-Process` kosong, tidak ada jendela
  berjudul Oasis. Terakhir terbukti jalan: PID 29256, 2026-12-18 02:03 WIB
  (WS 99 / Private 116,3 MB). Jadi refresh pertama kemungkinan besar
  menghasilkan artifact "TIDAK JALAN" — itu hasil yang jujur, bukan gagal.
- **Nama proses: `Oasis`** (Oasis.exe). **Terinstal di
  `%LOCALAPPDATA%\Programs\Oasis`** (folder ada). Banyak build dev
  `Oasis.exe` di `D:\1. SOFTWARE\1.3 OASIS` (dist-next*, source-lyrics-*)
  — reader memilih proses yang jalurnya di bawah folder terinstal, kalau
  ada; kalau tidak, proses Oasis pertama (dan melaporkan jumlahnya).
- **WannaRunner ada salinannya di VM** (`~/workspace/laptop-runner/src/`):
  `runner.py` (poll `runner_tasks` 10 dtk) + `whitelist.py` + `docs/PROTOCOL.md`.
- **Dev runner membatasi python**: `validate_command` (dev_runner.py) dan
  `dev_validate_command` (laptop-whitelist-dev.py) mengizinkan python
  HANYA `-m pytest` / `-m py_compile` — di dua lapis. `powershell` eksplisit
  ditolak (`test_program_ditolak`). Node diizinkan tanpa batas subcommand,
  tapi Node tidak bisa membaca memori proses lain tanpa modul native.
  `npm run` bisa menembus batas itu lewat package.json — itu **bypass
  allowlist, DITOLAK sebagai desain** (jangan dipakai).

## 2. Arsitektur (jalur yang dipakai — tanpa jalur istimewa baru)

```
Mr Wan: "refresh status Oasis" (chat / Talk)
  -> Parent enqueue runner_tasks kind="audit" (browser SQL Editor)
  -> WannaRunner (laptop, poll 10 dtk) jalankan tools/oasis-status.ps1
     (powershell -File, Hidden, tanpa console) -> JSON ke stdout
     (result.log_tail, <= 4000 karakter) + tulis tools/oasis-status.json
  -> Parent baca result (browser SQL), render HTML
     (render_oasis_status.py), simpan artifact oasis_live_status
     sebagai versi baru (browser SQL — rute yang sama seperti v2/v3)
  -> Parent lapor ke Mr Wan (jalan/mati, RAM)
```

Jalur alternatif (Dev room, JAY sebagai Developer): sesudah audit jalan,
JAY menjalankan tool `oasis_status` di DevSession — tool membaca
`tools/oasis-status.json` + `tools/oasis-status-template.html` dari root
proyek (executor read_file), me-render, lalu `artifact_save` (pointer
otomatis ter-posting). Lihat §5.

Kenapa `audit`, bukan `run-ps1`: kind `audit` memang dibuat untuk ini
("jalankan skrip audit baca-saja (cek versi, RAM, file, hash)" —
PROTOCOL.md). Di salinan whitelist ini, path `.ps1` kind audit TIDAK
dicek root (hanya karakter terlarang) — jadi skrip boleh di
`D:\1. SOFTWARE\1.3 OASIS\tools\`. **Caveat**: samakan dengan whitelist
live di laptop saat deploy; kalau ternyata live mewajibkan root, pakai
`run-ps1` dengan skrip di `E:\01. TITIPAN ALWAN\06. ARSIP AGENT\...`
(root yang diizinkan) — skripnya sama, hanya lokasinya beda.

## 3. File yang dibangun (semua di copy `~/workspace/wanna-talk/repo/`)

| File | Isi |
|---|---|
| `tools/oasis-status.ps1` | Reader: CIM `Win32_Process` (Name `Oasis.exe`) -> PID, exe path, versi exe (FileVersionInfo, `0.1.56.0` -> `0.1.56`), WorkingSet + PrivatePageCount (MB, 1 desimal), mulai (CIM CreationDate), uptime, checked_at WIB (+offset zona lokal). Versi terinstal dari `%LOCALAPPDATA%\Programs\Oasis\Oasis.exe` + `installed_exists` (Test-Path) — pembeda "file ada tapi tanpa info versi" vs "file tidak ada" (koreksi 16:47 WIB: exe 0.1.56 ada, 4.218.368 B, tapi tanpa FileVersion/ProductVersion, jadi `installed_version` null). Output: 1 baris JSON ke stdout + tulis `oasis-status.json` di samping skrip (UTF-8 tanpa BOM; satu-satunya tulis). Exit 0 walau tidak jalan; exit 1 hanya kalau pembacaan gagal. |
| `talk-web/ai-runner/oasis_status_template.html` | Template artifact status (2,8 KB): tema gelap Oasis, kartu JALAN (hijau) / TIDAK JALAN (merah), grid fakta (PID, versi, RAM WS/Private, mulai, uptime, exe, versi terinstal, terakhir dicek), catatan jujur. Placeholder `{{...}}`. Tanpa JS, tanpa request eksternal. |
| `talk-web/ai-runner/render_oasis_status.py` | Renderer + validator: `parse_status()` (tolak data bertentangan — mis. running=false tapi ada PID), `render_status_html()` (escape HTML, semua placeholder terisi, <= 100 KB, tanpa http/https/script/img/link), `summary_for()` (<= 200 karakter), CLI `render_oasis_status.py template.html status.json`. Konstanta: `ARTIFACT_NAME = "oasis_live_status"`, `OASIS_ROOM_ID = "32b24dbb-a79e-4569-86fd-e3a9f8b6210e"`. |
| `talk-web/ai-runner/dev_runner.py` | Tool baru `oasis_status` (Developer saja): baca JSON + template via executor, render, `artifact_save` (buat baru kalau `artifact_id` kosong, update kalau ada — base_version dibaca dulu via `artifact_get`). Pointer otomatis. `ROLE_TOOLS`, `TOOL_SPEC`, docstring diperbarui. |
| `talk-web/ai-runner/test_dev_runner.py` | `OasisStatusToolTest` (6 tes) + `RenderOasisStatusTest` (6 tes). Suite: **59 tes, OK** (sebelumnya 47). |
| `~/workspace/wanna-talk/oasis-status-sample-running.html` | Render demo — data contoh berbentuk data nyata (PID 29256, WS 99,0 / Private 116,3 MB, 0.1.56, dicek 2026-12-18 02:03 WIB; started_at/uptime ilustratif). |
| `~/workspace/wanna-talk/oasis-status-sample-stopped.html` | Render demo — kasus tidak jalan (kondisi nyata 16:30 WIB). |

## 4. Prosedur refresh (manual, v1 — sesuai §9.4: eksplisit, bukan otomatis)

1. **Deploy dulu (sekali, perlu gas Mr Wan — via lap.sh scp):**
   - `tools/oasis-status.ps1` -> `D:\1. SOFTWARE\1.3 OASIS\tools\oasis-status.ps1`
   - `talk-web/ai-runner/oasis_status_template.html` -> `D:\1. SOFTWARE\1.3 OASIS\tools\oasis-status-template.html`
   - (Dev runner baru `dev_runner.py` + `render_oasis_status.py` ikut deploy
     ai-runner berikutnya — jalurnya sama seperti deploy talk-web sebelumnya.)
2. **Enqueue audit (browser SQL Editor, Supabase "Bywan Agents"):**
   ```sql
   insert into public.runner_tasks (kind, approved_by, status, payload)
   values ('audit', 'mr-wan', 'pending', jsonb_build_object(
     'id', 'oasis-status-YYYYMMDD-HHMM',
     'kind', 'audit', 'approved_by', 'mr-wan',
     'approved_at', now(),
     'source_chat', 'Wanna Talk',
     'args', jsonb_build_object(
       'ps1', 'D:\1. SOFTWARE\1.3 OASIS\tools\oasis-status.ps1'),
     'timeout_sec', 60));
   ```
   (Cek dulu nama kolom tabel `runner_tasks` — dari runner.py: kolom
   `kind`, `approved_by`, `status`, `payload`, `result`, `id`.)
3. **Tunggu ~10–30 dtk, baca hasil:**
   ```sql
   select id, status, result from public.runner_tasks
   where payload->>'id' = 'oasis-status-YYYYMMDD-HHMM';
   ```
   `status='done'`, `result.log_tail` berisi 1 baris JSON status.
   Kalau `status='rejected'`, baca `result.error` (biasanya ACC/root).
4. **Render + simpan artifact (VM):**
   ```sh
   python3 render_oasis_status.py oasis_status_template.html status.json > oasis_live_status.html
   ```
   Lalu simpan via browser SQL seperti v2/v3: `INSERT` versi baru ke
   `artifact_versions` (parent_version = versi saat ini, author ikut
   versi sebelumnya) + `UPDATE artifacts SET current_version = ...`
   — pertama kali: buat artifact baru `oasis_live_status`, type `html`
   (p_artifact_id null). Atau: JAY jalankan tool `oasis_status` di Dev
   room (butuh JSON + template sudah di-deploy di proyek).
5. **Lapor ke Mr Wan** (jalan/mati + RAM + waktu cek). Kalau Oasis mati,
   artifact-nya JUJUR bilang TIDAK JALAN — jangan menyalakan app tanpa
   perintah dia.

## 5. Yang sudah terverifikasi

- `node --check` tidak relevan (tidak ada JS baru); `python3 -m py_compile
  dev_runner.py render_oasis_status.py` OK; suite **59 tes OK, 0 fail**
  (47 lama + 12 baru: 6 tool + 6 render).
- Render demo jalan + tidak ada placeholder tersisa, ukuran ~2,9 KB,
  tanpa URL eksternal; summary <= 200 karakter.
- `.ps1`: sintaks DITINJAU manual baris per baris — **BELUM DIEKSEKUSI**
  (tidak ada PowerShell di VM). Audit pertama di laptop adalah tes
  nyatanya; kalau `exit_code != 0`, hasil task menunjukkan errornya.
- Proses `Oasis` + path terinstal terverifikasi read-only dari laptop;
  kondisi "tidak jalan" terverifikasi 16:30 WIB.

## 6. Yang masih terbuka / belum diketahui

- **Whitelist live**: apakah kind `audit` di laptop sama dengan salinan
  (tanpa cek root)? Verifikasi saat deploy; fallback `run-ps1` + lokasi E:.
- **Lokasi runtime ai-runner**: impor `render_oasis_status` di
  dev_runner.py memakai impor sibling (pola yang sama seperti
  `import dev_runner as dr` di runner.py). Kalau runtime laptop memakai
  layout lain, tool gagal dengan pesan jelas (bukan diam-diam).
- **Refresh otomatis (cron/jadwal)**: TIDAK dibangun — butuh ACC Mr Wan
  untuk kerja berulang (dan tiap refresh butuh `approved_by='mr-wan'`).
  Opsi kalau dia minta nanti: cron yang enqueue audit + simpan.
- **"Terakhir terlihat"**: artifact tidak mengarangnya; riwayat versi
  adalah catatannya. Kalau nanti dibutuhkan, simpan `last_seen` dari
  versi terakhir yang `running=true`.
- **Lagu yang sedang diputar**: TIDAK ada di status — tidak bisa dibaca
  dari proses (judul window tidak berisi lagu). Jangan tambahkan tebakan.
