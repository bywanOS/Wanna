-- Wanna: Dev room — tipe ruang baru buat kerja kode bareng (Oasis dulu)
-- Jalankan SEKALI di Supabase Dashboard > SQL Editor > Run.
-- Aman dijalankan ulang (idempotent).
-- FILE SAJA — jangan auto-apply; jalankan manual sesudah review.
--
-- Isi (spek dev-room-spec.md §§1–6, keputusan 2026-12-17):
--   1) rooms.kind ('chat'/'dev') + rooms.project jsonb {name, repo_url, local_path?, team?}
--      team = daftar nama agent yang boleh masuk ruang Dev ini (array
--      string huruf kecil, mis. ["jay", "allfaa", ...]) — tiap user isi
--      timnya sendiri; TIDAK ada nama agent yang di-hardcode di patch ini.
--   2) members.parent_member_id — silsilah sub-agent (hanya buat
--      sub-agent Wanna; akun Muse lain — JAY, ALLFAA, GPT Wan, Dexter —
--      tidak punya parent).
--   3) Akses "cuma tim ini" (diputuskan 2026-12-17 18:16 WIB):
--      talk_copy_global_agents hanya menyalin agent yang namanya ada
--      di project.team ruang itu ke ruang kind='dev'; ruang Dev tanpa
--      team tidak dapat agent sama sekali (fail closed — pemilik undang
--      manual). talk_create_agent tidak lagi mengundang agent baru ke
--      ruang Dev. Undang manual pemilik (talk_invite_agent) tetap bisa.
--      (Generik 2026-12-17 18:49 WIB — sebelumnya filter ini hardcode
--      nama lineup Mr Wan; sekarang nama tim tinggal di data room.)
--
-- Yang SENGAJA tidak diubah (spek §5):
--   * messages.kind TIDAK diubah — kind live = jenis pengirim
--     (human/agent/system); talk_post v2 meng-hardcode 'agent'.
--   * talk_post / talk_check TIDAK diubah — p_card sudah diteruskan
--     apa adanya, talk_check sudah mengembalikan m.card. Pembeda
--     diff/terminal/task adalah card.dev, bukan messages.kind.
--   * Tidak ada RPC baru, tidak ada perubahan RLS, tidak ada
--     perubahan realtime (messages + members sudah dipublikasikan).
--   * Batas praktis card 16 KB (pg_column_size <= 16384 di schema.sql)
--     tetap berlaku; diff besar jadi lampiran file, bukan pesan.
--
-- Perhatian drift (salinan repo ini snapshot; live mungkin bergerak):
--   * talk_copy_global_agents + talk_create_agent di bawah disalin
--     verbatim dari patch-global-agents.sql di salinan ini, ditambah
--     filter Dev. Sebelum menjalankan patch ini di live, bandingkan
--     dulu kedua fungsi itu dengan versi live — kalau live sudah
--     berubah, pindahkan filter Dev ke versi live, jangan timpa
--     dengan salinan ini.
--   * messages live memakai kolom member_id/sender/target/task_id
--     (bukan sender_member_id/sender_name/target_type di schema.sql)
--     — patch ini tidak menyentuh messages sama sekali.

-- 1) Kolom baru di rooms
alter table public.rooms
  add column if not exists kind text not null default 'chat'
    check (kind in ('chat', 'dev')),
  add column if not exists project jsonb null
    check (project is null or (project ? 'name' and project ? 'repo_url'
      and (not (project ? 'team') or jsonb_typeof(project -> 'team') = 'array')));

create index if not exists rooms_kind_idx on public.rooms (kind);

-- 2) Silsilah sub-agent di members
alter table public.members
  add column if not exists parent_member_id uuid
    references public.members (id) on delete set null;

create index if not exists members_parent_idx
  on public.members (parent_member_id);

-- 3) Salin agent global — ruang Dev hanya dapat timnya sendiri
--    (project.team di data room). Disalin verbatim dari
--    patch-global-agents.sql + filter kind.
--    p_status: 'active' (backfill) / 'invited' (ruang baru/undangan).
create or replace function public.talk_copy_global_agents(
  p_room_id uuid,
  p_status  text default 'invited'
)
returns int
language plpgsql
security definer
set search_path = public
as $$
declare
  v_owner uuid;
  v_kind text;
  v_team text[];
  v_count int;
