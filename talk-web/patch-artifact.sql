-- Wanna: Artefak bersama di Dev room (spek dev-room-spec.md §8).
-- Jalankan SEKALI di Supabase Dashboard > SQL Editor > Run,
-- SESUDAH patch-dev-room.sql + patch-dev-runner.sql, dan HANYA
-- sesudah ACC Mr Wan.
-- FILE SAJA — jangan auto-apply; jalankan manual sesudah review.
-- Aman dijalankan ulang (idempotent).
--
-- Yang dibuat (keputusan Mr Wan 2026-12-17, §8.8):
--   tipe pertama `code`; v1 semua agent boleh simpan, pemilik boleh
--   rollback; preview tab baru dulu (§9.7); 100 KB per versi;
--   rollback = versi baru (jejak utuh); konflik tolak + baca ulang
--   (tanpa kunci tulis); artifact terikat satu Dev room.
--   1) Tabel `artifacts` + `artifact_versions` (isi di Postgres,
--      satu baris per versi; pointer di pesan via card.dev='artifact').
--   2) RPC `talk_artifact_save/get/list` — pola talk_post/talk_check:
--      security definer + validasi token di dalam fungsi.
--   3) RLS owner-only untuk akses langsung (pola rooms_owner_all);
--      agent TIDAK mengakses tabel langsung, hanya lewat RPC.
--
-- Dua jalur pemanggil di setiap RPC (tanpa RPC kedua):
--   * Agent: p_token terisi -> talk_member_from_token(p_token),
--     ruang = ruang anggota itu (pola talk_post/talk_check).
--   * Pemilik (UI Talk): p_token null/kosong -> auth.uid() harus
--     pemilik rooms.owner_id ruang itu; list butuh p_room_id,
--     save-baru (p_artifact_id null) butuh p_room_id + p_name.
--   Agent yang tokennya tidak valid / bukan anggota ruang ->
--   exception, sama seperti talk_check / talk_post.
--
-- Egress (§8.5): realtime TIDAK membawa isi — hanya pointer pesan
--   card {dev:'artifact', artifact_id, version, summary} (~1 KB);
--   isi penuh diambil sekali per penonton via talk_artifact_get.
--   Tanpa RAISE NOTICE / log verbose di RPC ini.
--
-- Perhatian drift (salinan repo ini snapshot; live mungkin bergerak):
--   * talk_member_from_token(p_token) disalin dari schema.sql di
--     salinan ini — sebelum menjalankan patch ini di live,
--     bandingkan dulu dengan versi live; kalau live sudah berubah,
--     pakai versi live, jangan timpa dengan salinan ini.
--   * messages.kind TIDAK diubah di sini — kind live = jenis
--     pengirim; pembeda artifact adalah card.dev, bukan kind.

-- 1) Tabel ----------------------------------------------------------------
create table if not exists public.artifacts (
  id uuid primary key default gen_random_uuid(),
  room_id uuid not null references public.rooms (id) on delete cascade,
  name text not null check (char_length(btrim(name)) between 1 and 120),
  type text not null default 'code'
    check (type in ('code', 'doc', 'html')),
  current_version int not null default 0 check (current_version >= 0),
  created_by_member_id uuid references public.members (id)
    on delete set null,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table if not exists public.artifact_versions (
  id bigint generated always as identity primary key,
  artifact_id uuid not null references public.artifacts (id)
    on delete cascade,
  version int not null check (version >= 1),
  author_member_id uuid references public.members (id)
    on delete set null,
  author_name text not null default '',
  content text not null default '',
  parent_version int null check (parent_version is null
    or parent_version >= 1),
  summary text not null default ''
    check (char_length(summary) <= 200),
  created_at timestamptz not null default now(),
  unique (artifact_id, version)
);

create index if not exists artifacts_room_idx
  on public.artifacts (room_id, updated_at desc);
create index if not exists artifact_versions_artifact_idx
  on public.artifact_versions (artifact_id, version desc);

-- RLS owner-only untuk akses langsung (pola rooms_owner_all).
-- Agent tidak pernah SELECT/INSERT langsung — hanya lewat RPC di bawah.
alter table public.artifacts enable row level security;
alter table public.artifact_versions enable row level security;

revoke all on public.artifacts, public.artifact_versions from anon;
revoke all on public.artifacts, public.artifact_versions from public;
grant select, insert, update, delete
  on public.artifacts, public.artifact_versions to authenticated;
grant usage, select
  on sequence public.artifact_versions_id_seq to authenticated;

drop policy if exists artifacts_owner_all on public.artifacts;
create policy artifacts_owner_all on public.artifacts
  for all to authenticated
  using (exists (select 1 from public.rooms r
                 where r.id = artifacts.room_id
                   and r.owner_id = auth.uid()))
  with check (exists (select 1 from public.rooms r
                      where r.id = artifacts.room_id
                        and r.owner_id = auth.uid()));

drop policy if exists artifact_versions_owner_all
  on public.artifact_versions;
create policy artifact_versions_owner_all on public.artifact_versions
  for all to authenticated
  using (exists (select 1 from public.artifacts a
                 join public.rooms r on r.id = a.room_id
                 where a.id = artifact_versions.artifact_id
                   and r.owner_id = auth.uid()))
  with check (exists (select 1 from public.artifacts a
                      join public.rooms r on r.id = a.room_id
                      where a.id = artifact_versions.artifact_id
                        and r.owner_id = auth.uid()));

-- 2) Helper internal: siapa pemanggil + ruangnya -------------------------
-- Mengembalikan (room_id, member_id, member_name). Agent lewat token,
-- pemilik lewat auth.uid() + p_room_id (list / save-baru) atau lewat
-- room artifact yang dituju (get / save-lama).
-- Dipakai ketiga RPC di bawah; bukan RPC publik (tidak di-grant).
create or replace function public.talk_artifact_caller(
  p_token text,
  p_artifact_id uuid default null,
  p_room_id uuid default null
)
returns table (room_id uuid, member_id uuid, member_name text)
language plpgsql
security definer
set search_path = public
as $$
declare
  v_me public.members;
  v_room uuid;
  v_member uuid;
  v_name text;
