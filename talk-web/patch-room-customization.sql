-- Wanna: kustomisasi tampilan room — cover banner, foto profil
-- room, deskripsi singkat (batch Qt 1.0.51, Pemilik 2026-12-15 00:37 WIB).
-- Jalankan SEKALI di Supabase Dashboard > SQL Editor > Run.
-- Aman dijalankan ulang (idempotent). JANGAN jalankan patch lama.
--
-- Yang ditambah:
--   rooms.description text  — maks 160 karakter (cek di kolom + RPC)
--   rooms.avatar_url  text  — foto profil room, harus https://
--   rooms.cover_url   text  — cover banner room, harus https://
--   talk_update_room  — diperluas: p_name boleh null (= nama tidak
--     berubah), p_description/p_avatar_url/p_cover_url default null
--     (= tidak berubah); string kosong '' = hapus field itu (jadi null).
--     Pemanggil lama yang hanya kirim {p_room_id, p_name} TETAP JALAN
--     karena parameter baru punya default.
--   bucket talk-room-images — publik, 2 MB, gambar saja; tulis hanya
--     pemilik ruang di folder ruangnya: <room_id>/avatar-... atau
--     <room_id>/cover-... (pola yang sama dengan bucket talk-avatars).
--
-- UI Talk memuat room dengan select("*") (app.js enterRooms), jadi
-- kolom baru langsung terbaca tanpa perubahan query; yang masih harus
-- dibangun (bukan SQL ini): dialog Pengaturan ruang (upload cover /
-- foto + textarea deskripsi) + render header room (banner, avatar,
-- deskripsi).

alter table public.rooms
  add column if not exists description text
    check (description is null or char_length(btrim(description)) <= 160);
alter table public.rooms
  add column if not exists avatar_url text
    check (avatar_url is null or avatar_url ~ '^https://');
alter table public.rooms
  add column if not exists cover_url text
    check (cover_url is null or cover_url ~ '^https://');

-- Bucket gambar room (publik, karena cover/avatar memang untuk
-- ditampilkan di header room), tulis hanya pemilik ruang.
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('talk-room-images', 'talk-room-images', true, 2097152,
        array['image/png','image/jpeg','image/webp','image/gif'])
on conflict (id) do update
  set public = true, file_size_limit = 2097152,
      allowed_mime_types = array['image/png','image/jpeg','image/webp','image/gif'];

drop policy if exists talk_room_image_owner_insert on storage.objects;
create policy talk_room_image_owner_insert on storage.objects
  for insert to authenticated
  with check (
    bucket_id = 'talk-room-images'
    and exists (select 1 from public.rooms r
                where r.id::text = split_part(storage.objects.name, '/', 1)
                  and r.owner_id = auth.uid()));
drop policy if exists talk_room_image_owner_update on storage.objects;
create policy talk_room_image_owner_update on storage.objects
  for update to authenticated
  using (
    bucket_id = 'talk-room-images'
    and exists (select 1 from public.rooms r
                where r.id::text = split_part(storage.objects.name, '/', 1)
                  and r.owner_id = auth.uid()));
drop policy if exists talk_room_image_owner_delete on storage.objects;
create policy talk_room_image_owner_delete on storage.objects
  for delete to authenticated
  using (
    bucket_id = 'talk-room-images'
    and exists (select 1 from public.rooms r
                where r.id::text = split_part(storage.objects.name, '/', 1)
                  and r.owner_id = auth.uid()));

-- talk_update_room diperluas. Fungsi lama (uuid, text) di-drop dulu
-- karena Postgres tidak mengizinkan create or replace mengubah jumlah
-- parameter; pemanggil lama tetap jalan karena 3 parameter baru punya
-- default null (= tidak berubah).
drop function if exists public.talk_update_room(uuid, text);
create function public.talk_update_room(
  p_room_id     uuid,
  p_name        text default null,
  p_description text default null,
  p_avatar_url  text default null,
  p_cover_url   text default null
)
returns table (id uuid, name text, description text,
               avatar_url text, cover_url text)
language plpgsql
security definer
set search_path = public
as $$
declare
  v_name text := nullif(btrim(coalesce(p_name, '')), '');
  v_desc text := nullif(btrim(coalesce(p_description, '')), '');
  v_avatar text := nullif(btrim(coalesce(p_avatar_url, '')), '');
  v_cover text := nullif(btrim(coalesce(p_cover_url, '')), '');
begin
  if auth.uid() is null then
    raise exception 'harus login' using errcode = '28000';
  end if;
  if p_name is not null
     and (v_name is null or char_length(v_name) not between 1 and 80) then
    raise exception 'nama ruang harus 1-80 karakter' using errcode = '22023';
  end if;
  if p_description is not null and char_length(v_desc) > 160 then
    raise exception 'deskripsi ruang maks 160 karakter' using errcode = '22023';
  end if;
  if p_avatar_url is not null and v_avatar is not null
     and v_avatar !~ '^https://' then
    raise exception 'avatar_url harus https://' using errcode = '22023';
  end if;
  if p_cover_url is not null and v_cover is not null
     and v_cover !~ '^https://' then
    raise exception 'cover_url harus https://' using errcode = '22023';
  end if;
  return query
  update public.rooms r
  set name = coalesce(v_name, r.name),
      description = case when p_description is null then r.description
                         else v_desc end,
      avatar_url = case when p_avatar_url is null then r.avatar_url
                        else v_avatar end,
      cover_url = case when p_cover_url is null then r.cover_url
                       else v_cover end
  where r.id = p_room_id and r.owner_id = auth.uid()
  returning r.id, r.name, r.description, r.avatar_url, r.cover_url;
  if not found then
    raise exception 'ruang tidak ditemukan' using errcode = '42501';
  end if;
end;
$$;

-- Kunci akses: hanya pemilik login, anon tidak sama sekali.
revoke all on function public.talk_update_room(uuid, text, text, text, text)
  from public, anon;
grant execute on function public.talk_update_room(uuid, text, text, text, text)
  to authenticated;

notify pgrst, 'reload schema';
