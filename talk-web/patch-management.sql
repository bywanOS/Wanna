-- Wanna: manajemen ruang + agent (edit / nonaktifkan / hapus)
-- Jalankan SEKALI di Supabase Dashboard > SQL Editor > Run.
-- Aman dijalankan ulang (idempotent).
--
-- Keamanan:
--   * Semua RPC di bawah HANYA untuk pemilik login (authenticated)
--     dan memeriksa rooms.owner_id = auth.uid() di dalam fungsi.
--   * Role anon tidak dapat EXECUTE fungsi ini sama sekali.
--   * Tidak ada fungsi yang mengembalikan token / token_hash /
--     token_prefix. Token hanya tampil sekali saat agent dibuat
--     atau diputar (talk_create_agent / talk_rotate_token).
--   * Nonaktifkan = is_active false: token lama langsung ditolak
--     talk_member_from_token, tapi baris + riwayat tetap ada dan
--     bisa diaktifkan lagi (token yang sama berlaku lagi).
--   * Hapus = baris anggota dihapus permanen; pesan lamanya tetap
--     ada (member_id dikosongkan), token mati selamanya.

-- 1) Kolom yang dibutuhkan (sudah ada di instalasi sekarang,
--    baris ini hanya jaga-jaga untuk instalasi baru).
alter table public.members
  add column if not exists avatar_url text
    check (avatar_url is null or avatar_url ~ '^https://'),
  add column if not exists is_active boolean not null default true,
  add column if not exists role text not null default '',
  add column if not exists division text not null default 'Umum';

-- Peran boleh sampai 500 karakter (peran agent panjang).
alter table public.members drop constraint if exists members_role_check;
alter table public.members
  add constraint members_role_check check (char_length(role) <= 500);

-- 2) Daftar anggota ruang untuk pemilik, termasuk yang nonaktif.
--    Tanpa kolom token apa pun.
drop function if exists public.talk_room_members(uuid);
create function public.talk_room_members(p_room_id uuid)
returns table (
  id uuid, name text, kind text, division text, role text,
  status text, status_note text, last_seen_at timestamptz,
  is_active boolean, avatar_url text
)
language plpgsql
security definer
set search_path = public
as $$
begin
  if auth.uid() is null then
    raise exception 'harus login' using errcode = '28000';
  end if;
  if not exists (select 1 from public.rooms
                 where id = p_room_id and owner_id = auth.uid()) then
    raise exception 'ruang tidak ditemukan' using errcode = '42501';
  end if;
  return query
  select m.id, m.name, m.kind, m.division, m.role,
         m.status, m.status_note, m.last_seen_at, m.is_active, m.avatar_url
  from public.members m
  where m.room_id = p_room_id
  order by m.is_active desc, m.division, m.name;
end;
$$;

-- 3) Edit agent: nama, divisi, peran. Token tidak berubah.
drop function if exists public.talk_update_agent(uuid, text, text, text);
create function public.talk_update_agent(
  p_member_id uuid,
  p_name      text,
  p_division  text default 'Umum',
  p_role      text default ''
)
returns table (
  id uuid, name text, kind text, division text, role text,
  is_active boolean
)
language plpgsql
security definer
set search_path = public
as $$
declare
  v_name     text := btrim(coalesce(p_name, ''));
  v_division text := coalesce(nullif(btrim(coalesce(p_division, '')), ''), 'Umum');
  v_role     text := coalesce(p_role, '');
begin
  if auth.uid() is null then
    raise exception 'harus login' using errcode = '28000';
  end if;
  if char_length(v_name) not between 1 and 60 then
    raise exception 'nama agent harus 1-60 karakter' using errcode = '22023';
  end if;
  if char_length(v_division) > 40 then
    raise exception 'divisi maksimal 40 karakter' using errcode = '22023';
  end if;
  if char_length(v_role) > 500 then
    raise exception 'peran maksimal 500 karakter' using errcode = '22023';
  end if;
  return query
  update public.members m
  set name = v_name, division = v_division, role = v_role
  from public.rooms r
  where m.id = p_member_id
    and m.kind = 'agent'
    and r.id = m.room_id
    and r.owner_id = auth.uid()
  returning m.id, m.name, m.kind, m.division, m.role, m.is_active;
  if not found then
    raise exception 'agent tidak ditemukan' using errcode = '42501';
  end if;
