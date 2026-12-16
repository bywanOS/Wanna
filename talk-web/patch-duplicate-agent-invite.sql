-- Wanna: duplikat agent nonaktif tidak memblokir undangan.
-- Jalankan SEKALI di Supabase Dashboard > SQL Editor > Run,
-- sesudah ACC Pemilik. Aman dijalankan ulang (idempotent).
-- Prasyarat: patch-global-agents.sql + patch-kick-member.sql jalan.
--
-- Bug 2026-12-08: di PROGRAMMING ada baris "Wanna" Divisi Umum,
-- is_active=false, offline, last_seen_at null (token beda, tidak
-- pernah dipakai). Wanna asli [Desain] online di ruang lain.
-- Nama unik per ruang (members_room_name_uniq) + talk_invite_agent
-- lama menganggap baris nama sama = sudah anggota (already=true)
-- walau tokennya beda, jadi Wanna asli tidak pernah bisa diundang
-- dan UI diam saja. talk_ensure_room_agents juga terblokir nama.
--
-- Perbaikan:
--   * Kanonis per nama = aktif dulu, terakhir terlihat, tertua.
--   * Undang: baris nama sama token beda + NONAKTIF diganti
--     identitasnya jadi agent kanonis (baris yang sama dipakai
--     ulang, riwayat pesan aman), status 'invited'. Duplikat yang
--     masih AKTIF tidak ditimpa: error jelas, hapus/ganti nama dulu.
--   * talk_global_agents melaporkan room_status
--     'duplicate_inactive' / 'duplicate_active' supaya UI jujur.
--   * talk_ensure_room_agents (copy) mengganti duplikat nonaktif
--     dengan undangan kanonis; tombstone kicked token sama tetap
--     tidak dihidupkan.
--   * talk_create_agent memilih kanonis yang sama (bukan tertua).

-- 1) Salin agent global: ganti duplikat nonaktif, hormati kicked.
create or replace function public.talk_copy_global_agents(
  p_room_id uuid,
  p_status  text default 'invited'
)
returns int
language plpgsql
security definer
set search_path = public
as $$
declare
  v_owner uuid;
  v_count int;
  v_replaced int;
begin
  select owner_id into v_owner from public.rooms where id = p_room_id;
  if v_owner is null then return 0; end if;
  with canonical as (
    select distinct on (lower(btrim(m.name)))
      m.name, m.division, m.role, m.token_hash, m.token_prefix,
      m.avatar_url, m.is_active, m.status, m.status_note, m.last_seen_at
    from public.members m
    join public.rooms r on r.id = m.room_id
    where r.owner_id = v_owner
      and m.kind = 'agent'
      and m.token_hash is not null
      and m.room_id <> p_room_id
    order by lower(btrim(m.name)), m.is_active desc,
             m.last_seen_at desc nulls last, m.created_at asc
  ), replaced as (
    update public.members x
    set division = c.division, role = c.role,
        token_hash = c.token_hash, token_prefix = c.token_prefix,
        avatar_url = c.avatar_url, is_active = c.is_active,
        invite_status = p_status, status = c.status,
        status_note = c.status_note, last_seen_at = c.last_seen_at
    from canonical c
    where x.room_id = p_room_id and x.kind = 'agent'
      and lower(btrim(x.name)) = lower(btrim(c.name))
      and x.token_hash is distinct from c.token_hash
      and not x.is_active
      and c.is_active
    returning 1
  )
  select count(*) into v_replaced from replaced;
  with canonical as (
    select distinct on (lower(btrim(m.name)))
      m.name, m.division, m.role, m.token_hash, m.token_prefix,
      m.avatar_url, m.is_active, m.status, m.status_note, m.last_seen_at
    from public.members m
    join public.rooms r on r.id = m.room_id
    where r.owner_id = v_owner
      and m.kind = 'agent'
      and m.token_hash is not null
      and m.room_id <> p_room_id
    order by lower(btrim(m.name)), m.is_active desc,
             m.last_seen_at desc nulls last, m.created_at asc
  ), inserted as (
    insert into public.members (
      room_id, name, kind, division, role, token_hash, token_prefix,
      avatar_url, is_active, invite_status, status, status_note, last_seen_at)
    select p_room_id, c.name, 'agent', c.division, c.role,
           c.token_hash, c.token_prefix, c.avatar_url, c.is_active,
           p_status, c.status, c.status_note, c.last_seen_at
    from canonical c
    where not exists (
      select 1 from public.members x
      where x.room_id = p_room_id
        and lower(btrim(x.name)) = lower(btrim(c.name)))
    on conflict do nothing
    returning 1
  )
  select count(*) into v_count from inserted;
  return v_count + v_replaced;
