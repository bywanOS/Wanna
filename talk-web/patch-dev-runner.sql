-- Wanna: konteks Dev room untuk ai-runner (Dev runner).
-- Jalankan di Supabase Dashboard > SQL Editor > Run, SESUDAH
-- patch-dev-room.sql (RPC ini membaca rooms.kind + rooms.project
-- yang dibuat patch itu), dan HANYA sesudah ACC Mr Wan.
-- FILE SAJA — jangan auto-apply; jalankan manual sesudah review.
--
-- Yang dibuat: SATU RPC baru, tanpa ubahan tabel / RLS / realtime.
--   talk_dev_context(p_token text) returns jsonb
--     {ok, room_id, room_kind, project}
--   room_kind = rooms.kind ('chat'/'dev'), project = rooms.project
--   jsonb {name, repo_url, local_path} untuk ruang si pemanggil.
-- Dipakai ai-runner (RunnerAgent._dev_context) untuk tahu apakah
-- ruang agent ini Dev room + root proyek tempat tool-use boleh
-- jalan. Tanpa RPC ini DevSession nonaktif (chat biasa tetap jalan).
-- Token yang tidak valid / bukan anggota ruang -> exception,
-- sama seperti talk_check / talk_post.
create or replace function public.talk_dev_context(p_token text)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
  v_me public.members := public.talk_member_from_token(p_token);
  v_room public.rooms;
begin
  select * into v_room from public.rooms where id = v_me.room_id;
  if v_room.id is null then
    raise exception 'ruang tidak ditemukan' using errcode = '28000';
  end if;
  return jsonb_build_object(
    'ok', true,
    'room_id', v_room.id,
    'room_kind', coalesce(v_room.kind, 'chat'),
    'project', coalesce(v_room.project, 'null'::jsonb));
end;
$$;

revoke all on function public.talk_dev_context(text) from public;
grant execute on function public.talk_dev_context(text)
  to anon, authenticated;

notify pgrst, 'reload schema';
