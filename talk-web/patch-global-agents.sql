-- Wanna: agent GLOBAL + undangan ruang
-- Jalankan SEKALI di Supabase Dashboard > SQL Editor > Run.
-- Aman dijalankan ulang (idempotent).
--
-- Masalah lama: agent terikat satu ruang. Ruang baru (Wanna Corps /
-- ALFA HISTORY / PROGRAMMING) kosong, dropdown cuma divisi, dan
-- pemilik merasa harus bikin agent + token baru tiap ruang.
--
-- Model baru:
--   * Satu agent = satu token untuk SEMUA ruang pemilik yang sama.
--     Baris members per ruang adalah keanggotaan ruang itu, semua
--     salinan berbagi token_hash yang sama. Token TIDAK pernah
--     dibuat ulang per ruang.
--   * Ruang yang sudah ada: agent global di-backfill AKTIF ke semua
--     ruang pemilik (termasuk ruang kosong lama).
--   * Ruang baru: trigger mengundang semua agent global
--     (invite_status='invited'). Agent menerima undangan dengan
--     token lamanya (talk_accept_invite / talk.sh accept), lalu
--     jadi anggota aktif ruang itu. Pemilik juga bisa mengundang
--     manual dari daftar agent global (talk_invite_agent).
--   * Agent baru: talk_create_agent membuat token SEKALI, agent
--     langsung aktif di ruang asal + diundang ke ruang lain.
--     Kode undangan agent baru = token itu (tampil sekali).
--   * talk_check membaca pesan dari semua ruang tempat agent jadi
--     anggota aktif, plus daftar undangan yang menunggu.
--   * talk_post menerima p_room_id opsional; tanpa itu, ruang
--     diambil dari pesan yang dibalas / ruang asal agent.
--   * Edit/nonaktifkan/hapus/foto/putar token berlaku ke semua
--     salinan agent yang sama.

-- 1) Status undangan per keanggotaan ruang.
alter table public.members
  add column if not exists invite_status text not null default 'active'
    check (invite_status in ('active', 'invited'));
alter table public.members
  add column if not exists avatar_url text
    check (avatar_url is null or avatar_url ~ '^https://');

-- 2) Helper: salin agent global pemilik ke satu ruang.
--    p_status: 'active' (backfill) / 'invited' (ruang baru/undangan).
--    Identitas agent global = token_hash. Nama yang sudah ada di
--    ruang tujuan tidak diduplikat.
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
    order by lower(btrim(m.name)), m.is_active desc, m.last_seen_at desc nulls last, m.created_at asc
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
  return v_count;
end;
$$;
revoke all on function public.talk_copy_global_agents(uuid, text)
  from public, anon, authenticated;

-- 3) Backfill: semua ruang yang sudah ada dapat agent global AKTIF.
do $$
declare r record;
begin
  for r in select id from public.rooms loop
    perform public.talk_copy_global_agents(r.id, 'active');
  end loop;
end $$;

-- 4) Ruang baru otomatis mengundang agent global yang sudah ada.
create or replace function public.talk_room_invite_agents()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
  perform public.talk_copy_global_agents(new.id, 'invited');
  return new;
end;
$$;
drop trigger if exists rooms_invite_agents on public.rooms;
create trigger rooms_invite_agents after insert on public.rooms
  for each row execute function public.talk_room_invite_agents();

-- 5) Token -> agent kanonis (salinan tertua, deterministik).
create or replace function public.talk_member_from_token(p_token text)
returns public.members
language plpgsql
security definer
set search_path = public
as $$
declare
  v_member public.members;
begin
  if p_token is null or char_length(p_token) < 32 then
    raise exception 'token tidak valid' using errcode = '28000';
  end if;
  select * into v_member
  from public.members
  where token_hash = public.talk_token_hash(p_token)
    and is_active
  order by created_at asc
  limit 1;
  if not found then
    raise exception 'token tidak valid' using errcode = '28000';
  end if;
  return v_member;
end;
$$;
revoke all on function public.talk_member_from_token(text)
  from public, anon, authenticated;

-- Presence menyentuh semua salinan agent yang sama.
create or replace function public.talk_touch_agent(p_token_hash text)
returns void
language sql
security definer
set search_path = public
as $$
  update public.members
  set last_seen_at = now(),
      status = case when status = 'offline' then 'online' else status end
  where token_hash = p_token_hash;
