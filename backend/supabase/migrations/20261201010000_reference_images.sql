-- Reference photos (street signs, jeepney signboards, station entrances) synced from Google Drive.
-- The sync function (service_role) writes; signed-in app sessions (including anonymous) read.

create table if not exists public.reference_images (
  drive_file_id text primary key,
  kind          text not null check (kind in ('campuses', 'stations', 'bus-stops', 'routes')),
  place_key     text not null,                 -- e.g. 'stations/mrt-3-gma-kamuning'
  caption       text not null default '',
  storage_path  text not null unique,          -- object path inside the 'reference-images' bucket
  mime_type     text not null,
  width         integer,
  height        integer,
  md5           text,
  sort_name     text not null default '',
  drive_modified_at timestamptz,
  synced_at     timestamptz not null default now()
);
create index if not exists reference_images_place_idx on public.reference_images (place_key, sort_name);

alter table public.reference_images enable row level security;

drop policy if exists "signed-in users read reference images" on public.reference_images;
create policy "signed-in users read reference images"
  on public.reference_images for select
  to authenticated
  using (true);

revoke all on public.reference_images from anon;
grant select on public.reference_images to authenticated;

-- Last sync summaries (owner-only: RLS on, no policies, no client grants; service_role bypasses RLS).
create table if not exists public.reference_sync_log (
  id         bigint generated always as identity primary key,
  ran_at     timestamptz not null default now(),
  summary    jsonb not null
);
alter table public.reference_sync_log enable row level security;
revoke all on public.reference_sync_log from anon, authenticated;

-- Private bucket: images are only served to signed-in app sessions.
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('reference-images', 'reference-images', false, 10485760, array['image/jpeg', 'image/png', 'image/webp'])
on conflict (id) do update
  set public = excluded.public,
      file_size_limit = excluded.file_size_limit,
      allowed_mime_types = excluded.allowed_mime_types;

drop policy if exists "signed-in users read reference image files" on storage.objects;
create policy "signed-in users read reference image files"
  on storage.objects for select
  to authenticated
  using (bucket_id = 'reference-images');
