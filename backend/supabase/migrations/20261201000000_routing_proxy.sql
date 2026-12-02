-- OnTheGo routing proxy: quotas, short-lived route cache.
-- Tables live in a private schema that is NOT exposed through the Data API.
-- Only the edge function (service_role) can call the RPCs below.

create schema if not exists routing_private;
revoke all on schema routing_private from public, anon, authenticated;

-- Quota definitions. Edit rows to tune limits without redeploying.
-- scope 'user'   : counted per anonymous device session (every request, cache hits included)
-- scope 'global' : counted once per upstream openrouteservice call (cache misses only)
-- Set max_hits = 0 on the global rows to pause all upstream routing (kill switch).
create table if not exists routing_private.limits (
  name           text primary key,
  scope          text not null check (scope in ('user', 'global')),
  window_seconds integer not null check (window_seconds > 0),
  max_hits       integer not null check (max_hits >= 0)
);

insert into routing_private.limits (name, scope, window_seconds, max_hits) values
  ('user_minute',   'user',      60,   25),   -- one full commute search uses up to 11 requests
  ('user_hour',     'user',    3600,  120),
  ('user_day',      'user',   86400,  300),
  ('global_minute', 'global',    60,   36),   -- openrouteservice Standard plan: 40 / minute
  ('global_day',    'global', 86400, 1800)    -- openrouteservice Standard plan: 2,000 / day
on conflict (name) do nothing;

create table if not exists routing_private.usage (
  bucket       text not null,
  window_start timestamptz not null,
  hits         integer not null default 0,
  primary key (bucket, window_start)
);

-- Cache keys are SHA-256 hashes of rounded coordinates; rows expire after a few minutes.
create table if not exists routing_private.route_cache (
  key        text primary key,
  payload    jsonb not null,
  expires_at timestamptz not null
);
create index if not exists route_cache_expires_idx on routing_private.route_cache (expires_at);

alter table routing_private.limits      enable row level security;
alter table routing_private.usage       enable row level security;
alter table routing_private.route_cache enable row level security;

-- Atomically consume quota. Returns {"allowed":true} or
-- {"allowed":false,"limit":"user_minute","scope":"user","retry_after":42}.
create or replace function public.routing_consume(p_user uuid, p_upstream boolean)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  r        record;
  v_now    timestamptz := now();
  v_start  timestamptz;
  v_hits   integer;
  v_name   text;
  v_scope  text;
  v_retry  text;
begin
  if p_user is null then
    return jsonb_build_object('allowed', false, 'limit', 'no_user', 'scope', 'user', 'retry_after', 0);
  end if;

  begin
    for r in
      select * from routing_private.limits
      where scope = 'user' or (p_upstream and scope = 'global')
      order by case scope when 'user' then 0 else 1 end, window_seconds
    loop
      v_start := to_timestamp(floor(extract(epoch from v_now) / r.window_seconds) * r.window_seconds);
      insert into routing_private.usage (bucket, window_start, hits)
      values (case when r.scope = 'user' then r.name || ':' || p_user::text else r.name end, v_start, 1)
      on conflict (bucket, window_start)
        do update set hits = routing_private.usage.hits + 1
      returning hits into v_hits;

      if v_hits > r.max_hits then
        raise exception using
          errcode = 'P0001',
          message = r.name,
          detail  = greatest(1, ceil(extract(epoch from (v_start + make_interval(secs => r.window_seconds) - v_now))))::int::text,
          hint    = r.scope;
      end if;
    end loop;
  exception when sqlstate 'P0001' then
    -- The inner block is a subtransaction: every increment above is rolled back.
    get stacked diagnostics v_name = message_text, v_retry = pg_exception_detail, v_scope = pg_exception_hint;
    return jsonb_build_object('allowed', false, 'limit', v_name, 'scope', v_scope, 'retry_after', v_retry::int);
  end;

  -- Opportunistic housekeeping (about 2% of calls).
  if random() < 0.02 then
    delete from routing_private.usage where window_start < v_now - interval '2 days';
    delete from routing_private.route_cache where expires_at < v_now;
  end if;

  return jsonb_build_object('allowed', true);
end;
$$;

create or replace function public.routing_cache_get(p_key text)
returns jsonb
language sql
security definer
set search_path = ''
as $$
  select payload from routing_private.route_cache where key = p_key and expires_at > now();
$$;

create or replace function public.routing_cache_put(p_key text, p_payload jsonb, p_ttl_seconds integer)
returns void
language sql
security definer
set search_path = ''
as $$
  insert into routing_private.route_cache (key, payload, expires_at)
  values (p_key, p_payload, now() + make_interval(secs => greatest(1, least(p_ttl_seconds, 3600))))
  on conflict (key) do update set payload = excluded.payload, expires_at = excluded.expires_at;
$$;

-- Usage overview for the project owner (SQL editor only).
create or replace view routing_private.usage_today as
  select bucket, window_start, hits
  from routing_private.usage
  where window_start >= now() - interval '1 day'
  order by window_start desc, hits desc;

revoke all on function public.routing_consume(uuid, boolean)            from public, anon, authenticated;
revoke all on function public.routing_cache_get(text)                   from public, anon, authenticated;
revoke all on function public.routing_cache_put(text, jsonb, integer)   from public, anon, authenticated;
grant execute on function public.routing_consume(uuid, boolean)          to service_role;
grant execute on function public.routing_cache_get(text)                 to service_role;
grant execute on function public.routing_cache_put(text, jsonb, integer) to service_role;