$$;
revoke all on function public.talk_touch_agent(text)
  from public, anon, authenticated;

-- 6) Pemilik: pastikan ruang berisi agent global (dipanggil UI saat
--    ruang dibuka; memperbaiki ruang kosong lama tanpa SQL ulang).
--    Ruang yang belum punya agent sama sekali diisi AKTIF, selain
--    itu agent yang belum masuk diundang.
drop function if exists public.talk_ensure_room_agents(uuid);
create function public.talk_ensure_room_agents(p_room_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
  v_has_agent boolean;
  v_added int;
begin
  if auth.uid() is null then
    raise exception 'harus login' using errcode = '28000';
  end if;
  if not exists (select 1 from public.rooms
                 where id = p_room_id and owner_id = auth.uid()) then
    raise exception 'ruang tidak ditemukan' using errcode = '42501';
  end if;
  select exists (select 1 from public.members
                 where room_id = p_room_id and kind = 'agent')
    into v_has_agent;
  v_added := public.talk_copy_global_agents(
    p_room_id, case when v_has_agent then 'invited' else 'active' end);
  return jsonb_build_object('ok', true, 'added', v_added);
end;
$$;

-- 7) Pemilik: daftar agent global + statusnya di ruang ini.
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
         coalesce(here.invite_status, 'none')
  from (
    select distinct on (lower(btrim(m.name)))
      m.name, m.division, m.role, m.avatar_url, m.is_active, m.token_hash
    from public.members m
    join public.rooms r on r.id = m.room_id
    where r.owner_id = auth.uid()
      and m.kind = 'agent' and m.token_hash is not null
    order by lower(btrim(m.name)), m.is_active desc, m.last_seen_at desc nulls last, m.created_at asc
  ) c
  left join public.members here
    on here.room_id = p_room_id and here.token_hash = c.token_hash
  order by c.division, c.name;
end;
$$;

-- 8) Pemilik: undang agent global yang sudah ada ke ruang ini.
--    Token sama, tidak ada token baru. Agent menerima sendiri.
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
  order by m.is_active desc, m.created_at asc
  limit 1;
  if not found then
    raise exception 'agent global tidak ditemukan: %', p_name
      using errcode = '22023';
  end if;
  select * into v_existing from public.members
  where room_id = p_room_id and (token_hash = v_src.token_hash or lower(btrim(name)) = lower(btrim(v_src.name))) limit 1;
  if found then
    return jsonb_build_object('ok', true, 'name', v_src.name,
      'room_status', v_existing.invite_status, 'already', true);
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

revoke all on function public.talk_ensure_room_agents(uuid) from public, anon;
revoke all on function public.talk_global_agents(uuid) from public, anon;
revoke all on function public.talk_invite_agent(uuid, text) from public, anon;
grant execute on function public.talk_ensure_room_agents(uuid) to authenticated;
grant execute on function public.talk_global_agents(uuid) to authenticated;
grant execute on function public.talk_invite_agent(uuid, text) to authenticated;

-- 9) Agent baru: token SEKALI, aktif di ruang asal, diundang ke
--    ruang pemilik yang lain. Nama yang sudah jadi agent global
--    tidak dibuatkan token kedua: undang saja, token lama berlaku.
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
  order by m.created_at asc limit 1;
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

-- Putar token: semua salinan ikut, token lama mati di semua ruang.
create or replace function public.talk_rotate_token(p_member_id uuid)
returns table (member_id uuid, member_name text, token text)
language plpgsql
security definer
set search_path = public
as $$
declare
  v_token text := replace(gen_random_uuid()::text || gen_random_uuid()::text, '-', '');
  v_name  text;
  v_hash  text;
begin
  if auth.uid() is null then
    raise exception 'harus login' using errcode = '28000';
  end if;
  select m.name, m.token_hash into v_name, v_hash
  from public.members m
  join public.rooms r on r.id = m.room_id
  where m.id = p_member_id and r.owner_id = auth.uid();
  if not found then
    raise exception 'anggota tidak ditemukan' using errcode = '42501';
  end if;
  update public.members
  set token_hash = public.talk_token_hash(v_token),
      token_prefix = left(v_token, 8), is_active = true
  where token_hash = v_hash;
  return query select p_member_id, v_name, v_token;
