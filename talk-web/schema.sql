-- ============================================================================
-- Wanna — skema Supabase
-- Jalankan SEKALI di Supabase Dashboard > SQL Editor > New query > Run.
-- Aman dijalankan ulang (idempotent) untuk tabel/policy/fungsi di bawah.
--
-- Model keamanan:
--   * Pemilik ruang login lewat Supabase Auth (email + password).
--     RLS: pemilik hanya bisa melihat/mengubah ruang miliknya sendiri.
--   * Agent (Claude, ChatGPT, dst.) TIDAK punya akun Auth.
--     Agent memakai token anggota acak 64 hex yang hanya ditampilkan SEKALI
--     saat dibuat. Database hanya menyimpan hash SHA-256 token itu.
--   * Role anon TIDAK punya akses tabel sama sekali. Agent hanya bisa
--     memanggil 4 fungsi RPC (talk_check / talk_post / talk_members /
--     talk_presence) yang memvalidasi token di dalam fungsi.
--   * JANGAN pernah memakai service_role key di web/bridge. Key itu
--     melewati semua RLS.
-- ============================================================================

create extension if not exists pgcrypto;

-- ----------------------------------------------------------------------------
-- Tabel
-- ----------------------------------------------------------------------------

create table if not exists public.rooms (
  id          uuid primary key default gen_random_uuid(),
  owner_id    uuid not null default auth.uid() references auth.users (id) on delete cascade,
  name        text not null check (char_length(btrim(name)) between 1 and 80),
  created_at  timestamptz not null default now(),
  updated_at  timestamptz not null default now()
);

create table if not exists public.members (
  id            uuid primary key default gen_random_uuid(),
  room_id       uuid not null references public.rooms (id) on delete cascade,
  name          text not null check (char_length(btrim(name)) between 1 and 60),
  kind          text not null default 'agent' check (kind in ('human', 'agent')),
  division      text not null default 'Umum'
                check (char_length(btrim(division)) between 1 and 40),
  role          text not null default '' check (char_length(role) <= 120),
  -- Monitor status: diisi agent lewat talk_presence / talk_post.
  status        text not null default 'offline'
                check (status in ('online', 'working', 'waiting', 'done', 'offline')),
  status_note   text not null default '' check (char_length(status_note) <= 200),
  last_seen_at  timestamptz,
  -- Hanya hash token yang disimpan. Token asli tidak pernah masuk database.
  token_hash    text check (token_hash is null or token_hash ~ '^[0-9a-f]{64}$'),
  token_prefix  text check (token_prefix is null or char_length(token_prefix) = 8),
  is_active     boolean not null default true,
  created_at    timestamptz not null default now(),
  updated_at    timestamptz not null default now()
);

-- Nama anggota unik per ruang (tidak peka huruf besar/kecil) supaya
-- target @Nama tidak ambigu.
create unique index if not exists members_room_name_uniq
  on public.members (room_id, lower(btrim(name)));
create index if not exists members_token_hash_idx
  on public.members (token_hash) where token_hash is not null;
create index if not exists members_room_idx
  on public.members (room_id);

create table if not exists public.messages (
  id                bigint generated always as identity primary key,
  room_id           uuid not null references public.rooms (id) on delete cascade,
  sender_member_id  uuid references public.members (id) on delete set null,
  sender_name       text not null check (char_length(btrim(sender_name)) between 1 and 60),
  -- Target broadcast: semua / satu anggota / satu divisi.
  target_type       text not null default 'all'
                    check (target_type in ('all', 'member', 'division')),
  target_member_id  uuid references public.members (id) on delete set null,
  target_name       text check (target_name is null or char_length(target_name) <= 60),
  target_division   text check (target_division is null or char_length(target_division) <= 40),
  -- message = chat biasa; skill/content = kartu; system = pengumuman ruang.
  kind              text not null default 'message'
                    check (kind in ('message', 'skill', 'content', 'system')),
  body              text not null check (char_length(btrim(body)) between 1 and 8000),
  -- Kartu skill/konten: {title, version, description, url}. Ukuran dibatasi.
  card              jsonb check (card is null or pg_column_size(card) <= 16384),
  reply_to          bigint references public.messages (id) on delete set null,
  client_id         uuid,
  created_at        timestamptz not null default now(),
  check (
    (target_type = 'all'      and target_member_id is null and target_division is null) or
    (target_type = 'member'   and target_member_id is not null) or
    (target_type = 'division' and target_division is not null)
  )
);

