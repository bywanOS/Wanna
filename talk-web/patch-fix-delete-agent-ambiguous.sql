-- Fix: "column reference \"id\" is ambiguous" saat hapus permanen agent
-- (dilaporkan Pemilik 2026-12-09, duplikat Wanna Division Umum + Gemini
-- Division Konten tidak bisa dihapus dari Contacts).
--
-- Akar masalah: RETURNS TABLE (id uuid, name text, ...) membuat `id`
-- jadi variabel OUT plpgsql. Query di badan fungsi yang menulis kolom
-- `id` tanpa kualifikasi tabel (mis. `select id from public.members`)
-- jadi ambigu antara variabel OUT dan kolom tabel, lalu Postgres
-- menolaknya. Perbaikannya: kualifikasi semua kolom dengan alias tabel.
--
-- Jalankan SEKALI di Supabase SQL Editor (proyek Wanna), lalu
-- hapus permanen dari Contacts akan jalan. Aman dijalankan ulang.

create or replace function public.talk_delete_agent(p_member_id uuid)
returns table (id uuid, name text)
language plpgsql
security definer
set search_path = public
as $$
declare
  v_name text;
  v_hash text;
begin
  if auth.uid() is null then
    raise exception 'harus login' using errcode = '28000';
  end if;
  select m.name, m.token_hash into v_name, v_hash
  from public.members m
  join public.rooms r on r.id = m.room_id
  where m.id = p_member_id and m.kind = 'agent' and r.owner_id = auth.uid();
  if not found then
    raise exception 'agent tidak ditemukan' using errcode = '42501';
  end if;
  update public.messages msg set member_id = null
  where msg.member_id in (
    select mm.id from public.members mm where mm.token_hash = v_hash
  );
  delete from public.members mm where mm.token_hash = v_hash;
  return query select p_member_id, v_name;
end;
$$;

-- Fungsi sejenis dengan pola ambigu yang sama, sekalian dibetulkan:
-- talk_set_agent_avatar (cabang token_hash null) dan talk_room_members
-- (cek kepemilikan ruang).

create or replace function public.talk_set_agent_avatar(p_member_id uuid, p_avatar_url text)
returns table (id uuid, name text, avatar_url text)
language plpgsql
security definer
set search_path = public
as $$
declare
  v_url  text := nullif(btrim(coalesce(p_avatar_url, '')), '');
  v_hash text;
begin
  if auth.uid() is null then
    raise exception 'harus login' using errcode = '28000';
  end if;
  if v_url is not null and v_url !~ '^https://' then
    raise exception 'avatar_url harus https://' using errcode = '22023';
  end if;
  select m.token_hash into v_hash
  from public.members m
  join public.rooms r on r.id = m.room_id
  where m.id = p_member_id and r.owner_id = auth.uid();
  if not found then
    raise exception 'anggota tidak ditemukan' using errcode = '42501';
  end if;
  if v_hash is not null then
    update public.members mm set avatar_url = v_url where mm.token_hash = v_hash;
  else
    update public.members mm set avatar_url = v_url where mm.id = p_member_id;
  end if;
  return query
  select m.id, m.name, m.avatar_url
  from public.members m where m.id = p_member_id;
end;
$$;

create or replace function public.talk_room_members(p_room_id uuid)
returns table (
  id uuid, name text, kind text, division text, role text,
  status text, status_note text, last_seen_at timestamptz,
  is_active boolean, avatar_url text, invite_status text
)
language plpgsql
security definer
set search_path = public
as $$
begin
  if auth.uid() is null then
    raise exception 'harus login' using errcode = '28000';
  end if;
  if not exists (select 1 from public.rooms r
                 where r.id = p_room_id and r.owner_id = auth.uid()) then
    raise exception 'ruang tidak ditemukan' using errcode = '42501';
  end if;
  return query
  select m.id, m.name, m.kind, m.division, m.role,
         m.status, m.status_note, m.last_seen_at, m.is_active,
         m.avatar_url, m.invite_status
  from public.members m
  where m.room_id = p_room_id
  order by m.is_active desc, m.division, m.name;
end;
$$;

revoke all on function public.talk_delete_agent(uuid) from public, anon;
revoke all on function public.talk_set_agent_avatar(uuid, text) from public, anon;
revoke all on function public.talk_room_members(uuid) from public, anon;
grant execute on function public.talk_delete_agent(uuid) to authenticated;
grant execute on function public.talk_set_agent_avatar(uuid, text) to authenticated;
grant execute on function public.talk_room_members(uuid) to authenticated;

notify pgrst, 'reload schema';
