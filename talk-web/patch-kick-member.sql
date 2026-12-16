-- Wanna: kick agent dari SATU ruang (bukan Nonaktifkan global).
-- Jalankan SEKALI di Supabase Dashboard > SQL Editor > Run.
-- Aman dijalankan ulang (idempotent).
-- Prasyarat: patch-global-agents.sql sudah jalan.
--
-- Kenapa bukan DELETE baris: talk_ensure_room_agents() dipanggil UI
-- tiap ruang dibuka dan menyalin agent global yang belum ada di
-- ruang itu sebagai 'invited'. Baris yang dihapus = agent diundang
-- ulang otomatis dan bisa accept lagi. Jadi kick = invite_status
-- 'kicked' (tombstone): baris tetap ada, agent tidak bisa baca/post
-- di ruang itu (talk_check/talk_post hanya menerima 'active'),
-- tidak diundang ulang otomatis, dan ruang lain tidak terpengaruh
-- (token tetap hidup). Pemilik bisa mengundang lagi manual lewat
-- talk_invite_agent (diperbarui di patch ini: 'kicked' -> 'invited').
--
-- Keamanan: RPC hanya pemilik login (authenticated) yang memiliki
-- ruangnya; anon tidak dapat EXECUTE. Manusia/pemilik tidak bisa
-- di-kick. Tidak ada token yang dikembalikan.

-- 1) Status baru 'kicked'.
alter table public.members
  drop constraint if exists members_invite_status_check;
alter table public.members
  add constraint members_invite_status_check
  check (invite_status in ('active', 'invited', 'kicked'));

-- 2) Kick agent dari satu ruang.
drop function if exists public.talk_kick_member(uuid, uuid);
create function public.talk_kick_member(
  p_room_id   uuid,
  p_member_id uuid
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
  v_name      text;
  v_kind      text;
  v_room_name text;
begin
  if auth.uid() is null then
    raise exception 'harus login' using errcode = '28000';
  end if;
  select r.name into v_room_name
  from public.rooms r
  where r.id = p_room_id and r.owner_id = auth.uid();
  if not found then
    raise exception 'ruang tidak ditemukan' using errcode = '42501';
  end if;
  select m.name, m.kind into v_name, v_kind
  from public.members m
  where m.id = p_member_id and m.room_id = p_room_id;
  if not found then
    raise exception 'anggota tidak ditemukan di ruang ini'
      using errcode = '42501';
  end if;
  if v_kind <> 'agent' then
    raise exception 'pemilik/manusia tidak bisa dikeluarkan dari ruang'
      using errcode = '42501';
  end if;
  update public.members
  set invite_status = 'kicked', status = 'offline'
  where id = p_member_id and room_id = p_room_id;
  return jsonb_build_object(
    'ok', true, 'name', v_name,
    'room_id', p_room_id, 'room_name', v_room_name,
    'member_id', p_member_id, 'room_status', 'kicked');
end;
$$;

-- 3) Undang lagi agent yang pernah di-kick: 'kicked' -> 'invited'.
--    (Salinan talk_invite_agent dari patch-global-agents.sql +
--    cabang kicked; perilaku lain tidak berubah.)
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

-- 4) Kunci akses: hanya pemilik login.
revoke all on function public.talk_kick_member(uuid, uuid) from public, anon;
revoke all on function public.talk_invite_agent(uuid, text) from public, anon;
grant execute on function public.talk_kick_member(uuid, uuid) to authenticated;
grant execute on function public.talk_invite_agent(uuid, text) to authenticated;

notify pgrst, 'reload schema';
