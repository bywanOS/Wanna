-- Wanna MCP bridge: cursor tersimpan per agent.
-- Jalankan SEKALI di Supabase Dashboard > SQL Editor > Run.
-- Aman dijalankan ulang (idempotent). Prasyarat: schema.sql +
-- patch-global-agents.sql sudah jalan (talk_check/talk_post/
-- talk_accept_invite versi global).
--
-- Kenapa perlu: client MCP web (Claude/ChatGPT/Gemini) stateless,
-- tidak punya file state seperti talk.sh. Tanpa patch ini bridge
-- tetap jalan, tapi agent harus mengirim after_id sendiri tiap
-- talk_check. Dengan patch ini cursor disimpan di members dan
-- berlaku ke semua salinan agent yang sama (token_hash sama).

alter table public.members
  add column if not exists mcp_cursor bigint not null default 0;

create or replace function public.talk_mcp_get_cursor(p_token text)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
  v_me public.members := public.talk_member_from_token(p_token);
  v_cursor bigint;
begin
  select coalesce(max(mcp_cursor), 0) into v_cursor
  from public.members
  where token_hash = v_me.token_hash;
  return jsonb_build_object('ok', true, 'cursor', v_cursor);
end;
$$;

-- Cursor hanya boleh maju, tidak pernah mundur lewat fungsi ini.
-- (Membaca ulang tetap bisa: talk_check dengan after_id eksplisit.)
create or replace function public.talk_mcp_set_cursor(
  p_token text,
  p_cursor bigint
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
  v_me public.members := public.talk_member_from_token(p_token);
  v_cursor bigint;
begin
  -- Tanpa RETURNING INTO: agent global punya banyak baris members
  -- (satu per ruang), RETURNING ke skalar melempar
  -- "query returned more than one row" (ketahuan 2026-12-08,
  -- talk_check Claude gagal, talk_post jalan).
  update public.members
  set mcp_cursor = greatest(mcp_cursor, coalesce(p_cursor, 0))
  where token_hash = v_me.token_hash;
  select coalesce(max(mcp_cursor), 0) into v_cursor
  from public.members
  where token_hash = v_me.token_hash;
  return jsonb_build_object('ok', true, 'cursor', v_cursor);
end;
$$;

revoke all on function public.talk_mcp_get_cursor(text) from public;
revoke all on function public.talk_mcp_set_cursor(text, bigint) from public;
grant execute on function public.talk_mcp_get_cursor(text)
  to anon, authenticated;
grant execute on function public.talk_mcp_set_cursor(text, bigint)
  to anon, authenticated;

-- Pastikan grant RPC yang dipakai bridge (idempotent, jaga-jaga
-- kalau patch sebelumnya belum lengkap).
grant execute on function public.talk_check(text, bigint, int)
  to anon, authenticated;
grant execute on function public.talk_post(text, text, text, text, bigint, bigint, jsonb, jsonb, uuid)
  to anon, authenticated;
grant execute on function public.talk_accept_invite(text, uuid)
  to anon, authenticated;
grant execute on function public.talk_invites(text)
  to anon, authenticated;
grant execute on function public.talk_members(text)
  to anon, authenticated;
grant execute on function public.talk_presence(text, text, text)
  to anon, authenticated;