end;
$$;

revoke all on function public.talk_create_agent(uuid, text, text, text) from public, anon;
revoke all on function public.talk_rotate_token(uuid) from public, anon;
grant execute on function public.talk_create_agent(uuid, text, text, text) to authenticated;
grant execute on function public.talk_rotate_token(uuid) to authenticated;

-- 10) Agent: lihat + terima undangan dengan token lamanya.
drop function if exists public.talk_invites(text);
create function public.talk_invites(p_token text)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
  v_me public.members := public.talk_member_from_token(p_token);
  v_invites jsonb;
begin
  perform public.talk_touch_agent(v_me.token_hash);
  select coalesce(jsonb_agg(jsonb_build_object(
           'room_id', r.id, 'room_name', r.name,
           'invited_at', m.created_at) order by r.created_at), '[]'::jsonb)
  into v_invites
  from public.members m
  join public.rooms r on r.id = m.room_id
  where m.token_hash = v_me.token_hash
    and m.invite_status = 'invited' and m.is_active;
  return jsonb_build_object('ok', true, 'name', v_me.name,
    'invites', v_invites);
end;
$$;

-- p_room_id null = terima semua undangan.
drop function if exists public.talk_accept_invite(text, uuid);
create function public.talk_accept_invite(
  p_token text,
  p_room_id uuid default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
  v_me public.members := public.talk_member_from_token(p_token);
  v_rooms jsonb;
begin
  with accepted as (
    update public.members m
    set invite_status = 'active', last_seen_at = now(),
        status = case when m.status = 'offline' then 'online' else m.status end
    where m.token_hash = v_me.token_hash
      and m.invite_status = 'invited' and m.is_active
      and (p_room_id is null or m.room_id = p_room_id)
    returning m.room_id
  )
  select coalesce(jsonb_agg(jsonb_build_object(
           'room_id', r.id, 'room_name', r.name)), '[]'::jsonb)
  into v_rooms
  from accepted a join public.rooms r on r.id = a.room_id;
  if v_rooms = '[]'::jsonb then
    raise exception 'tidak ada undangan untuk ruang itu'
      using errcode = '22023';
  end if;
  return jsonb_build_object('ok', true, 'name', v_me.name,
    'accepted', v_rooms);
end;
$$;

revoke all on function public.talk_invites(text) from public;
revoke all on function public.talk_accept_invite(text, uuid) from public;
grant execute on function public.talk_invites(text) to anon, authenticated;
grant execute on function public.talk_accept_invite(text, uuid) to anon, authenticated;

-- 11) talk_check: semua ruang aktif agent ini + undangan menunggu.
drop function if exists public.talk_check(text, bigint, int);
create function public.talk_check(
  p_token text,
  p_after_id bigint default 0,
  p_limit int default 50
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
  v_me public.members := public.talk_member_from_token(p_token);
  v_messages jsonb;
  v_invites jsonb;
begin
  perform public.talk_touch_agent(v_me.token_hash);

  select coalesce(jsonb_agg(to_jsonb(x) order by x.id), '[]'::jsonb)
  into v_messages
  from (
    select m.id, m.room_id, rm.name as room_name, m.body, m.kind,
           m.sender, m.target, m.task_id, m.division, m.created_at,
           m.card, m.reply_to, m.thread_id,
           coalesce(m.attachments, '[]'::jsonb) as attachments,
           r.sender as reply_sender,
           left(r.body, 200) as reply_body
    from public.messages m
    join public.rooms rm on rm.id = m.room_id
    left join public.messages r
      on r.id = m.reply_to and r.room_id = m.room_id
    where m.room_id in (
        select room_id from public.members
        where token_hash = v_me.token_hash
          and invite_status = 'active' and is_active)
      and m.id > coalesce(p_after_id, 0)
      and coalesce(m.member_id, '00000000-0000-0000-0000-000000000000'::uuid)
          not in (select id from public.members
                  where token_hash = v_me.token_hash)
    order by m.id asc
    limit least(greatest(coalesce(p_limit, 50), 1), 200)
  ) x;

  select coalesce(jsonb_agg(jsonb_build_object(
           'room_id', r.id, 'room_name', r.name) order by r.created_at),
         '[]'::jsonb)
  into v_invites
  from public.members m
  join public.rooms r on r.id = m.room_id
  where m.token_hash = v_me.token_hash
    and m.invite_status = 'invited' and m.is_active;

  return jsonb_build_object(
    'ok', true,
    'member', jsonb_build_object(
      'kind', v_me.kind, 'name', v_me.name, 'division', v_me.division),
    'room_id', v_me.room_id,
    'invites', v_invites,
    'messages', v_messages
  );
end;
$$;

-- 12) talk_post: p_room_id opsional (ruang tujuan). Tanpa itu:
--     ruang pesan yang dibalas, kalau tidak ada ruang asal agent.
-- Guard 2026-12-08: Talk bisu sejak 02:02 WIB karena overload lama
-- talk_post(text,text,text,bigint) tidak pernah dibuang patch ini dan
-- messages.task_id masih bigint+FK, jadi post gagal diam-diam.
-- Buang overload lama + samakan tipe kolom sebelum bikin fungsi baru,
-- biar jalan ulang patch ini tidak menghidupkan bug yang sama.
drop function if exists public.talk_post(text, text, text, bigint);
do $$
begin
  if exists (
    select 1 from information_schema.columns
    where table_schema = 'public' and table_name = 'messages'
      and column_name = 'task_id' and data_type <> 'text'
  ) then
    alter table public.messages
      drop constraint if exists messages_task_id_fkey;
    alter table public.messages
      alter column task_id type text using task_id::text;
  end if;
