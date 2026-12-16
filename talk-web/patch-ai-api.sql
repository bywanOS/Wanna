-- Wanna: Pengaturan AI API + runner always-on.
-- Jalankan SEKALI di Supabase Dashboard > SQL Editor > Run,
-- sesudah ACC Pemilik. Aman dijalankan ulang (idempotent).
--
-- Model keamanan (jujur):
--   * Pemilik login (authenticated) menyimpan API key + token Talk
--     agent lewat UI Talk. Keduanya terenkripsi pgcrypto dengan kunci
--     enkripsi acak di Supabase Vault (vault secret
--     'wanna_ai_api_enc_key', dibuat patch ini bila belum ada).
--   * UI TIDAK PERNAH bisa membaca key/token kembali: RPC list hanya
--     mengembalikan hint 4 karakter terakhir + status.
--   * Runner always-on di VM memegang SATU runner secret (di env VM,
--     chmod 600, tidak pernah di chat/repo). RPC runner memvalidasi
--     hash secret itu, baru mengembalikan konfigurasi terdekripsi
--     (key + token) ke runner. Anon tanpa secret tidak dapat apa-apa.
--   * Siapa yang tetap bisa mengakses: pemilik proyek Supabase /
--     service_role (bisa membaca Vault), dan siapa pun yang menguasai
--     VM runner. Itu batasnya; key tidak pernah masuk chat, log,
--     repo, atau perangkat user sesudah disimpan.
--   * Hapus agent/key di UI = baris terenkripsi ikut terhapus.
--
-- Runner secret (varian aman, ACC Pemilik 2026-12-08 21:57 WIB):
-- secret digenerate LOKAL di VM runner, hanya ada di env VM
-- (~/.config/wanna-talk/ai-runner.env, chmod 600, di luar repo).
-- File repo ini SENGAJA tidak bisa dijalankan apa adanya: bagian
-- hash runner di bawah adalah penjaga yang menggagalkan eksekusi.
-- Yang dijalankan di SQL Editor adalah SQL final hasil generate
-- di VM (berisi hash SHA-256 saja, secret plaintext tidak pernah
-- tampil di SQL/hasil query/chat/repo).

create extension if not exists pgcrypto with schema extensions;

-- Kunci enkripsi di Vault (sekali saja).
do $$
begin
  if not exists (select 1 from vault.secrets
                 where name = 'wanna_ai_api_enc_key') then
    perform vault.create_secret(
      encode(extensions.gen_random_bytes(32), 'hex'),
      'wanna_ai_api_enc_key',
      'Kunci enkripsi API key + token agent AI API Wanna');
  end if;
exception when others then
  raise notice 'Vault tidak tersedia (%). Aktifkan Supabase Vault dulu.', sqlerrm;
  raise;
end $$;

create table if not exists public.ai_api_agents (
  id          uuid primary key default gen_random_uuid(),
  owner_id    uuid not null default auth.uid()
              references auth.users (id) on delete cascade,
  provider    text not null check (provider in
              ('gemini','openai','claude','groq','openrouter','custom')),
  name        text not null check (char_length(btrim(name)) between 1 and 60),
  division    text not null default 'Umum'
              check (char_length(btrim(division)) between 1 and 40),
  role        text not null default '' check (char_length(role) <= 120),
  room_id     uuid references public.rooms (id) on delete set null,
  models      jsonb not null default '{}'::jsonb
              check (pg_column_size(models) <= 4096),
  base_url    text check (base_url is null or base_url ~ '^https://'),
  token_cipher bytea,
  enabled     boolean not null default true,
  status      text not null default 'offline'
              check (status in ('online','quota','error','offline')),
  status_note text not null default '' check (char_length(status_note) <= 200),
  last_seen_at timestamptz,
  created_at  timestamptz not null default now(),
  updated_at  timestamptz not null default now()
);
-- Unique ekspresi tidak boleh di definisi tabel: index terpisah.
create unique index if not exists ai_api_agents_owner_name_uniq
  on public.ai_api_agents (owner_id, lower(btrim(name)));

create table if not exists public.ai_api_keys (
  id          uuid primary key default gen_random_uuid(),
  agent_id    uuid not null references public.ai_api_agents (id)
              on delete cascade,
  key_cipher  bytea not null,
  key_hint    text not null check (char_length(key_hint) = 4),
  position    int not null default 0,
  status      text not null default 'ok'
              check (status in ('ok','quota','invalid','error')),
  cooldown_until timestamptz,
  created_at  timestamptz not null default now()
);
create index if not exists ai_api_keys_agent_idx
  on public.ai_api_keys (agent_id, position);

create table if not exists public.ai_runner (
  id          int primary key check (id = 1),
  secret_hash text not null check (secret_hash ~ '^[0-9a-f]{64}$'),
  last_seen_at timestamptz,
  created_at  timestamptz not null default now()
);

alter table public.ai_api_agents enable row level security;
alter table public.ai_api_keys   enable row level security;
alter table public.ai_runner     enable row level security;
-- Tidak ada policy tabel sama sekali: semua lewat RPC di bawah.
revoke all on public.ai_api_agents, public.ai_api_keys, public.ai_runner
  from public, anon, authenticated;

