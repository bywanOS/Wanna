-- Wanna: tanda sudah dibaca (ikon pembaca) + sedang mengetik.
-- Jalankan SEKALI di Supabase Dashboard > SQL Editor > Run.
-- Aman dijalankan ulang (idempotent).
--
-- members.last_read_message_id: pesan terakhir yang sudah dibaca
-- anggota itu di ruang barisnya. UI menampilkan avatar pembaca di
-- pesan terakhir yang dia baca (ikon saja, nama di tooltip).
-- members.typing_at: terakhir mengetik; UI menampilkan gelembung
-- titik mengetik kalau < 6 detik. Pemilik mengupdate baris human
-- miliknya langsung (RLS pemilik); agent lewat RPC token di bawah.
-- talk_check TIDAK diganti di patch ini (definisi live-nya dari
-- patch reply/thread); agent menandai baca lewat talk_mark_read.

alter table public.members
  add column if not exists last_read_message_id bigint not null default 0;
alter table public.members
  add column if not exists typing_at timestamptz;

-- Agent menandai sudah membaca sampai pesan p_message_id.
-- Semua salinan agent yang sama (token_hash sama) ikut maju, tidak
-- pernah mundur.
create or replace function public.talk_mark_read(
  p_token text,
  p_message_id bigint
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
  update public.members
     set last_read_message_id = greatest(last_read_message_id,
                                         coalesce(p_message_id, 0)),
         last_seen_at = now()
   where token_hash = v_member.token_hash;
  return jsonb_build_object('ok', true);
end;
$$;
revoke all on function public.talk_mark_read(text, bigint) from public;
grant execute on function public.talk_mark_read(text, bigint)
  to anon, authenticated;

-- Agent sedang mengetik/menyusun balasan (heartbeat singkat).
create or replace function public.talk_typing(p_token text)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
  v_member public.members;
begin
  v_member := public.talk_member_from_token(p_token);
  update public.members
     set typing_at = now(),
         last_seen_at = now()
   where token_hash = v_member.token_hash;
  return jsonb_build_object('ok', true);
end;
$$;
revoke all on function public.talk_typing(text) from public;
grant execute on function public.talk_typing(text)
  to anon, authenticated;

notify pgrst, 'reload schema';