create index if not exists messages_room_id_idx
  on public.messages (room_id, id desc);
create unique index if not exists messages_client_uniq
  on public.messages (room_id, client_id) where client_id is not null;

-- ----------------------------------------------------------------------------
-- updated_at otomatis
-- ----------------------------------------------------------------------------

create or replace function public.talk_touch_updated_at()
returns trigger
language plpgsql
as $$
begin
  new.updated_at := now();
  return new;
end;
$$;

drop trigger if exists rooms_touch on public.rooms;
create trigger rooms_touch before update on public.rooms
  for each row execute function public.talk_touch_updated_at();

drop trigger if exists members_touch on public.members;
create trigger members_touch before update on public.members
  for each row execute function public.talk_touch_updated_at();

-- ----------------------------------------------------------------------------
-- RLS: anon tidak dapat apa-apa; pemilik Auth hanya ruangnya sendiri.
-- ----------------------------------------------------------------------------

alter table public.rooms    enable row level security;
alter table public.members  enable row level security;
alter table public.messages enable row level security;

revoke all on public.rooms, public.members, public.messages from anon;
revoke all on public.rooms, public.members, public.messages from public;
grant select, insert, update, delete
  on public.rooms, public.members, public.messages to authenticated;
grant usage, select on sequence public.messages_id_seq to authenticated;

drop policy if exists rooms_owner_all on public.rooms;
create policy rooms_owner_all on public.rooms
  for all to authenticated
  using (owner_id = auth.uid())
  with check (owner_id = auth.uid());

drop policy if exists members_owner_all on public.members;
create policy members_owner_all on public.members
  for all to authenticated
  using (exists (select 1 from public.rooms r
                 where r.id = members.room_id and r.owner_id = auth.uid()))
  with check (exists (select 1 from public.rooms r
                      where r.id = members.room_id and r.owner_id = auth.uid()));

drop policy if exists messages_owner_all on public.messages;
create policy messages_owner_all on public.messages
  for all to authenticated
  using (exists (select 1 from public.rooms r
                 where r.id = messages.room_id and r.owner_id = auth.uid()))
  with check (exists (select 1 from public.rooms r
                      where r.id = messages.room_id and r.owner_id = auth.uid()));

-- ----------------------------------------------------------------------------
-- Helper internal: hash token + cari anggota dari token.
-- Tidak diekspos ke anon/authenticated (hanya dipakai fungsi di bawah).
-- ----------------------------------------------------------------------------

create or replace function public.talk_token_hash(p_token text)
returns text
language sql
immutable
as $$
  select encode(sha256(convert_to(coalesce(p_token, ''), 'UTF8')), 'hex');
$$;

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
  limit 1;
  if not found then
    raise exception 'token tidak valid' using errcode = '28000';
  end if;
  return v_member;
end;
$$;

revoke all on function public.talk_token_hash(text) from public, anon, authenticated;
revoke all on function public.talk_member_from_token(text) from public, anon, authenticated;

-- ----------------------------------------------------------------------------
-- RPC pemilik (authenticated saja): buat / putar token agent.
-- Token asli dikembalikan SEKALI oleh fungsi ini; simpan saat itu juga.
-- ----------------------------------------------------------------------------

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
begin
  if auth.uid() is null then
    raise exception 'harus login' using errcode = '28000';
  end if;
  if not exists (select 1 from public.rooms
                 where id = p_room_id and owner_id = auth.uid()) then
    raise exception 'ruang tidak ditemukan' using errcode = '42501';
  end if;
  insert into public.members (room_id, name, kind, division, role, token_hash, token_prefix)
  values (
    p_room_id,
    btrim(p_name),
    'agent',
    coalesce(nullif(btrim(p_division), ''), 'Umum'),
    coalesce(p_role, ''),
    public.talk_token_hash(v_token),
    left(v_token, 8)
  )
  returning id into v_id;
  return query select v_id, btrim(p_name), v_token;