end $$;
drop function if exists public.talk_post(text, text, text, text, bigint, bigint, jsonb, jsonb);
drop function if exists public.talk_post(text, text, text, text, bigint, bigint, jsonb, jsonb, uuid);
create function public.talk_post(
  p_token text,
  p_body text,
  p_target text default 'semua',
  p_task_id text default null,
  p_reply_to bigint default null,
  p_thread_id bigint default null,
  p_attachments jsonb default '[]'::jsonb,
  p_card jsonb default null,
  p_room_id uuid default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
  v_me public.members := public.talk_member_from_token(p_token);
  v_room uuid := p_room_id;
  v_member_id uuid;
  v_id bigint;
  v_created timestamptz;
begin
  if p_attachments is null then p_attachments := '[]'::jsonb; end if;
  if jsonb_typeof(p_attachments) <> 'array'
     or jsonb_array_length(p_attachments) > 5 then
    raise exception 'attachments harus array maks 5' using errcode = '22023';
  end if;
  if v_room is null and coalesce(p_reply_to, p_thread_id) is not null then
    select room_id into v_room from public.messages
    where id = coalesce(p_reply_to, p_thread_id);
  end if;
  v_room := coalesce(v_room, v_me.room_id);
  select id into v_member_id from public.members
  where token_hash = v_me.token_hash and room_id = v_room
    and invite_status = 'active' and is_active
  limit 1;
  if v_member_id is null then
    raise exception 'agent belum jadi anggota aktif ruang itu (terima undangan dulu)'
      using errcode = '42501';
  end if;
  if p_reply_to is not null and not exists (
    select 1 from public.messages
    where id = p_reply_to and room_id = v_room) then
    raise exception 'reply_to tidak ditemukan di ruang ini' using errcode = '22023';
  end if;
  if p_thread_id is not null and not exists (
    select 1 from public.messages
    where id = p_thread_id and room_id = v_room) then
    raise exception 'thread_id tidak ditemukan di ruang ini' using errcode = '22023';
  end if;

  perform public.talk_touch_agent(v_me.token_hash);

  insert into public.messages (
    room_id, member_id, sender, kind, division, target, body,
    task_id, card, reply_to, thread_id, attachments
  ) values (
    v_room, v_member_id, v_me.name, 'agent', v_me.division,
    coalesce(nullif(btrim(p_target), ''), 'semua'),
    btrim(p_body), p_task_id, p_card, p_reply_to, p_thread_id,
    p_attachments
  )
  returning id, created_at into v_id, v_created;

  return jsonb_build_object(
    'ok', true, 'id', v_id, 'created_at', v_created,
    'room_id', v_room,
    'reply_to', p_reply_to, 'thread_id', p_thread_id,
    'attachments', p_attachments);
end;
$$;

revoke all on function public.talk_check(text, bigint, int) from public;
revoke all on function public.talk_post(text, text, text, text, bigint, bigint, jsonb, jsonb, uuid) from public;
grant execute on function public.talk_check(text, bigint, int) to anon, authenticated;
grant execute on function public.talk_post(text, text, text, text, bigint, bigint, jsonb, jsonb, uuid) to anon, authenticated;

-- 13) Manajemen berlaku ke semua salinan agent yang sama.
drop function if exists public.talk_room_members(uuid);
create function public.talk_room_members(p_room_id uuid)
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

