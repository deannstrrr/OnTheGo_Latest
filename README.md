# OnTheGo routing backend

The Android app no longer asks users for an openrouteservice (ORS) API key. All walking-route
requests go through a Supabase Edge Function that holds the key as a server secret.

```
Android app ──(anonymous session JWT)──▶ Edge Function `walk-route` ──(ORS key)──▶ openrouteservice
                                              │
                                              ├─ verifies the session
                                              ├─ validates input (Metro Manila box, ≤ 8 km legs)
                                              ├─ per-device + global quotas (Postgres, atomic)
                                              └─ 15-minute response cache (hashed keys)
```

## Why this design

| Concern | How it's handled |
|---|---|
| Key never on the device | `ORS_API_KEY` lives only in Supabase secrets. The APK contains the Supabase **publishable** key, which is designed to be public. It can't read tables or call the quota functions (they are `service_role` only). |
| Who may call | Each install signs in **anonymously** (no email, password or personal data). The function rejects requests without a valid session. Anonymous sign-ups are rate-limited per IP by Supabase Auth (30/hour in `config.toml`). |
| Usage restrictions | Coordinates must be inside Greater Metro Manila; each leg ≤ 8 km straight-line; body ≤ 1 KB; POST only. |
| Quotas | `routing_private.limits` (editable without redeploying): per device 25/min, 120/hour, 300/day; global 36/min, 1,800/day, just under the ORS Standard plan (40/min, 2,000/day). A denied request is rolled back, so it doesn't use up quota. |
| Billing controls | The ORS Standard plan is free and hard-capped (it returns 403 at the daily limit, never an overage bill). Keep the Supabase project on the Free plan or enable the **Spend Cap** on Pro. Kill switch: `update routing_private.limits set max_hits = 0 where scope = 'global';` |
| Privacy | Coordinates are never logged. Cache keys are SHA-256 hashes; cached rows expire after `ROUTE_CACHE_SECONDS` (default 900, set 0 to disable). Usage rows are deleted after 2 days. |
| Fail closed | If the quota check errors, the function refuses rather than calling ORS. |

## Setup (about 15 minutes)

You need the [Supabase CLI](https://supabase.com/docs/guides/cli) and a free ORS key from
<https://account.heigit.org>. CIIT is an academic institution, so it may also qualify for the ORS
Collaborative plan (10,000/day, 60/min). If approved, raise the global limits to match.

```bash
cd backend
supabase login
supabase link --project-ref <your-project-ref>

# 1. Database: quotas + cache
supabase db push

# 2. Auth: enable anonymous sign-ins (or Dashboard → Authentication → Sign In / Providers → Anonymous)
supabase config push

# 3. Secret: paste your ORS key here yourself. Never commit it.
supabase secrets set ORS_API_KEY=<your-ors-key>

# 4. Deploy the function (it verifies sessions itself)
supabase functions deploy walk-route --no-verify-jwt
```

Then point the app at the project. In the Android project root, create `local.properties`
(already git-ignored by Android Studio) and add:

```
onthego.backendUrl=https://<your-project-ref>.supabase.co
onthego.publishableKey=<Project Settings → API Keys → publishable key (sb_publishable_…) or legacy anon key>
```

Rebuild the app. **Settings → Route search is ready** confirms the configuration.

## Reference photos from Google Drive

Street-sign and jeepney-sign photos are synced from a shared Drive folder by the `sync-reference-images`
function. Setup steps and the folder names: **[DRIVE_PHOTOS.md](DRIVE_PHOTOS.md)**.

## Smoke test with curl

```bash
URL=https://<ref>.supabase.co; KEY=<publishable key>
TOKEN=$(curl -s -X POST "$URL/auth/v1/signup" -H "apikey: $KEY" -H "Content-Type: application/json" -d '{}' | jq -r .access_token)
curl -s -X POST "$URL/functions/v1/walk-route" -H "apikey: $KEY" -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" -d '{"from":{"lat":14.6300,"lon":121.0400},"to":{"lat":14.6357,"lon":121.0395}}' | jq '{distanceMetres, durationSeconds, cached}'
```

## Monitoring

```sql
select * from routing_private.usage_today;            -- counters per bucket
select name, max_hits from routing_private.limits;     -- current limits
```

Function logs: Dashboard → Edge Functions → walk-route → Logs.

## Tests

```bash
node --experimental-strip-types --test backend/tests/handler.test.ts backend/tests/sync.test.ts   # 17 tests
# SQL against real Postgres (PGlite):
npm i @electric-sql/pglite && node backend/tests/migration.test.mjs backend/supabase/migrations/20261201000000_routing_proxy.sql
node backend/tests/reference-images-migration.test.mjs backend/supabase/migrations/20261201000000_routing_proxy.sql backend/supabase/migrations/20261201010000_reference_images.sql
```

## Hardening for a public Play Store release

Anonymous sessions stop casual abuse and the quotas protect the key, but a determined attacker
could script many sign-ups from rotating IPs and use up the shared daily quota (an outage, not a bill).
Before a wide public release, add **Play Integrity** attestation: the app requests an integrity token,
and the function verifies it with Google's `decodeIntegrityToken` API before serving. This needs a Google
Cloud project linked in Play Console, so it was left out of this phase.
