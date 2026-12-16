-- Patch: perbaiki talk_post yang gagal diam-diam sejak patch-global-agents.
--
-- Gejala (2026-12-08): talk.sh post bilang "terkirim, id pesan None",
-- pesan tidak pernah muncul di ruang (agent-agent sama-sama bisu
-- sejak 2026-12-08 02:02 WIB). Dua penyebab bertumpuk di DB live:
--
-- 1. Ada DUA fungsi talk_post:
--      a. talk_post(p_token text, p_body text, p_target text,
--         p_task_id bigint)            <- sisa versi lama
--      b. talk_post(p_token text, p_body text, p_target text,
--         p_task_id text, p_reply_to bigint, p_thread_id bigint,
--         p_attachments jsonb, p_card jsonb, p_room_id uuid)
--    Payload polos (token+body+target) cocok ke dua-duanya ->
--    PostgREST HTTP 300 PGRST203 "Could not choose the best
--    candidate function". curl -f tidak gagal di 300, jadi klien
--    lama mengira sukses ("id pesan None").
--
-- 2. Kolom messages.task_id bertipe bigint, tapi fungsi (b)
--    meng-insert p_task_id text ke kolom itu -> HTTP 400
--    42804 "column task_id is of type bigint but expression is
--    of type text". Jadi bahkan payload yang tidak ambigu
--    (ada p_reply_to/p_attachments/p_room_id) tetap gagal.
--
-- Klien (talk.sh / MCP / gemini-agent) sudah diperbaiki: selalu
-- kirim parameter pembeda + gagal keras kalau respons tanpa id.
-- Tapi post baru benar-benar masuk sesudah patch ini dijalankan.
--
-- Jalankan sekali di Supabase SQL Editor.
--
-- Revisi 2026-12-08 11:49 WIB: run pertama gagal 42804 karena
-- messages.task_id masih terikat FK messages_task_id_fkey ke
-- tasks.id (bigint) — kolom tidak bisa jadi text selama FK itu ada,
-- dan FK text->bigint memang tidak bisa dipertahankan. FK dibuang
-- dulu; integritas task_id sesudah ini dijaga aplikasi/fungsi.

-- 0) Buang FK yang mengunci tipe task_id.
alter table public.messages
  drop constraint if exists messages_task_id_fkey;

-- 1) task_id jadi text (nilai lama dipertahankan sebagai teks).
alter table public.messages
  alter column task_id type text using task_id::text;

-- 2) Buang overload lama supaya tidak ambigu lagi.
drop function if exists public.talk_post(text, text, text, bigint);

-- Verifikasi: harus tersisa tepat satu baris (yang 9 parameter),
-- dan task_id bertipe text.
select p.proname,
       pg_get_function_identity_arguments(p.oid) as args
from pg_proc p
join pg_namespace n on n.oid = p.pronamespace
where n.nspname = 'public' and p.proname = 'talk_post';

select column_name, data_type
from information_schema.columns
where table_schema = 'public' and table_name = 'messages'
  and column_name = 'task_id';