end;
$$;
revoke all on function public.talk_copy_global_agents(uuid, text)
  from public, anon, authenticated;

-- 2) Daftar agent global + status jujur soal duplikat nama.
drop function if exists public.talk_global_agents(uuid);
create function public.talk_global_agents(p_room_id uuid)
returns table (
  name text, division text, role text, avatar_url text,
  is_active boolean, room_status text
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
  select c.name, c.division, c.role, c.avatar_url, c.is_active,
         case
           when here_token.id is not null then here_token.invite_status
           when here_name.id is not null and not here_name.is_active
             then 'duplicate_inactive'
           when here_name.id is not null then 'duplicate_active'
           else 'none'
         end
  from (
    select distinct on (lower(btrim(m.name)))
      m.name, m.division, m.role, m.avatar_url, m.is_active, m.token_hash
    from public.members m
    join public.rooms r on r.id = m.room_id
    where r.owner_id = auth.uid()
      and m.kind = 'agent' and m.token_hash is not null
    order by lower(btrim(m.name)), m.is_active desc,
             m.last_seen_at desc nulls last, m.created_at asc
  ) c
  left join public.members here_token
    on here_token.room_id = p_room_id
   and here_token.token_hash = c.token_hash
  left join public.members here_name
    on here_name.room_id = p_room_id
   and lower(btrim(here_name.name)) = lower(btrim(c.name))
  order by c.division, c.name;
end;
$$;

-- 3) Undang: ganti duplikat nonaktif, tolak duplikat aktif jelas.
drop function if exists public.talk_invite_agent(uuid, text);
create function public.talk_invite_agent(p_room_id uuid, p_name text)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
  v_src public.members;
  v_existing public.members;
begin
  if auth.uid() is null then
    raise exception 'harus login' using errcode = '28000';
  end if;
  if not exists (select 1 from public.rooms
                 where id = p_room_id and owner_id = auth.uid()) then
    raise exception 'ruang tidak ditemukan' using errcode = '42501';
  end if;
  select m.* into v_src
  from public.members m
  join public.rooms r on r.id = m.room_id
  where r.owner_id = auth.uid() and m.kind = 'agent'
    and m.token_hash is not null
    and lower(btrim(m.name)) = lower(btrim(p_name))
  order by m.is_active desc, m.last_seen_at desc nulls last,
           m.created_at asc
  limit 1;
  if not found then
    raise exception 'agent global tidak ditemukan: %', p_name
      using errcode = '22023';
  end if;
  select * into v_existing from public.members
  where room_id = p_room_id and token_hash = v_src.token_hash
  limit 1;
  if found then
    if v_existing.invite_status = 'kicked' then
      update public.members
      set invite_status = 'invited'
      where id = v_existing.id;
      return jsonb_build_object('ok', true, 'name', v_src.name,
        'room_status', 'invited', 'already', false);
    end if;
    return jsonb_build_object('ok', true, 'name', v_src.name,
      'room_status', v_existing.invite_status, 'already', true);
  end if;
  select * into v_existing from public.members
  where room_id = p_room_id
    and lower(btrim(name)) = lower(btrim(v_src.name))
  limit 1;
  if found then
    if v_existing.is_active or not v_src.is_active then
      raise exception
        'nama % sudah dipakai agent lain yang masih aktif di ruang ini; hapus permanen atau ganti nama duplikatnya dulu',
        v_src.name using errcode = '23505';
    end if;
    update public.members
    set division = v_src.division, role = v_src.role,
        token_hash = v_src.token_hash,
        token_prefix = v_src.token_prefix,
        avatar_url = v_src.avatar_url, is_active = v_src.is_active,
        invite_status = 'invited', status = v_src.status,
        status_note = v_src.status_note,
        last_seen_at = v_src.last_seen_at
    where id = v_existing.id;
    return jsonb_build_object('ok', true, 'name', v_src.name,
      'room_status', 'invited', 'already', false,
      'replaced_duplicate', true);
  end if;
  insert into public.members (
    room_id, name, kind, division, role, token_hash, token_prefix,
    avatar_url, is_active, invite_status, status, status_note, last_seen_at)
  values (p_room_id, v_src.name, 'agent', v_src.division, v_src.role,
    v_src.token_hash, v_src.token_prefix, v_src.avatar_url,
    v_src.is_active, 'invited', v_src.status, v_src.status_note,
    v_src.last_seen_at)
  on conflict do nothing;
  return jsonb_build_object('ok', true, 'name', v_src.name,
    'room_status', 'invited', 'already', false);
