alter table public.messages add column if not exists card jsonb;
notify pgrst, 'reload schema';
