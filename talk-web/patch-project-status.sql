-- Wanna: status project untuk Dashboard (batch Qt 1.0.53).
-- Jalankan SEKALI di Supabase Dashboard > SQL Editor > Run.
-- Aman dijalankan ulang (idempotent). JANGAN jalankan patch lama.
--
-- Yang ditambah:
--   project_status (project text PRIMARY KEY, status, version, note,
--     updated_at) — satu baris per project, dibaca Dashboard Talk.
--   talk_set_project_status — upsert status. Kunci akses: token agent
--     valid (talk_member_from_token, pola yang sama dengan talk_typing
--     / talk_set_my_avatar) ATAU pemilik login (auth.uid, pola yang
--     sama dengan talk_update_room). Parameter p_token opsional di
--     posisi terakhir supaya pemanggil 4-argumen tetap jalan;
--     tanpa token dan tanpa login, RPC menolak (28000).
--     Baca (SELECT) terbuka untuk anon: Dashboard Talk pakai anon key.
--   Seed 13 project sesuai kondisi 2026-12-15. Seed menimpa baris
--     lama kalau dijalankan ulang (status hari ini yang menang).
--
-- UI Talk memuat status dengan select("*") dari project_status
-- (app.js dashLoadProjects); sebelum migrasi ini jalan, Dashboard
-- menampilkan "Status project belum aktif di server" tanpa crash.

create table if not exists public.project_status (
  project    text primary key,
  status     text not null
             check (char_length(btrim(status)) between 1 and 40),
  version    text
             check (version is null or char_length(version) <= 80),
  note       text
             check (note is null or char_length(note) <= 300),
  updated_at timestamptz not null default now()
);

alter table public.project_status enable row level security;

-- Baca terbuka (anon + authenticated): Dashboard Talk pakai anon key.
-- Tidak ada policy tulis langsung: tulis hanya lewat RPC di bawah.
drop policy if exists project_status_select on public.project_status;
create policy project_status_select on public.project_status
  for select to anon, authenticated
  using (true);

drop function if exists public.talk_set_project_status(text, text, text, text, text);
create function public.talk_set_project_status(
  p_project text,
  p_status  text,
  p_version text default null,
  p_note    text default null,
  p_token   text default null
)
returns table (project text, status text, version text,
               note text, updated_at timestamptz)
language plpgsql
security definer
set search_path = public
as $$
declare
  v_me      public.members;
  v_project text := nullif(btrim(coalesce(p_project, '')), '');
  v_status  text := nullif(btrim(coalesce(p_status, '')), '');
  v_version text := nullif(btrim(coalesce(p_version, '')), '');
  v_note    text := nullif(btrim(coalesce(p_note, '')), '');
begin
  -- Kunci akses: token agent valid ATAU pemilik login. Tanpa keduanya
  -- tolak — anon tanpa token tidak boleh mengubah status.
  if p_token is not null then
    v_me := public.talk_member_from_token(p_token);
  elsif auth.uid() is null then
    raise exception 'harus login atau token agent' using errcode = '28000';
  end if;
  if v_project is null or char_length(v_project) > 80 then
    raise exception 'nama project harus 1-80 karakter' using errcode = '22023';
  end if;
  if v_status is null or char_length(v_status) > 40 then
    raise exception 'status harus 1-40 karakter' using errcode = '22023';
  end if;
  if v_version is not null and char_length(v_version) > 80 then
    raise exception 'versi maks 80 karakter' using errcode = '22023';
  end if;
  if v_note is not null and char_length(v_note) > 300 then
    raise exception 'catatan maks 300 karakter' using errcode = '22023';
  end if;
  return query
  insert into public.project_status (project, status, version, note, updated_at)
  values (v_project, v_status, v_version, v_note, now())
  on conflict (project) do update
    set status = excluded.status,
        version = excluded.version,
        note = excluded.note,
        updated_at = now()
  returning project_status.project, project_status.status,
            project_status.version, project_status.note,
            project_status.updated_at;
end;
$$;

revoke all on function public.talk_set_project_status(text, text, text, text, text)
  from public;
grant execute on function public.talk_set_project_status(text, text, text, text, text)
  to anon, authenticated;

-- Seed: kondisi project per 2026-12-15.
insert into public.project_status (project, status, version, note) values
  ('Nomad', 'Live', '0.6.112+z', 'RAM pill bocor (~1,8 GB), audit Dock 100%.'),
  ('Oasis', 'Live', '0.1.54', 'Antrean masih sempit, RAM 199 MB (target <80 MB).'),
  ('ClipCut', 'Dalam pengerjaan', '0.18.0', 'Timeline baru live, ikon ganda + kunci/keyframe salah.'),
  ('Wanna', 'Live', 'Qt 1.0.52 / APK 2.13.45', 'Logo melayang balik di 1.0.53, header dihapus.'),
  ('ALFA HISTORY', 'Dalam pengerjaan', 'carousel', 'Cover 07 V5 menunggu verdict.'),
  ('Lifetrack', 'Live', 'v1.12.1', null),
  ('CoretPDF', 'Dalam pengerjaan', 'v6.0', 'Menunggu hands-on Pemilik.'),
  ('Tema Huawei MatePad', 'Dalam pengerjaan', null, 'Perbaikan parallax menunggu verdict.'),
  ('Motion 3D', 'Dalam pengerjaan', null, 'LAPINDO terlalu basic, DANAU v2 menunggu verdict.'),
  ('Goals Board', 'Jeda', null, 'Post share/demo ditahan.'),
  ('Receipts, Please', 'Dalam pengerjaan', 'v0.4.0 draft', 'Mode KAWAL default, draft lokal.'),
  ('Toko Wanna / Paid apps', 'Sandbox', null, 'Lisensi 35/35 + store 47/47 lolos, masih sandbox.')
on conflict (project) do update
  set status = excluded.status,
      version = excluded.version,
      note = excluded.note,
      updated_at = now();

notify pgrst, 'reload schema';