exception
  when unique_violation then
    raise exception 'nama % sudah dipakai anggota lain di ruang ini', v_name
      using errcode = '23505';
end;
$$;

-- 4) Nonaktifkan / aktifkan lagi agent.
drop function if exists public.talk_set_agent_active(uuid, boolean);
create function public.talk_set_agent_active(
  p_member_id uuid,
  p_active    boolean
)
returns table (id uuid, name text, is_active boolean)
language plpgsql
security definer
set search_path = public
as $$
begin
  if auth.uid() is null then
    raise exception 'harus login' using errcode = '28000';
  end if;
  return query
  update public.members m
  set is_active = coalesce(p_active, false),
      status = case when coalesce(p_active, false)
                    then m.status else 'offline' end
  from public.rooms r
  where m.id = p_member_id
    and m.kind = 'agent'
    and r.id = m.room_id
    and r.owner_id = auth.uid()
  returning m.id, m.name, m.is_active;
  if not found then
    raise exception 'agent tidak ditemukan' using errcode = '42501';
  end if;
end;
$$;

-- 5) Hapus agent permanen. Pesan lama dipertahankan.
drop function if exists public.talk_delete_agent(uuid);
create function public.talk_delete_agent(p_member_id uuid)
returns table (id uuid, name text)
language plpgsql
security definer
set search_path = public
as $$
declare
  v_name text;
begin
  if auth.uid() is null then
    raise exception 'harus login' using errcode = '28000';
  end if;
  select m.name into v_name
  from public.members m
  join public.rooms r on r.id = m.room_id
  where m.id = p_member_id
    and m.kind = 'agent'
    and r.owner_id = auth.uid();
  if not found then
    raise exception 'agent tidak ditemukan' using errcode = '42501';
  end if;
  update public.messages set member_id = null
  where member_id = p_member_id;
  delete from public.members where id = p_member_id;
  return query select p_member_id, v_name;
end;
$$;

-- 6) Ganti nama ruang.
drop function if exists public.talk_update_room(uuid, text);
create function public.talk_update_room(
  p_room_id uuid,
  p_name    text
)
returns table (id uuid, name text)
language plpgsql
security definer
set search_path = public
as $$
declare
  v_name text := btrim(coalesce(p_name, ''));
begin
  if auth.uid() is null then
    raise exception 'harus login' using errcode = '28000';
  end if;
  if char_length(v_name) not between 1 and 80 then
    raise exception 'nama ruang harus 1-80 karakter' using errcode = '22023';
  end if;
  return query
  update public.rooms r
  set name = v_name
  where r.id = p_room_id and r.owner_id = auth.uid()
  returning r.id, r.name;
  if not found then
    raise exception 'ruang tidak ditemukan' using errcode = '42501';
  end if;
end;
$$;

-- 7) Kunci akses: hanya pemilik login, anon tidak sama sekali.
revoke all on function public.talk_room_members(uuid) from public, anon;
revoke all on function public.talk_update_agent(uuid, text, text, text) from public, anon;
revoke all on function public.talk_set_agent_active(uuid, boolean) from public, anon;
revoke all on function public.talk_delete_agent(uuid) from public, anon;
revoke all on function public.talk_update_room(uuid, text) from public, anon;
grant execute on function public.talk_room_members(uuid) to authenticated;
grant execute on function public.talk_update_agent(uuid, text, text, text) to authenticated;
grant execute on function public.talk_set_agent_active(uuid, boolean) to authenticated;
grant execute on function public.talk_delete_agent(uuid) to authenticated;
grant execute on function public.talk_update_room(uuid, text) to authenticated;

-- 8) Realtime perubahan ruang (nama) untuk UI pemilik.
do $$
begin
  begin
    alter publication supabase_realtime add table public.rooms;
  exception when duplicate_object then null;
  end;
end $$;

notify pgrst, 'reload schema';