end;
$$;

revoke all on function public.talk_global_agents(uuid) from public, anon;
revoke all on function public.talk_invite_agent(uuid, text) from public, anon;
grant execute on function public.talk_global_agents(uuid) to authenticated;
grant execute on function public.talk_invite_agent(uuid, text) to authenticated;

notify pgrst, 'reload schema';

-- 4) Buat agent nama sama: pilih kanonis aktif, bukan duplikat tertua.
create or replace function public.talk_create_agent(
  p_room_id  uuid,
  p_name     text,
  p_division text default 'Umum',
  p_role     text default ''
)
returns table (member_id uuid, member_name text, token text)
language plpgsql
security definer
set search_path = public
as $$
declare
  v_token text := replace(gen_random_uuid()::text || gen_random_uuid()::text, '-', '');
  v_id    uuid;
  v_hash  text;
begin
  if auth.uid() is null then
    raise exception 'harus login' using errcode = '28000';
  end if;
  if not exists (select 1 from public.rooms
                 where id = p_room_id and owner_id = auth.uid()) then
    raise exception 'ruang tidak ditemukan' using errcode = '42501';
  end if;
  select m.token_hash into v_hash
  from public.members m
  join public.rooms r on r.id = m.room_id
  where r.owner_id = auth.uid() and m.kind = 'agent'
    and m.token_hash is not null
    and lower(btrim(m.name)) = lower(btrim(p_name))
  order by m.is_active desc, m.last_seen_at desc nulls last,
           m.created_at asc limit 1;
  if v_hash is not null then
    -- Sudah agent global: undang ke ruang ini, token lama, token
    -- kosong menandakan tidak ada token baru untuk ditampilkan.
    perform public.talk_invite_agent(p_room_id, p_name);
    select id into v_id from public.members
    where room_id = p_room_id and token_hash = v_hash limit 1;
    return query select v_id, btrim(p_name), ''::text;
    return;
  end if;
  insert into public.members (
    room_id, name, kind, division, role, token_hash, token_prefix, invite_status)
  values (
    p_room_id, btrim(p_name), 'agent',
    coalesce(nullif(btrim(p_division), ''), 'Umum'),
    coalesce(p_role, ''),
    public.talk_token_hash(v_token), left(v_token, 8), 'active')
  returning id into v_id;
  -- Undang ke semua ruang lain milik pemilik yang sama.
  insert into public.members (
    room_id, name, kind, division, role, token_hash, token_prefix, invite_status)
  select r.id, btrim(p_name), 'agent',
         coalesce(nullif(btrim(p_division), ''), 'Umum'),
         coalesce(p_role, ''),
         public.talk_token_hash(v_token), left(v_token, 8), 'invited'
  from public.rooms r
  where r.owner_id = auth.uid() and r.id <> p_room_id
    and not exists (select 1 from public.members x
                    where x.room_id = r.id
                      and lower(btrim(x.name)) = lower(btrim(p_name)));
  return query select v_id, btrim(p_name), v_token;
end;
$$;
revoke all on function public.talk_create_agent(uuid, text, text, text) from public, anon;
grant execute on function public.talk_create_agent(uuid, text, text, text) to authenticated;

notify pgrst, 'reload schema';