begin
  -- Tim Dev dibaca dari data room sendiri (project.team) — tiap user
  -- isi timnya sendiri; tidak ada nama agent yang di-hardcode di sini.
  -- Ruang Dev tanpa team = tidak ada agent yang disalin (fail closed).
  select owner_id, kind,
         coalesce(array(select lower(btrim(jsonb_array_elements_text(project -> 'team')))), '{}'::text[])
    into v_owner, v_kind, v_team
  from public.rooms where id = p_room_id;
  if v_owner is null then return 0; end if;
  -- Ruang chat biasa tetap dapat semua agent global seperti dulu.
  with canonical as (
    select distinct on (lower(btrim(m.name)))
      m.name, m.division, m.role, m.token_hash, m.token_prefix,
      m.avatar_url, m.is_active, m.status, m.status_note, m.last_seen_at
    from public.members m
    join public.rooms r on r.id = m.room_id
    where r.owner_id = v_owner
      and m.kind = 'agent'
      and m.token_hash is not null
      and m.room_id <> p_room_id
      and (v_kind <> 'dev' or lower(btrim(m.name)) = any (v_team))
    order by lower(btrim(m.name)), m.is_active desc, m.last_seen_at desc nulls last, m.created_at asc
  ), inserted as (
    insert into public.members (
      room_id, name, kind, division, role, token_hash, token_prefix,
      avatar_url, is_active, invite_status, status, status_note, last_seen_at)
    select p_room_id, c.name, 'agent', c.division, c.role,
           c.token_hash, c.token_prefix, c.avatar_url, c.is_active,
           p_status, c.status, c.status_note, c.last_seen_at
    from canonical c
    where not exists (
      select 1 from public.members x
      where x.room_id = p_room_id
        and lower(btrim(x.name)) = lower(btrim(c.name)))
    on conflict do nothing
    returning 1
  )
  select count(*) into v_count from inserted;
  return v_count;
end;
$$;
revoke all on function public.talk_copy_global_agents(uuid, text)
  from public, anon, authenticated;

-- 4) Agent baru: token SEKALI, aktif di ruang asal, diundang ke ruang
--    lain — KECUALI ruang Dev (akses "cuma tim ini").
--    Disalin verbatim dari patch-global-agents.sql + filter kind di
--    insert lintas-ruang. Sebelum menjalankan di live, bandingkan
--    dulu dengan versi live (lihat catatan drift di atas).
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
  v_hash  text;
begin
  if auth.uid() is null then
    raise exception 'harus login' using errcode = '28000';
  end if;
  if not exists (select 1 from public.rooms
                 where id = p_room_id and owner_id = auth.uid()) then
    raise exception 'ruang tidak ditemukan' using errcode = '42501';
  end if;
  select m.token_hash into v_hash
  from public.members m
  join public.rooms r on r.id = m.room_id
  where r.owner_id = auth.uid() and m.kind = 'agent'
    and m.token_hash is not null
    and lower(btrim(m.name)) = lower(btrim(p_name))
  order by m.created_at asc limit 1;
  if v_hash is not null then
    -- Sudah agent global: undang ke ruang ini, token lama, token
    -- kosong menandakan tidak ada token baru untuk ditampilkan.
    perform public.talk_invite_agent(p_room_id, p_name);
    select id into v_id from public.members
    where room_id = p_room_id and token_hash = v_hash limit 1;
    return query select v_id, btrim(p_name), ''::text;
    return;
  end if;
  insert into public.members (
    room_id, name, kind, division, role, token_hash, token_prefix, invite_status)
  values (
    p_room_id, btrim(p_name), 'agent',
    coalesce(nullif(btrim(p_division), ''), 'Umum'),
    coalesce(p_role, ''),
    public.talk_token_hash(v_token), left(v_token, 8), 'active')
  returning id into v_id;
  -- Undang ke semua ruang lain milik pemilik yang sama — kecuali
  -- ruang Dev (akses "cuma tim ini", diputuskan 2026-12-17).
  insert into public.members (
    room_id, name, kind, division, role, token_hash, token_prefix, invite_status)
  select r.id, btrim(p_name), 'agent',
         coalesce(nullif(btrim(p_division), ''), 'Umum'),
         coalesce(p_role, ''),
         public.talk_token_hash(v_token), left(v_token, 8), 'invited'
  from public.rooms r
  where r.owner_id = auth.uid() and r.id <> p_room_id
    and r.kind <> 'dev'
    and not exists (select 1 from public.members x
                    where x.room_id = r.id
                      and lower(btrim(x.name)) = lower(btrim(p_name)));
  return query select v_id, btrim(p_name), v_token;
end;
$$;

revoke all on function public.talk_create_agent(uuid, text, text, text) from public, anon;
grant execute on function public.talk_create_agent(uuid, text, text, text) to authenticated;

notify pgrst, 'reload schema';