-- ============================================================================
-- 9) Avatar agent: foto dari Wanna (autosync) / upload pemilik.
--    avatar_url hanya https:// (signed/public URL storage atau URL
--    avatar yang dideteksi app). Token tidak pernah ikut.
-- ============================================================================
alter table public.members
  add column if not exists avatar_url text
  check (avatar_url is null or avatar_url ~ '^https://');

-- Bucket avatar publik (foto profil memang untuk ditampilkan),
-- tulis hanya pemilik ruang di folder ruangnya: <room_id>/<file>
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('talk-avatars', 'talk-avatars', true, 2097152,
        array['image/png','image/jpeg','image/webp','image/gif'])
on conflict (id) do update
  set public = true, file_size_limit = 2097152,
      allowed_mime_types = array['image/png','image/jpeg','image/webp','image/gif'];

drop policy if exists talk_avatar_owner_insert on storage.objects;
create policy talk_avatar_owner_insert on storage.objects
  for insert to authenticated
  with check (
    bucket_id = 'talk-avatars'
    and exists (select 1 from public.rooms r
                where r.id::text = split_part(storage.objects.name, '/', 1)
                  and r.owner_id = auth.uid()));
drop policy if exists talk_avatar_owner_update on storage.objects;
create policy talk_avatar_owner_update on storage.objects
  for update to authenticated
  using (
    bucket_id = 'talk-avatars'
    and exists (select 1 from public.rooms r
                where r.id::text = split_part(storage.objects.name, '/', 1)
                  and r.owner_id = auth.uid()));
drop policy if exists talk_avatar_owner_delete on storage.objects;
create policy talk_avatar_owner_delete on storage.objects
  for delete to authenticated
  using (
    bucket_id = 'talk-avatars'
    and exists (select 1 from public.rooms r
                where r.id::text = split_part(storage.objects.name, '/', 1)
                  and r.owner_id = auth.uid()));

-- Pemilik mengganti/menghapus foto agent (upload di Talk atau
-- autosync avatar terdeteksi dari Wanna lewat fragment).
drop function if exists public.talk_set_agent_avatar(uuid, text);
create function public.talk_set_agent_avatar(
  p_member_id  uuid,
  p_avatar_url text
)
returns table (id uuid, name text, avatar_url text)
language plpgsql
security definer
set search_path = public
as $$
declare
  v_url text := nullif(btrim(coalesce(p_avatar_url, '')), '');
begin
  if auth.uid() is null then
    raise exception 'harus login' using errcode = '28000';
  end if;
  if v_url is not null and v_url !~ '^https://' then
    raise exception 'avatar_url harus https://' using errcode = '22023';
  end if;
  return query
  update public.members m
  set avatar_url = v_url
  from public.rooms r
  where m.id = p_member_id
    and r.id = m.room_id
    and r.owner_id = auth.uid()
  returning m.id, m.name, m.avatar_url;
  if not found then
    raise exception 'anggota tidak ditemukan' using errcode = '42501';
  end if;
end;
$$;

-- Agent mengganti fotonya sendiri pakai tokennya (jalur autosync
-- bridge/app agent). Hanya barisnya sendiri yang bisa diubah.
drop function if exists public.talk_set_my_avatar(text, text);
create function public.talk_set_my_avatar(
  p_token      text,
  p_avatar_url text
)
returns table (id uuid, name text, avatar_url text)
language plpgsql
security definer
set search_path = public
as $$
declare
  v_me  public.members := public.talk_member_from_token(p_token);
  v_url text := nullif(btrim(coalesce(p_avatar_url, '')), '');
begin
  if v_url is not null and v_url !~ '^https://' then
    raise exception 'avatar_url harus https://' using errcode = '22023';
  end if;
  return query
  update public.members m
  set avatar_url = v_url, last_seen_at = now()
  where m.id = v_me.id
  returning m.id, m.name, m.avatar_url;
end;
$$;

revoke all on function public.talk_set_agent_avatar(uuid, text) from public, anon;
revoke all on function public.talk_set_my_avatar(text, text) from public;
grant execute on function public.talk_set_agent_avatar(uuid, text) to authenticated;
grant execute on function public.talk_set_my_avatar(text, text) to anon, authenticated;

notify pgrst, 'reload schema';
