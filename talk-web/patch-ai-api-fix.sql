-- Fix AI API (2026-12-08): pgcrypto ada di schema extensions di
-- Supabase, fungsi ber-search_path=public tidak menemukan
-- pgp_sym_encrypt/decrypt (42883 saat runner pull / simpan key).
-- Idempotent: unique index ekspresi + fungsi touch + recreate
-- talk_ai_save & talk_ai_runner_pull berkualifikasi extensions.
-- Jalankan di Supabase SQL Editor sesudah ACC.

create extension if not exists pgcrypto with schema extensions;

create unique index if not exists ai_api_agents_owner_name_uniq
  on public.ai_api_agents (owner_id, lower(btrim(name)));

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


notify pgrst, 'reload schema';

-- Verifikasi: harus 0 baris agent / pull kosong tanpa error.
select count(*) as ai_agents from public.ai_api_agents;