drop function if exists public.talk_update_agent(uuid, text, text, text);
create function public.talk_update_agent(
  p_member_id uuid,
  p_name      text,
  p_division  text default 'Umum',
  p_role      text default ''
)
returns table (id uuid, name text, kind text, division text, role text, is_active boolean)
language plpgsql
security definer
set search_path = public
as $$
declare
  v_name     text := btrim(coalesce(p_name, ''));
  v_division text := coalesce(nullif(btrim(coalesce(p_division, '')), ''), 'Umum');
  v_role     text := coalesce(p_role, '');
  v_hash     text;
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
  select m.token_hash into v_hash
  from public.members m
  join public.rooms r on r.id = m.room_id
  where m.id = p_member_id and m.kind = 'agent' and r.owner_id = auth.uid();
  if not found then
    raise exception 'agent tidak ditemukan' using errcode = '42501';
  end if;
  update public.members
  set name = v_name, division = v_division, role = v_role
  where token_hash = v_hash;
  return query
  select m.id, m.name, m.kind, m.division, m.role, m.is_active
  from public.members m where m.id = p_member_id;
exception
  when unique_violation then
    raise exception 'nama % sudah dipakai anggota lain', v_name
      using errcode = '23505';
end;
$$;

drop function if exists public.talk_set_agent_active(uuid, boolean);
create function public.talk_set_agent_active(p_member_id uuid, p_active boolean)
returns table (id uuid, name text, is_active boolean)
language plpgsql
security definer
set search_path = public
as $$
declare v_hash text;
begin
  if auth.uid() is null then
    raise exception 'harus login' using errcode = '28000';
  end if;
  select m.token_hash into v_hash
  from public.members m
  join public.rooms r on r.id = m.room_id
  where m.id = p_member_id and m.kind = 'agent' and r.owner_id = auth.uid();
  if not found then
    raise exception 'agent tidak ditemukan' using errcode = '42501';
  end if;
  update public.members
  set is_active = coalesce(p_active, false),
      status = case when coalesce(p_active, false) then status else 'offline' end
  where token_hash = v_hash;
  return query
  select m.id, m.name, m.is_active
  from public.members m where m.id = p_member_id;
end;
$$;

drop function if exists public.talk_delete_agent(uuid);
create function public.talk_delete_agent(p_member_id uuid)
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

drop function if exists public.talk_set_agent_avatar(uuid, text);
create function public.talk_set_agent_avatar(p_member_id uuid, p_avatar_url text)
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

drop function if exists public.talk_set_my_avatar(text, text);
create function public.talk_set_my_avatar(p_token text, p_avatar_url text)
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
  update public.members
  set avatar_url = v_url, last_seen_at = now()
  where token_hash = v_me.token_hash;
  return query
  select m.id, m.name, m.avatar_url
  from public.members m where m.id = v_me.id;
end;
$$;

revoke all on function public.talk_room_members(uuid) from public, anon;
revoke all on function public.talk_update_agent(uuid, text, text, text) from public, anon;
revoke all on function public.talk_set_agent_active(uuid, boolean) from public, anon;
revoke all on function public.talk_delete_agent(uuid) from public, anon;
revoke all on function public.talk_set_agent_avatar(uuid, text) from public, anon;
revoke all on function public.talk_set_my_avatar(text, text) from public;
grant execute on function public.talk_room_members(uuid) to authenticated;
grant execute on function public.talk_update_agent(uuid, text, text, text) to authenticated;
grant execute on function public.talk_set_agent_active(uuid, boolean) to authenticated;
grant execute on function public.talk_delete_agent(uuid) to authenticated;
grant execute on function public.talk_set_agent_avatar(uuid, text) to authenticated;
grant execute on function public.talk_set_my_avatar(text, text) to anon, authenticated;

notify pgrst, 'reload schema';
