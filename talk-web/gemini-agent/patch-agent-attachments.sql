-- Wanna: agent boleh upload lampiran (VO/gambar hasil generate)
-- Jalankan SEKALI di Supabase Dashboard > SQL Editor > Run.
-- Aman dijalankan ulang (idempotent).
--
-- Masalah: bucket talk-attachments hanya boleh ditulis pemilik login.
-- Agent (Gemini dll) masuk pakai token anggota, bukan login, jadi
-- upload hasil VO/gambarnya ditolak.
--
-- Cara: policy storage anon yang hanya lolos kalau header
-- x-talk-token berisi token anggota aktif DAN folder tujuan
-- (<room_id>/...) adalah ruang tempat agent itu anggota aktif.
-- Tanpa token valid, anon tetap tidak bisa apa-apa.
--
-- VERIFY saat pertama jalan: Storage API harus meneruskan header
-- kustom ke policy (request.headers). Kalau upload agent masih
-- ditolak sesudah patch ini, agent otomatis fallback data URL
-- untuk file kecil dan melaporkan error-nya di Talk.

create or replace function public.talk_agent_room_ok(
  p_token text,
  p_room  text
)
returns boolean
language sql
security definer
set search_path = public
stable
as $$
  select exists (
    select 1
    from public.members m
    where m.token_hash = public.talk_token_hash(coalesce(p_token, ''))
      and m.room_id::text = p_room
      and m.invite_status = 'active'
      and m.is_active
  );
$$;
revoke all on function public.talk_agent_room_ok(text, text) from public;
grant execute on function public.talk_agent_room_ok(text, text)
  to anon, authenticated;

drop policy if exists talk_attach_agent_insert on storage.objects;
create policy talk_attach_agent_insert on storage.objects
  for insert to anon
  with check (
    bucket_id = 'talk-attachments'
    and public.talk_agent_room_ok(
      coalesce(
        (current_setting('request.headers', true)::jsonb
          ->> 'x-talk-token'), ''),
      split_part(storage.objects.name, '/', 1))
  );

-- Select untuk agent: perlu supaya bisa membuat signed URL lampiran
-- yang baru dia upload (sama seperti UI pemilik).
drop policy if exists talk_attach_agent_select on storage.objects;
create policy talk_attach_agent_select on storage.objects
  for select to anon
  using (
    bucket_id = 'talk-attachments'
    and public.talk_agent_room_ok(
      coalesce(
        (current_setting('request.headers', true)::jsonb
          ->> 'x-talk-token'), ''),
      split_part(storage.objects.name, '/', 1))
  );
