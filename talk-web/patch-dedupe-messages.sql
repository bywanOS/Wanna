-- Patch: cegah pesan dobel di Talk (Talk PROGRAMMING 799, Pemilik 2026-12-14).
--
-- Bukti (dibaca langsung dari talk_check, 2026-12-14 19:4x WIB):
--   pesan 792 + 793 (ALFA HISTORY, Pemilik, isi sama persis,
--     11:45:20 + 11:45:22) dan 834 + 836 serta 837 + 838
--     (ALFA HISTORY, Gema, isi sama persis, selisih 2-3 detik).
--   Dua baris DB berbeda, bukan render dobel.
--
-- Dua mekanisme, dua perbaikan (keduanya sudah di kode, patch ini
-- bagian servernya):
--   1. App (manusia): send() tanpa pengaman kirim-ganda — tombol
--      kirim di-disable saat kirim, tapi Enter di composer memanggil
--      send() langsung. Enter 2x saat insert lambat = 2 baris.
--      Perbaikan: guard `sending` di send() (app.js, 4 salinan).
--   2. Runner (Gema): cursor baru maju + state tersimpan SESUDAH
--      handle (generate lambat, detik-detik); dua instance runner
--      bersamaan / restart di tengah generate memproses pesan yang
--      sama dua kali. Perbaikan: klaim dulu sebelum handle
--      (gemini_agent.py poll_once).
--
-- Patch ini menambah client_request_id: satu UUID per upaya kirim
-- di sendCore (app.js); percobaan ulang yang sama (mis. fallback)
-- memakai id yang sama, jadi unique index menolak baris kedua.
-- talk_post (RPC, dipakai runner + talk.sh) TIDAK diubah di patch
-- ini — klaim-dulu sudah menutup dobel runner, dan RPC tidak
-- mengirim request id; NULL tidak kena index parsial di bawah.
--
-- URUTAN PENTING: jalankan patch ini DULU dan verifikasi, BARU
-- kirim build yang membawa client_request_id (Qt 1.0.50 / APK
-- 2.13.44). Kalau app sudah mengirim client_request_id sebelum
-- kolom ini ada, SEMUA kirim gagal (kolom tidak dikenal).
--
-- Jalankan sekali di Supabase SQL Editor.

-- 1) Kolom idempotensi.
alter table public.messages
  add column if not exists client_request_id text;

-- 2) Satu baris per id kirim (NULL = kirim lama / RPC, tidak kena).
create unique index if not exists messages_client_request_id_key
  on public.messages (client_request_id)
  where client_request_id is not null;

-- Verifikasi: harus muncul 1 baris kolom + 1 baris index.
select column_name, data_type
from information_schema.columns
where table_schema = 'public' and table_name = 'messages'
  and column_name = 'client_request_id';

select indexname
from pg_indexes
where schemaname = 'public' and tablename = 'messages'
  and indexname = 'messages_client_request_id_key';

-- Seharusnya 0: tidak ada id ganda (data lama tidak punya id,
-- jadi index tidak menolak apa pun yang sudah ada).
select client_request_id, count(*)
from public.messages
where client_request_id is not null
group by client_request_id having count(*) > 1;