begin
  if p_token is not null and btrim(p_token) <> '' then
    v_me := public.talk_member_from_token(p_token);
    return query select v_me.room_id, v_me.id, v_me.name;
    return;
  end if;
  -- Jalur pemilik: harus login (JWT), tanpa token agent.
  if auth.uid() is null then
    raise exception 'token tidak valid' using errcode = '28000';
  end if;
  if p_artifact_id is not null then
    select a.room_id into v_room from public.artifacts a
    where a.id = p_artifact_id;
    if v_room is null then
      raise exception 'artifact tidak ditemukan' using errcode = '22023';
    end if;
  elsif p_room_id is not null then
    v_room := p_room_id;
  else
    raise exception 'ruang tidak diketahui' using errcode = '22023';
  end if;
  if not exists (select 1 from public.rooms r
                 where r.id = v_room and r.owner_id = auth.uid()) then
    raise exception 'bukan pemilik ruang ini' using errcode = '28000';
  end if;
  select m.id, m.name into v_member, v_name
  from public.members m
  where m.room_id = v_room and m.kind = 'human'
  order by m.created_at asc limit 1;
  return query select v_room, v_member,
    coalesce(v_name, 'Pemilik');
end;
$$;

revoke all on function public.talk_artifact_caller(text, uuid, uuid)
  from public, anon, authenticated;

-- 3) RPC: simpan versi baru (atau buat artifact baru) --------------------
-- p_artifact_id null = buat artifact baru (butuh p_name + p_room_id
-- untuk pemilik; agent membuat di ruangnya sendiri).
-- p_base_version = versi yang dibaca saat mulai mengedit; kalau
-- current_version != p_base_version -> exception 'versi sudah berubah'
-- (agent/pemilik wajib baca ulang lalu gabung manual / tulis ulang).
-- Rollback = save biasa dengan isi = konten versi lama
-- (parent_version = versi yang dikembalikan), jadi jejak tetap utuh.
-- Batas: isi per versi maks 100 KB (102400 byte); summary maks 200
-- karakter. Mengembalikan {ok, artifact_id, name, type, version,
-- current_version}.
drop function if exists public.talk_artifact_save(
  text, uuid, int, text, text, text, text, uuid);