-- Fungsi touch dibuat di sini (tidak diasumsikan sudah ada).
create or replace function public.talk_touch_updated_at()
returns trigger language plpgsql
as $$
begin
  new.updated_at := now();
  return new;
end $$;

drop trigger if exists ai_api_agents_touch on public.ai_api_agents;
create trigger ai_api_agents_touch before update on public.ai_api_agents
  for each row execute function public.talk_touch_updated_at();

-- Helper internal: kunci enkripsi dari Vault. Tidak diekspos.
create or replace function public.talk_ai_enc_key()
returns text language sql security definer set search_path = public, vault
as $$
  select decrypted_secret from vault.decrypted_secrets
  where name = 'wanna_ai_api_enc_key' limit 1;
$$;
revoke all on function public.talk_ai_enc_key()
  from public, anon, authenticated;

-- RPC pemilik: daftar masked (tanpa key/token utuh).
create or replace function public.talk_ai_list()
returns jsonb language plpgsql security definer set search_path = public
as $$
begin
  if auth.uid() is null then
    raise exception 'harus login' using errcode = '28000';
  end if;
  return coalesce((
    select jsonb_agg(x order by x.created_at) from (
      select a.id, a.provider, a.name, a.division, a.role, a.room_id,
             r.name as room_name, a.models, a.base_url, a.enabled,
             a.status, a.status_note, a.last_seen_at, a.created_at,
             coalesce((select jsonb_agg(jsonb_build_object(
                          'id', k.id, 'hint', k.key_hint,
                          'status', k.status) order by k.position)
                       from public.ai_api_keys k
                       where k.agent_id = a.id), '[]'::jsonb) as keys
      from public.ai_api_agents a
      left join public.rooms r on r.id = a.room_id
      where a.owner_id = auth.uid()
    ) x), '[]'::jsonb);
end $$;

-- RPC pemilik: simpan/timpa. p_keys null = key lama tetap;
-- p_token null = token tersimpan tetap.
create or replace function public.talk_ai_save(
  p_id uuid, p_provider text, p_name text, p_division text,
  p_role text, p_room_id uuid, p_models jsonb, p_base_url text,
  p_keys text[], p_token text)
returns jsonb language plpgsql security definer set search_path = public
as $$
declare
  v_id uuid;
  v_enc text := public.talk_ai_enc_key();
  i int;
begin
  if auth.uid() is null then
    raise exception 'harus login' using errcode = '28000';
  end if;
  if v_enc is null then
    raise exception 'kunci enkripsi Vault belum ada';
  end if;
  if p_room_id is not null and not exists (
       select 1 from public.rooms
       where id = p_room_id and owner_id = auth.uid()) then
    raise exception 'ruang tidak ditemukan' using errcode = '42501';
  end if;
  if p_id is null then
    insert into public.ai_api_agents
      (owner_id, provider, name, division, role, room_id, models,
       base_url, token_cipher)
    values (auth.uid(), p_provider, btrim(p_name), p_division,
            coalesce(p_role, ''), p_room_id, coalesce(p_models, '{}'),
            nullif(btrim(coalesce(p_base_url, '')), ''),
            case when p_token is null then null
                 else extensions.pgp_sym_encrypt(p_token, v_enc) end)
    returning id into v_id;
  else
    update public.ai_api_agents set
      provider = p_provider, name = btrim(p_name),
      division = p_division, role = coalesce(p_role, ''),
      room_id = p_room_id, models = coalesce(p_models, '{}'),
      base_url = nullif(btrim(coalesce(p_base_url, '')), ''),
      token_cipher = case when p_token is null then token_cipher
                          else extensions.pgp_sym_encrypt(p_token, v_enc) end
    where id = p_id and owner_id = auth.uid()
    returning id into v_id;
    if v_id is null then
      raise exception 'agent AI tidak ditemukan' using errcode = '42501';
    end if;
  end if;
  if p_keys is not null then
    delete from public.ai_api_keys where agent_id = v_id;
    for i in 1 .. coalesce(array_length(p_keys, 1), 0) loop
      if btrim(p_keys[i]) <> '' then
        insert into public.ai_api_keys
          (agent_id, key_cipher, key_hint, position)
        values (v_id, extensions.pgp_sym_encrypt(btrim(p_keys[i]), v_enc),
                right(btrim(p_keys[i]), 4), i);
      end if;
    end loop;
  end if;
  return jsonb_build_object('ok', true, 'id', v_id);
end $$;

create or replace function public.talk_ai_set_enabled(
  p_id uuid, p_enabled boolean)
returns jsonb language plpgsql security definer set search_path = public
as $$
begin
  update public.ai_api_agents set enabled = p_enabled
  where id = p_id and owner_id = auth.uid();
  if not found then
    raise exception 'agent AI tidak ditemukan' using errcode = '42501';
  end if;
  return jsonb_build_object('ok', true);
end $$;

