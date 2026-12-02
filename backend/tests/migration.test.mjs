// Exercises the quota SQL in a real Postgres (PGlite).
// Run from a folder with @electric-sql/pglite installed:
//   node migration.test.mjs /path/to/20261201000000_routing_proxy.sql
import { PGlite } from "@electric-sql/pglite";
import { readFileSync } from "node:fs";
import assert from "node:assert/strict";

const sql = readFileSync(process.argv[2], "utf8");
const db = new PGlite();
await db.exec(`create role anon; create role authenticated; create role service_role;`);
await db.exec(sql);
// Small limits make the test fast.
await db.exec(`update routing_private.limits set max_hits = 3 where name = 'user_minute';
               update routing_private.limits set max_hits = 5 where name = 'global_minute';`);

const u1 = "00000000-0000-0000-0000-000000000001";
const u2 = "00000000-0000-0000-0000-000000000002";
const consume = async (u, up) => (await db.query(`select public.routing_consume($1::uuid, $2) as r`, [u, up])).rows[0].r;
const hits = async (bucket) => (await db.query(`select coalesce(sum(hits),0)::int as h from routing_private.usage where bucket = $1`, [bucket])).rows[0].h;

for (let i = 0; i < 3; i++) assert.equal((await consume(u1, true)).allowed, true);
const denied = await consume(u1, true);
assert.equal(denied.allowed, false);
assert.equal(denied.limit, "user_minute");
assert.equal(denied.scope, "user");
assert.ok(denied.retry_after >= 1 && denied.retry_after <= 60);
// Denied call rolled back: user counter stays at 3 and the global counter was not charged.
assert.equal(await hits(`user_minute:${u1}`), 3);
assert.equal(await hits("global_minute"), 3);

// Global cap across devices.
assert.equal((await consume(u2, true)).allowed, true);
assert.equal((await consume(u2, true)).allowed, true);
const busy = await consume(u2, true);
assert.equal(busy.allowed, false);
assert.equal(busy.scope, "global");
assert.equal(await hits(`user_minute:${u2}`), 2, "user increment rolled back with the global denial");

// Cache hits (upstream=false) skip global buckets.
await db.exec(`update routing_private.limits set max_hits = 10 where name = 'user_minute'`);
assert.equal((await consume(u2, false)).allowed, true);

// Kill switch.
await db.exec(`update routing_private.limits set max_hits = 0 where scope = 'global'`);
assert.equal((await consume(u2, true)).allowed, false);

// Cache round trip and expiry.
await db.query(`select public.routing_cache_put('k', '{"distanceMetres":1}'::jsonb, 60)`);
assert.deepEqual((await db.query(`select public.routing_cache_get('k') as p`)).rows[0].p, { distanceMetres: 1 });
await db.exec(`update routing_private.route_cache set expires_at = now() - interval '1 second'`);
assert.equal((await db.query(`select public.routing_cache_get('k') as p`)).rows[0].p, null);

// Clients cannot call the RPCs.
await db.exec(`set role anon`);
await assert.rejects(() => db.query(`select public.routing_consume($1::uuid, true)`, [u1]));
console.log("migration checks passed");
