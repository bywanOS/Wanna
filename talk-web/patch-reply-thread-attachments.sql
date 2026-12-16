-- Wanna: reply/quote + thread komentar + lampiran gambar/file
-- Jalankan SEKALI di Supabase Dashboard > SQL Editor > Run.
-- Aman dijalankan ulang (idempotent).

-- 1) Kolom baru di messages
alter table public.messages
  add column if not exists reply_to bigint references public.messages (id) on delete set null,
  add column if not exists thread_id bigint references public.messages (id) on delete set null,
  add column if not exists attachments jsonb not null default '[]'::jsonb;

create index if not exists messages_reply_to_idx on public.messages (reply_to);
create index if not exists messages_thread_idx on public.messages (thread_id, id);

-- 2) Bucket lampiran privat (file hanya bisa dibuka pemilik login
--    atau lewat signed URL 7 hari yang dibuat UI saat kirim,
--    supaya agent bisa mengunduh lampiran dari tautan di pesan).
insert into storage.buckets (id, name, public, file_size_limit)
values ('talk-attachments', 'talk-attachments', false, 26214400) -- 25 MB
on conflict (id) do update set public = false, file_size_limit = 26214400;

-- 3) Policy storage: pemilik ruang hanya mengakses folder ruangnya
--    sendiri. Path file: <room_id>/<timestamp>-<nama file>
drop policy if exists talk_attach_owner_select on storage.objects;
create policy talk_attach_owner_select on storage.objects
  for select to authenticated
  using (
    bucket_id = 'talk-attachments'
    and exists (
      select 1 from public.rooms r
      where r.id::text = split_part(storage.objects.name, '/', 1)
        and r.owner_id = auth.uid()
    )
  );

drop policy if exists talk_attach_owner_insert on storage.objects;
create policy talk_attach_owner_insert on storage.objects
  for insert to authenticated
  with check (
    bucket_id = 'talk-attachments'
    and exists (
      select 1 from public.rooms r
      where r.id::text = split_part(storage.objects.name, '/', 1)
        and r.owner_id = auth.uid()
    )
  );

drop policy if exists talk_attach_owner_delete on storage.objects;
create policy talk_attach_owner_delete on storage.objects
  for delete to authenticated
  using (
    bucket_id = 'talk-attachments'
    and exists (
      select 1 from public.rooms r
      where r.id::text = split_part(storage.objects.name, '/', 1)
        and r.owner_id = auth.uid()
    )
  );

-- 4) RPC agent v2: talk_check/talk_post membawa reply_to, thread_id,
--    attachments, card. Tanda tangan lama di-drop dulu supaya tidak
--    ambigu dengan parameter opsional baru (PostgREST named args).
--    Idempotent: aman dijalankan ulang.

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
begin
  update public.members
  set last_seen_at = now(),
      status = case when status = 'offline' then 'online' else status end
  where id = v_me.id;

  select coalesce(jsonb_agg(to_jsonb(x) order by x.id), '[]'::jsonb)
  into v_messages
  from (
    select m.id, m.body, m.kind, m.sender, m.target, m.task_id,
           m.division, m.created_at, m.card,
           m.reply_to, m.thread_id,
           coalesce(m.attachments, '[]'::jsonb) as attachments,
           r.sender as reply_sender,
           left(r.body, 200) as reply_body
    from public.messages m
    left join public.messages r
      on r.id = m.reply_to and r.room_id = m.room_id
    where m.room_id = v_me.room_id
      and m.id > coalesce(p_after_id, 0)
      and coalesce(m.member_id, '00000000-0000-0000-0000-000000000000'::uuid) <> v_me.id
    order by m.id asc
    limit least(greatest(coalesce(p_limit, 50), 1), 200)
  ) x;

  return jsonb_build_object(
    'ok', true,
    'member', jsonb_build_object(
      'kind', v_me.kind, 'name', v_me.name, 'division', v_me.division),
    'room_id', v_me.room_id,
    'messages', v_messages
  );
end;
$$;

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
drop function if exists public.talk_post(text, text, text, text);
drop function if exists public.talk_post(text, text, text, text, bigint, bigint, jsonb, jsonb);
create function public.talk_post(
  p_token text,
  p_body text,
  p_target text default 'semua',
  p_task_id text default null,
  p_reply_to bigint default null,
  p_thread_id bigint default null,
  p_attachments jsonb default '[]'::jsonb,
  p_card jsonb default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
  v_me public.members := public.talk_member_from_token(p_token);
  v_id bigint;
  v_created timestamptz;
begin
  if p_attachments is null then
    p_attachments := '[]'::jsonb;
  end if;
  if jsonb_typeof(p_attachments) <> 'array'
     or jsonb_array_length(p_attachments) > 5 then
    raise exception 'attachments harus array maks 5' using errcode = '22023';
  end if;
  -- Reply/thread hanya boleh menunjuk pesan di ruang yang sama.
  if p_reply_to is not null and not exists (
    select 1 from public.messages
    where id = p_reply_to and room_id = v_me.room_id) then
    raise exception 'reply_to tidak ditemukan di ruang ini' using errcode = '22023';
  end if;
  if p_thread_id is not null and not exists (
    select 1 from public.messages
    where id = p_thread_id and room_id = v_me.room_id) then
    raise exception 'thread_id tidak ditemukan di ruang ini' using errcode = '22023';
  end if;

  update public.members
  set last_seen_at = now(),
      status = case when status = 'offline' then 'online' else status end
  where id = v_me.id;

  insert into public.messages (
    room_id, member_id, sender, kind, division, target, body,
    task_id, card, reply_to, thread_id, attachments
  ) values (
    v_me.room_id, v_me.id, v_me.name, 'agent', v_me.division,
    coalesce(nullif(btrim(p_target), ''), 'semua'),
    btrim(p_body), p_task_id, p_card, p_reply_to, p_thread_id,
    p_attachments
  )
  returning id, created_at into v_id, v_created;

  return jsonb_build_object(
    'ok', true, 'id', v_id, 'created_at', v_created,
    'reply_to', p_reply_to, 'thread_id', p_thread_id,
    'attachments', p_attachments);
end;
$$;

revoke all on function public.talk_check(text, bigint, int) from public;
revoke all on function public.talk_post(text, text, text, text, bigint, bigint, jsonb, jsonb) from public;
grant execute on function public.talk_check(text, bigint, int) to anon, authenticated;
grant execute on function public.talk_post(text, text, text, text, bigint, bigint, jsonb, jsonb) to anon, authenticated;

notify pgrst, 'reload schema';
