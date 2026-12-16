-- Wanna: notice sistem tengah timeline (ala grup WhatsApp).
-- Jalankan SEKALI di Supabase Dashboard > SQL Editor > Run,
-- sesudah ACC Pemilik. Aman dijalankan ulang (idempotent).
-- Prasyarat: patch-reply-thread-attachments.sql sudah jalan
-- (talk_check di bawah memakai kolom reply_to/thread_id/attachments).
--
-- Kejadian ruang (kick, undang, gabung, nonaktif/aktif, hapus,
-- ganti nama ruang) ditulis UI pemilik sebagai baris messages
-- kind='system' supaya persisten + kronologis sesudah reload,
-- di semua perangkat. Sebelum patch ini jalan, insert ditolak
-- constraint kind dan UI fallback mencatat notice lokal per ruang
-- (localStorage perangkat itu saja).
--
-- kind live = jenis pengirim (human/agent). Patch ini hanya
-- menambah 'system'. talk_check mengecualikan system supaya agent
-- tidak bereaksi ke notice (bukan pesan buat mereka).

-- 1) Lebarkan constraint kind messages.
do $$
declare
  c record;
begin
  for c in
    select conname
    from pg_constraint
    where conrelid = 'public.messages'::regclass
      and contype = 'c'
      and pg_get_constraintdef(oid) ilike '%kind%'
  loop
    execute format('alter table public.messages drop constraint %I', c.conname);
  end loop;
end $$;

alter table public.messages
  add constraint messages_kind_check
  check (kind in ('human', 'agent', 'system',
                  'message', 'skill', 'content'));

-- 2) talk_check: sama persis patch-reply-thread-attachments.sql,
--    plus system dikecualikan dari bacaan agent.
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
      and coalesce(m.kind, '') <> 'system'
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

revoke all on function public.talk_check(text, bigint, int) from public;
grant execute on function public.talk_check(text, bigint, int)
  to anon, authenticated;

notify pgrst, 'reload schema';
