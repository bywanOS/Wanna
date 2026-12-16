-- Wanna: kembalikan talk_check multi-room (perbaiki Gema buta).
-- Jalankan SEKALI di Supabase Dashboard > SQL Editor > Run,
-- sesudah ACC Pemilik. Aman dijalankan ulang (idempotent).
--
-- DIAGNOSA (terverifikasi dari VM 2026-12-13, tanpa menampilkan token):
-- * talk_check LIVE saat ini adalah versi single-room dari
--   patch-system-notices.sql (hanya `m.room_id = v_me.room_id`,
--   tanpa room_id/room_name/invites di JSON). Patch itu menimpa
--   versi multi-room dari patch-global-agents.sql (2026-12-08 02:02).
-- * talk_member_from_token() mengembalikan salinan agent TERTUA
--   (order by created_at asc limit 1). Untuk Gema itu ruang
--   ALFA HISTORY e1ee7ac0-f5d3-49cf-9a32-580677330be5.
-- * Pesan 307/310 (bank Shorts, Agent Konten -> Gema) ada di ruang
--   Wanna Corps a3ec8f6c-a859-45ca-b58c-1b8a76a3635a, jadi Gema
--   TIDAK PERNAH melihatnya: talk_check Gema sesudah cursor 303
--   selalu 0 pesan (terakhir maju 11 Des 18:36 WIB), padahal
--   ai-runner hidup (pull ok, Gema enabled, 5 key) dan talk_check
--   Wanna di ruang yang sama mengembalikan 307/310/311.
-- * Gema tidak punya undangan menunggu (talk_invites = []).
-- * Mengundang Gema ke Wanna Corps SAJA tidak cukup: v_me tetap
--   salinan tertua (ALFA HISTORY). Yang harus diperbaiki adalah
--   talk_check-nya.
-- * Efek samping yang ikut diperbaiki: pesan talk_check kini membawa
--   room_id lagi, jadi balasan gemini-agent (room_id dari pesan)
--   masuk ke ruang asal, bukan ke ruang home agent.
-- * Log ai-runner penuh 404 PGRST202 "without parameters" intermiten
--   + RemoteDisconnected (2779 siklus gagal). DDL di bawah + notify
--   reload schema memaksa PostgREST memuat ulang schema cache.
--
-- VERSI INI = multi-room patch-global-agents.sql + pengecualian
-- kind='system' dari patch-system-notices.sql (supaya agent tidak
-- bereaksi ke notice sistem). talk_post TIDAK disentuh (live sudah
-- versi 9-param dan post jalan normal).

-- 0) Diagnosa keanggotaan Gema (SELECT saja, tampil di hasil Run).
--    Pastikan ada baris invite_status='active' untuk Wanna Corps
--    a3ec8f6c-a859-45ca-b58c-1b8a76a3635a. Kalau tidak ada, undang Gema
--    ke Wanna Corps lewat UI Talk (Kontak > Gema > Undang) sesudah
--    SQL ini jalan; ai-runner menerima undangan otomatis.
select m.room_id, r.name as room_name, m.name, m.division,
       m.invite_status, m.is_active, m.created_at
from public.members m
join public.rooms r on r.id = m.room_id
where lower(m.name) = 'gema'
order by m.created_at asc;

-- 1) talk_check multi-room + kecualikan notice sistem.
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
      and coalesce(m.kind, '') <> 'system'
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

revoke all on function public.talk_check(text, bigint, int) from public;
grant execute on function public.talk_check(text, bigint, int)
  to anon, authenticated;

-- 2) Paksa PostgREST memuat ulang schema cache (obat 404 PGRST202).
notify pgrst, 'reload schema';

-- 3) Verifikasi: satu baris, argumen + return type harus seperti ini.
select p.proname, pg_get_function_arguments(p.oid) as args,
       pg_get_function_result(p.oid) as returns
from pg_proc p
join pg_namespace n on n.oid = p.pronamespace
where n.nspname = 'public' and p.proname = 'talk_check';
