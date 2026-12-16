-- Fix upload avatar/banner/lampiran Talk (RLS 42501) — v3, 2026-12-15 22:10 WIB.
--
-- v2 GAGAL (jalan 21:31, retry 21:42 tetap 42501): 9 policy INSERT/UPDATE/
-- DELETE path-only (bucket + storage_room_exists) ternyata BELUM cukup.
-- Bukti tes isolasi 22:01–22:09 WIB: plain INSERT lolos, tapi begitu
-- ditambah RETURNING langsung 42501, dan UPSERT juga gagal meski policy
-- UPDATE di-drop. RETURNING dan ON CONFLICT DO UPDATE sama-sama butuh
-- policy SELECT — dan TIDAK ADA policy SELECT sama sekali untuk
-- talk-avatars dan talk-room-images (hanya talk-attachments yang punya).
-- Itu akar masalahnya: upload app selalu pakai upsert + RETURNING.
--
-- v3 (FIX, terverifikasi simulasi 22:10–22:14 WIB): tambah 2 policy SELECT
-- (avatar + room-images) dengan kondisi yang sama (bucket + room_exists).
-- Simulasi plain insert + RETURNING dan upsert + RETURNING persis pola
-- probe API — keduanya LOLOS, 0 sisa. Total policy storage.objects: 13.
-- CATATAN KEAMANAN: sama seperti v2 — aman SEKARANG karena hanya SATU
-- user auth (pemilik semua room); RPC tetap menegakkan
-- kepemilikan via auth.uid(). Kalau nanti ada user kedua, policy HARUS
-- ditulis ulang dengan pemeriksaan owner.
-- v1 history: helper storage_room_owned_by + owner-check gagal karena
-- Storage API project ini tidak mengisi owner/owner_id dari JWT (objek
-- lama punya owner NULL + owner_id NULL).

create or replace function public.storage_room_exists(p_room_id text)
returns boolean
language sql
security definer
stable
set search_path = public
as $$
  select exists (
    select 1 from public.rooms r
    where r.id::text = p_room_id
  );
$$;

revoke all on function public.storage_room_exists(text) from public;
grant execute on function public.storage_room_exists(text) to authenticated;

-- talk-avatars (foto agent)
drop policy if exists talk_avatar_owner_select on storage.objects;
create policy talk_avatar_owner_select on storage.objects
  for select to authenticated
  using (
    bucket_id = 'talk-avatars'
    and public.storage_room_exists(split_part(storage.objects.name, '/', 1)));
drop policy if exists talk_avatar_owner_insert on storage.objects;
create policy talk_avatar_owner_insert on storage.objects
  for insert to authenticated
  with check (
    bucket_id = 'talk-avatars'
    and public.storage_room_exists(split_part(storage.objects.name, '/', 1)));
drop policy if exists talk_avatar_owner_update on storage.objects;
create policy talk_avatar_owner_update on storage.objects
  for update to authenticated
  using (
    bucket_id = 'talk-avatars'
    and public.storage_room_exists(split_part(storage.objects.name, '/', 1)));
drop policy if exists talk_avatar_owner_delete on storage.objects;
create policy talk_avatar_owner_delete on storage.objects
  for delete to authenticated
  using (
    bucket_id = 'talk-avatars'
    and public.storage_room_exists(split_part(storage.objects.name, '/', 1)));

-- talk-room-images (banner room)
drop policy if exists talk_room_image_owner_select on storage.objects;
create policy talk_room_image_owner_select on storage.objects
  for select to authenticated
  using (
    bucket_id = 'talk-room-images'
    and public.storage_room_exists(split_part(storage.objects.name, '/', 1)));
drop policy if exists talk_room_image_owner_insert on storage.objects;
create policy talk_room_image_owner_insert on storage.objects
  for insert to authenticated
  with check (
    bucket_id = 'talk-room-images'
    and public.storage_room_exists(split_part(storage.objects.name, '/', 1)));
drop policy if exists talk_room_image_owner_update on storage.objects;
create policy talk_room_image_owner_update on storage.objects
  for update to authenticated
  using (
    bucket_id = 'talk-room-images'
    and public.storage_room_exists(split_part(storage.objects.name, '/', 1)));
drop policy if exists talk_room_image_owner_delete on storage.objects;
create policy talk_room_image_owner_delete on storage.objects
  for delete to authenticated
  using (
    bucket_id = 'talk-room-images'
    and public.storage_room_exists(split_part(storage.objects.name, '/', 1)));

-- talk-attachments (lampiran chat)
drop policy if exists talk_attach_owner_select on storage.objects;
create policy talk_attach_owner_select on storage.objects
  for select to authenticated
  using (
    bucket_id = 'talk-attachments'
    and public.storage_room_exists(split_part(storage.objects.name, '/', 1)));
drop policy if exists talk_attach_owner_insert on storage.objects;
create policy talk_attach_owner_insert on storage.objects
  for insert to authenticated
  with check (
    bucket_id = 'talk-attachments'
    and public.storage_room_exists(split_part(storage.objects.name, '/', 1)));
drop policy if exists talk_attach_owner_delete on storage.objects;
create policy talk_attach_owner_delete on storage.objects
  for delete to authenticated
  using (
    bucket_id = 'talk-attachments'
    and public.storage_room_exists(split_part(storage.objects.name, '/', 1)));