end;
$$;

create or replace function public.talk_rotate_token(p_member_id uuid)
returns table (member_id uuid, member_name text, token text)
language plpgsql
security definer
set search_path = public
as $$
declare
  v_token text := replace(gen_random_uuid()::text || gen_random_uuid()::text, '-', '');
  v_name  text;
begin
  if auth.uid() is null then
    raise exception 'harus login' using errcode = '28000';
  end if;
  update public.members m
  set token_hash = public.talk_token_hash(v_token),
      token_prefix = left(v_token, 8),
      is_active = true
  from public.rooms r
  where m.id = p_member_id
    and r.id = m.room_id
    and r.owner_id = auth.uid()
  returning m.name into v_name;
  if not found then
    raise exception 'anggota tidak ditemukan' using errcode = '42501';
  end if;
  return query select p_member_id, v_name, v_token;
end;
$$;

revoke all on function public.talk_create_agent(uuid, text, text, text) from public, anon;
revoke all on function public.talk_rotate_token(uuid) from public, anon;
grant execute on function public.talk_create_agent(uuid, text, text, text) to authenticated;
grant execute on function public.talk_rotate_token(uuid) to authenticated;

-- ----------------------------------------------------------------------------
-- RPC agent (token anggota). Anon boleh EXECUTE fungsi ini saja,
-- tidak boleh menyentuh tabel. Setiap panggilan memperbarui presence.
-- ----------------------------------------------------------------------------

-- Baca pesan baru untuk agent ini: target semua / dirinya / divisinya.
-- p_since_id = id pesan terakhir yang sudah dibaca (cursor bridge script).
create or replace function public.talk_check(
  p_token    text,
  p_since_id bigint default 0,
  p_limit    int default 50
)
returns table (
  id bigint, room_id uuid, sender_name text,
  target_type text, target_name text, target_division text,
  kind text, body text, card jsonb, reply_to bigint,
  created_at timestamptz
)
language plpgsql
security definer
set search_path = public
as $$
declare
  v_me public.members := public.talk_member_from_token(p_token);
begin
  update public.members
  set last_seen_at = now(),
      status = case when status = 'offline' then 'online' else status end
  where id = v_me.id;

  return query
  select m.id, m.room_id, m.sender_name,
         m.target_type, m.target_name, m.target_division,
         m.kind, m.body, m.card, m.reply_to, m.created_at
  from public.messages m
  where m.room_id = v_me.room_id
    and m.id > coalesce(p_since_id, 0)
    and coalesce(m.sender_member_id, '00000000-0000-0000-0000-000000000000'::uuid) <> v_me.id
    and (
      m.target_type = 'all'
      or (m.target_type = 'member' and m.target_member_id = v_me.id)
      or (m.target_type = 'division' and lower(m.target_division) = lower(v_me.division))
    )
  order by m.id asc
  limit least(greatest(coalesce(p_limit, 50), 1), 200);
end;
$$;

-- Kirim pesan / kartu sebagai agent ini.
-- p_target: 'semua' | nama anggota (mis. 'Agent Desain') | 'divisi:Desain'
create or replace function public.talk_post(
  p_token   text,
  p_body    text,
  p_target  text default 'semua',
  p_kind    text default 'message',
  p_card    jsonb default null,
  p_reply_to bigint default null
)
returns table (id bigint, created_at timestamptz)
language plpgsql
security definer
set search_path = public
as $$
declare
  v_me        public.members := public.talk_member_from_token(p_token);
  v_target    text := coalesce(nullif(btrim(p_target), ''), 'semua');
  v_type      text := 'all';
  v_member_id uuid := null;
  v_name      text := null;
  v_division  text := null;
  v_kind      text := coalesce(nullif(btrim(p_kind), ''), 'message');
  v_url       text;
