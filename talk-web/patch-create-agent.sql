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

notify pgrst, 'reload schema';