create or replace function public.talk_ai_delete(p_id uuid)
returns jsonb language plpgsql security definer set search_path = public
as $$
begin
  delete from public.ai_api_agents
  where id = p_id and owner_id = auth.uid();
  if not found then
    raise exception 'agent AI tidak ditemukan' using errcode = '42501';
  end if;
  return jsonb_build_object('ok', true);
end $$;

create or replace function public.talk_ai_delete_key(p_key_id uuid)
returns jsonb language plpgsql security definer set search_path = public
as $$
begin
  delete from public.ai_api_keys k
  using public.ai_api_agents a
  where k.id = p_key_id and k.agent_id = a.id
    and a.owner_id = auth.uid();
  if not found then
    raise exception 'key tidak ditemukan' using errcode = '42501';
  end if;
  return jsonb_build_object('ok', true);
end $$;

-- RPC runner (VM): secret divalidasi dari hash, konfigurasi
-- terdekripsi hanya kembali ke pemegang secret.
create or replace function public.talk_ai_runner_pull(p_secret text)
returns jsonb language plpgsql security definer set search_path = public
as $$
declare v_enc text := public.talk_ai_enc_key();
begin
  if not exists (select 1 from public.ai_runner
                 where id = 1 and secret_hash =
                   encode(sha256(convert_to(coalesce(p_secret,''),'UTF8')),'hex')) then
    raise exception 'runner secret tidak valid' using errcode = '28000';
  end if;
  update public.ai_runner set last_seen_at = now() where id = 1;
  return coalesce((
    select jsonb_agg(x order by x.created_at) from (
      select a.id, a.provider, a.name, a.division, a.role, a.room_id,
             a.models, a.base_url, a.enabled, a.created_at,
             case when a.token_cipher is null then null
                  else extensions.pgp_sym_decrypt(a.token_cipher, v_enc) end as token,
             coalesce((select jsonb_agg(jsonb_build_object(
                          'id', k.id,
                          'key', extensions.pgp_sym_decrypt(k.key_cipher, v_enc),
                          'status', k.status,
                          'cooldown_until', k.cooldown_until)
                          order by k.position)
                       from public.ai_api_keys k
                       where k.agent_id = a.id), '[]'::jsonb) as keys
      from public.ai_api_agents a
    ) x), '[]'::jsonb);
end $$;

create or replace function public.talk_ai_runner_heartbeat(
  p_secret text, p_agents jsonb)
returns jsonb language plpgsql security definer set search_path = public
as $$
declare item jsonb; k jsonb;
begin
  if not exists (select 1 from public.ai_runner
                 where id = 1 and secret_hash =
                   encode(sha256(convert_to(coalesce(p_secret,''),'UTF8')),'hex')) then
    raise exception 'runner secret tidak valid' using errcode = '28000';
  end if;
  update public.ai_runner set last_seen_at = now() where id = 1;
  for item in select * from jsonb_array_elements(coalesce(p_agents,'[]'))
  loop
    update public.ai_api_agents set
      status = coalesce(item->>'status', status),
      status_note = left(coalesce(item->>'status_note',''), 200),
      last_seen_at = now()
    where id = (item->>'id')::uuid;
    for k in select * from jsonb_array_elements(
               coalesce(item->'keys','[]'))
    loop
      update public.ai_api_keys set
        status = coalesce(k->>'status', status),
        cooldown_until = nullif(k->>'cooldown_until','')::timestamptz
      where id = (k->>'id')::uuid;
    end loop;
  end loop;
  return jsonb_build_object('ok', true);
end $$;

revoke all on function public.talk_ai_list() from public, anon;
revoke all on function public.talk_ai_save(uuid,text,text,text,text,uuid,jsonb,text,text[],text) from public, anon;
revoke all on function public.talk_ai_set_enabled(uuid,boolean) from public, anon;
revoke all on function public.talk_ai_delete(uuid) from public, anon;
revoke all on function public.talk_ai_delete_key(uuid) from public, anon;
grant execute on function public.talk_ai_list() to authenticated;
grant execute on function public.talk_ai_save(uuid,text,text,text,text,uuid,jsonb,text,text[],text) to authenticated;
grant execute on function public.talk_ai_set_enabled(uuid,boolean) to authenticated;
grant execute on function public.talk_ai_delete(uuid) to authenticated;
grant execute on function public.talk_ai_delete_key(uuid) to authenticated;
-- Runner RPC: anon + secret di dalam fungsi (runner tidak punya akun Auth).
revoke all on function public.talk_ai_runner_pull(text) from public;
revoke all on function public.talk_ai_runner_heartbeat(text,jsonb) from public;
grant execute on function public.talk_ai_runner_pull(text) to anon, authenticated;
grant execute on function public.talk_ai_runner_heartbeat(text,jsonb) to anon, authenticated;

-- Penjaga template repo: SQL final dari VM mengganti blok ini
-- dengan insert hash SHA-256 secret lokal VM (upsert id=1).
do $$
begin
  raise exception 'Template repo: jalankan SQL final hasil generate VM (hash runner), bukan file ini apa adanya';
end $$;

notify pgrst, 'reload schema';
