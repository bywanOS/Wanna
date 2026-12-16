-- Wanna: Daftar Kontak global (semua agent, termasuk nonaktif
-- dan duplikat nama token beda, satu tempat, tidak per ruang).
-- Jalankan SEKALI di Supabase Dashboard > SQL Editor > Run,
-- sesudah ACC Pemilik. Aman dijalankan ulang (idempotent).
-- Prasyarat: patch-global-agents.sql + patch-kick-member.sql jalan.
--
-- Kenapa RPC baru: talk_global_agents memilih SATU kanonis per
-- nama (aktif dulu), jadi duplikat nonaktif nama sama (mis.
-- "Wanna" Divisi Umum nonaktif vs Wanna Desain aktif) tidak
-- pernah kelihatan dan tidak bisa dihapus dari UI. Kontak =
-- satu baris per identitas token (token_hash), bukan per nama.
-- Aksi edit/nonaktif/hapus tetap RPC lama per member_id
-- (talk_update_agent / talk_set_agent_active / talk_delete_agent,
-- semuanya bekerja per token_hash = global). Undang dari kontak
-- harus mengundang identitas ITU, bukan kanonis per nama, jadi
-- talk_invite_contact(p_room_id, p_member_id) di bawah.
-- Tanpa patch ini UI jatuh ke daftar dari tabel members (grup
-- nama+divisi) — duplikat beda divisi tetap kelihatan dan bisa
-- dihapus, tapi identitas persisnya baru terjamin sesudah patch.

-- 1) Semua kontak agent pemilik: satu baris per token.
drop function if exists public.talk_contacts();
create function public.talk_contacts()
returns table (
  id uuid, name text, kind text, division text, role text,
  status text, status_note text, last_seen_at timestamptz,
  is_active boolean, avatar_url text,
  duplicate_name boolean, rooms jsonb
)
language plpgsql
security definer
set search_path = public
as $$
begin
  if auth.uid() is null then
    raise exception 'harus login' using errcode = '28000';
  end if;
  return query
  with mine as (
    select m.*
    from public.members m
    join public.rooms r on r.id = m.room_id
    where r.owner_id = auth.uid() and m.kind = 'agent'
      and m.token_hash is not null
  ),
  ident as (
    -- Baris wakil per token: aktif dulu, terakhir terlihat, tertua.
    select distinct on (token_hash) *
    from mine
    order by token_hash, is_active desc,
             last_seen_at desc nulls last, created_at asc
  )
  select i.id, i.name, i.kind, i.division, i.role,
         i.status, i.status_note, i.last_seen_at,
         i.is_active, i.avatar_url,
         exists (
           select 1 from ident j
           where j.token_hash <> i.token_hash
             and lower(btrim(j.name)) = lower(btrim(i.name))
         ) as duplicate_name,
         coalesce((
           select jsonb_agg(jsonb_build_object(
                    'room_id', m.room_id, 'name', r.name,
                    'invite_status', m.invite_status)
                  order by r.name)
           from mine m
           join public.rooms r on r.id = m.room_id
           where m.token_hash = i.token_hash
         ), '[]'::jsonb) as rooms
  from ident i
  order by i.is_active desc, i.division, i.name;
end;
$$;

-- 2) Undang identitas kontak tertentu ke ruang pilihan.
--    Sama aturan talk_invite_agent, tapi sumbernya member_id
--    (token persis), bukan kanonis per nama.
drop function if exists public.talk_invite_contact(uuid, uuid);
create function public.talk_invite_contact(
  p_room_id uuid, p_member_id uuid)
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
  where m.id = p_member_id and r.owner_id = auth.uid()
    and m.kind = 'agent' and m.token_hash is not null;
  if not found then
    raise exception 'kontak tidak ditemukan' using errcode = '42501';
  end if;
  if not v_src.is_active then
    raise exception
      'kontak % nonaktif; aktifkan lagi dulu sebelum diundang',
      v_src.name using errcode = '22023';
  end if;
  select * into v_existing from public.members
  where room_id = p_room_id and token_hash = v_src.token_hash
  limit 1;
  if found then
    if v_existing.invite_status = 'kicked' then
      update public.members set invite_status = 'invited'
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
    if v_existing.is_active then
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
    avatar_url, is_active, invite_status, status, status_note,
    last_seen_at)
  values (p_room_id, v_src.name, 'agent', v_src.division, v_src.role,
    v_src.token_hash, v_src.token_prefix, v_src.avatar_url,
    v_src.is_active, 'invited', v_src.status, v_src.status_note,
    v_src.last_seen_at)
  on conflict do nothing;
  return jsonb_build_object('ok', true, 'name', v_src.name,
    'room_status', 'invited', 'already', false);
end;
$$;

revoke all on function public.talk_contacts() from public, anon;
revoke all on function public.talk_invite_contact(uuid, uuid)
  from public, anon;
grant execute on function public.talk_contacts() to authenticated;
grant execute on function public.talk_invite_contact(uuid, uuid)
  to authenticated;

notify pgrst, 'reload schema';