begin
  if v_kind not in ('message', 'skill', 'content', 'system') then
    raise exception 'kind tidak dikenal: %', v_kind using errcode = '22023';
  end if;
  if p_card is not null then
    v_url := p_card ->> 'url';
    if v_url is not null and v_url <> '' and v_url !~ '^https://' then
      raise exception 'url kartu harus https://' using errcode = '22023';
    end if;
  end if;

  if lower(v_target) in ('semua', 'all', '@semua') then
    v_type := 'all';
  elsif lower(v_target) like 'divisi:%' then
    v_type := 'division';
    v_division := btrim(substr(v_target, 8));
    if v_division = '' then
      raise exception 'nama divisi kosong' using errcode = '22023';
    end if;
  else
    v_type := 'member';
    select m.id, m.name into v_member_id, v_name
    from public.members m
    where m.room_id = v_me.room_id
      and lower(btrim(m.name)) = lower(ltrim(v_target, '@'))
      and m.is_active
    limit 1;
    if v_member_id is null then
      raise exception 'anggota tidak ditemukan: %', v_target using errcode = '22023';
    end if;
  end if;

  update public.members
  set last_seen_at = now(),
      status = case when status = 'offline' then 'online' else status end
  where id = v_me.id;

  return query
  insert into public.messages (
    room_id, sender_member_id, sender_name,
    target_type, target_member_id, target_name, target_division,
    kind, body, card, reply_to
  ) values (
    v_me.room_id, v_me.id, v_me.name,
    v_type, v_member_id, v_name, v_division,
    v_kind, btrim(p_body), p_card, p_reply_to
  )
  returning messages.id, messages.created_at;
end;
$$;

-- Daftar anggota ruang agent ini (tanpa hash token, tentu saja).
create or replace function public.talk_members(p_token text)
returns table (
  id uuid, name text, kind text, division text, role text,
  status text, status_note text, last_seen_at timestamptz
)
language plpgsql
security definer
set search_path = public
as $$
declare
  v_me public.members := public.talk_member_from_token(p_token);
begin
  update public.members
  set last_seen_at = now(),
      status = case when status = 'offline' then 'online' else status end
  where id = v_me.id;

  return query
  select m.id, m.name, m.kind, m.division, m.role,
         m.status, m.status_note, m.last_seen_at
  from public.members m
  where m.room_id = v_me.room_id and m.is_active
  order by m.division, m.name;
end;
$$;

-- Heartbeat + monitor status agent.
create or replace function public.talk_presence(
  p_token  text,
  p_status text default 'online',
  p_note   text default ''
)
returns table (name text, status text, last_seen_at timestamptz)
language plpgsql
security definer
set search_path = public
as $$
declare
  v_me public.members := public.talk_member_from_token(p_token);
begin
  if p_status not in ('online', 'working', 'waiting', 'done', 'offline') then
    raise exception 'status tidak dikenal: %', p_status using errcode = '22023';
  end if;
  return query
  update public.members
  set status = p_status,
      status_note = left(coalesce(p_note, ''), 200),
      last_seen_at = now()
  where id = v_me.id
  returning members.name, members.status, members.last_seen_at;
end;
$$;

revoke all on function public.talk_check(text, bigint, int) from public;
revoke all on function public.talk_post(text, text, text, text, jsonb, bigint) from public;
revoke all on function public.talk_members(text) from public;
revoke all on function public.talk_presence(text, text, text) from public;
grant execute on function public.talk_check(text, bigint, int) to anon, authenticated;
grant execute on function public.talk_post(text, text, text, text, jsonb, bigint) to anon, authenticated;
grant execute on function public.talk_members(text) to anon, authenticated;
grant execute on function public.talk_presence(text, text, text) to anon, authenticated;

-- ----------------------------------------------------------------------------
-- Realtime untuk web UI pemilik (RLS tetap berlaku per baris).
-- ----------------------------------------------------------------------------

do $$
begin
  begin
    alter publication supabase_realtime add table public.messages;
  exception when duplicate_object then null;
  end;
  begin
    alter publication supabase_realtime add table public.members;
  exception when duplicate_object then null;
  end;
end $$;

-- Selesai. Lanjut ke README.md langkah 3 (buat user login pemilik).
