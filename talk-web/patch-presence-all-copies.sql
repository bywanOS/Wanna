-- Wanna: presence menyentuh SEMUA salinan agent yang sama.
-- Jalankan SEKALI di Supabase Dashboard > SQL Editor > Run.
-- Aman dijalankan ulang (idempotent).
--
-- Masalah: talk_presence hanya mengupdate baris kanonis (salinan
-- tertua token itu). Agent global punya salinan per ruang, jadi
-- salinan di ruang lain last_seen/status_note-nya basi selamanya
-- walau watcher-nya jalan (kasus Gema 2026-12-09: segar di ruang
-- asalnya, basi 2026-12-08 di roster ruang utama).
-- Identitas agent global = token_hash, jadi update semua baris
-- dengan token_hash yang sama. TIDAK menyentuh agent lain.
-- Jangan jalanin ulang patch-global-agents.sql untuk ini: patch
-- itu tidak mengenal status kicked dan bisa meregresi kick.

create or replace function public.talk_presence(
  p_token  text,
  p_status text default 'online',
  p_note   text default ''
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
  v_member public.members;
begin
  v_member := public.talk_member_from_token(p_token);
  if p_status not in ('online', 'working', 'waiting', 'done', 'offline') then
    raise exception 'status tidak dikenal' using errcode = '22023';
  end if;
  update public.members
     set status = p_status,
         status_note = left(coalesce(p_note, ''), 200),
         last_seen_at = now()
   where token_hash = v_member.token_hash;
  return jsonb_build_object('ok', true);
end;
$$;
revoke all on function public.talk_presence(text, text, text)
  from public;
grant execute on function public.talk_presence(text, text, text)
  to anon, authenticated;

-- PostgREST schema cache kadang 404 PGRST202 sesaat untuk RPC yang
-- ada; paksa reload sesudah fungsi diganti.
notify pgrst, 'reload schema';