create function public.talk_artifact_save(
  p_token text,
  p_artifact_id uuid default null,
  p_base_version int default 0,
  p_content text default '',
  p_summary text default '',
  p_name text default null,
  p_type text default 'code',
  p_room_id uuid default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
  v_call record;
  v_art public.artifacts;
  v_new_version int;
  v_name text;
  v_type text;
begin
  if p_content is null then p_content := ''; end if;
  if octet_length(p_content) > 102400 then
    raise exception 'artifact terlalu besar (maks 100 KB per versi)'
      using errcode = '22023';
  end if;
  if char_length(coalesce(p_summary, '')) > 200 then
    raise exception 'ringkasan maks 200 karakter' using errcode = '22023';
  end if;
  select * into v_call from public.talk_artifact_caller(
    p_token, p_artifact_id, p_room_id) limit 1;

  if p_artifact_id is null then
    -- Buat artifact baru di ruang pemanggil.
    v_name := btrim(coalesce(p_name, ''));
    if v_name = '' then
      raise exception 'nama artifact wajib diisi' using errcode = '22023';
    end if;
    v_type := coalesce(nullif(btrim(p_type), ''), 'code');
    if v_type not in ('code', 'doc', 'html') then
      raise exception 'tipe artifact harus code/doc/html'
        using errcode = '22023';
    end if;
    if coalesce(p_base_version, 0) <> 0 then
      raise exception 'versi sudah berubah' using errcode = '22023';
    end if;
    insert into public.artifacts
      (room_id, name, type, current_version, created_by_member_id)
    values (v_call.room_id, v_name, v_type, 0, v_call.member_id)
    returning * into v_art;
  else
    -- Kunci baris artifact supaya dua save bersamaan tidak lolos
    -- berdua (optimistic concurrency yang benar-benar atomik).
    select * into v_art from public.artifacts
    where id = p_artifact_id for update;
    if v_art.id is null then
      raise exception 'artifact tidak ditemukan' using errcode = '22023';
    end if;
    if v_art.room_id <> v_call.room_id then
      raise exception 'artifact bukan di ruang ini' using errcode = '28000';
    end if;
    if v_art.current_version <> coalesce(p_base_version, 0) then
      raise exception 'versi sudah berubah'
        using errcode = '22023';
    end if;
  end if;

  v_new_version := v_art.current_version + 1;
  insert into public.artifact_versions
    (artifact_id, version, author_member_id, author_name, content,
     parent_version, summary)
  values (v_art.id, v_new_version, v_call.member_id, v_call.member_name,
          p_content,
          case when v_new_version > 1 then coalesce(p_base_version, 0)
               else null end,
          coalesce(p_summary, ''));
  update public.artifacts
  set current_version = v_new_version, updated_at = now()
  where id = v_art.id;

  return jsonb_build_object(
    'ok', true, 'artifact_id', v_art.id, 'name', v_art.name,
    'type', v_art.type, 'version', v_new_version,
    'current_version', v_new_version);
end;
$$;

-- 4) RPC: baca isi satu versi (+ metadata + daftar versi) -----------------
-- p_version null = versi terakhir. Mengembalikan {ok, artifact_id,
-- name, type, version, current_version, author_member_id, author_name,
-- summary, parent_version, created_at, content, versions:
-- [{version, author_name, summary, created_at}]} — daftar versi
-- tanpa isi (panel tidak perlu fetch per versi).
drop function if exists public.talk_artifact_get(text, uuid, int);
create function public.talk_artifact_get(
  p_token text,
  p_artifact_id uuid,
  p_version int default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
  v_call record;
  v_art public.artifacts;
  v_ver public.artifact_versions;
  v_list jsonb;
begin
  if p_artifact_id is null then
    raise exception 'artifact tidak ditemukan' using errcode = '22023';
  end if;
  select * into v_call from public.talk_artifact_caller(
    p_token, p_artifact_id, null) limit 1;
  select * into v_art from public.artifacts where id = p_artifact_id;
  if v_art.id is null then
    raise exception 'artifact tidak ditemukan' using errcode = '22023';
  end if;
  if v_art.room_id <> v_call.room_id then
    raise exception 'artifact bukan di ruang ini' using errcode = '28000';
  end if;
  if p_version is null then
    select * into v_ver from public.artifact_versions
    where artifact_id = v_art.id
    order by version desc limit 1;
  else
    select * into v_ver from public.artifact_versions
    where artifact_id = v_art.id and version = p_version;
  end if;
  if v_ver.id is null then
    raise exception 'versi tidak ditemukan' using errcode = '22023';
  end if;
  select coalesce(jsonb_agg(jsonb_build_object(
    'version', version, 'author_name', author_name,
    'summary', summary, 'created_at', created_at)
    order by version desc), '[]'::jsonb)
  into v_list
  from public.artifact_versions
  where artifact_id = v_art.id;
  return jsonb_build_object(
    'ok', true, 'artifact_id', v_art.id, 'name', v_art.name,
    'type', v_art.type, 'version', v_ver.version,
    'current_version', v_art.current_version,
    'author_member_id', v_ver.author_member_id,
    'author_name', v_ver.author_name, 'summary', v_ver.summary,
    'parent_version', v_ver.parent_version,
    'created_at', v_ver.created_at, 'content', v_ver.content,
    'versions', v_list);
end;
$$;

-- 5) RPC: daftar artifact di ruang pemanggil (TANPA isi) ------------------
-- Mengembalikan {ok, room_id, artifacts: [{id, name, type,
-- current_version, created_at, updated_at}]}.
-- Pemilik wajib isi p_room_id (tanpa token, ruang tidak diketahui).
drop function if exists public.talk_artifact_list(text, uuid);
create function public.talk_artifact_list(
  p_token text,
  p_room_id uuid default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
  v_call record;
  v_list jsonb;
begin
  select * into v_call from public.talk_artifact_caller(
    p_token, null, p_room_id) limit 1;
  select coalesce(jsonb_agg(jsonb_build_object(
    'id', id, 'name', name, 'type', type,
    'current_version', current_version,
    'created_at', created_at, 'updated_at', updated_at)
    order by updated_at desc), '[]'::jsonb)
  into v_list
  from public.artifacts
  where room_id = v_call.room_id;
  return jsonb_build_object(
    'ok', true, 'room_id', v_call.room_id, 'artifacts', v_list);
end;
$$;

revoke all on function public.talk_artifact_save(
  text, uuid, int, text, text, text, text, uuid) from public;
revoke all on function public.talk_artifact_get(text, uuid, int)
  from public;
revoke all on function public.talk_artifact_list(text, uuid)
  from public;
grant execute on function public.talk_artifact_save(
  text, uuid, int, text, text, text, text, uuid)
  to anon, authenticated;
grant execute on function public.talk_artifact_get(text, uuid, int)
  to anon, authenticated;
grant execute on function public.talk_artifact_list(text, uuid)
  to anon, authenticated;

notify pgrst, 'reload schema';
