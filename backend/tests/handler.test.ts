// Run: node --experimental-strip-types --test backend/tests/handler.test.ts
import { test } from "node:test";
import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import {
  classifyOrs, DEFAULT_BOUNDS, handle, parseOrsGeoJson,
  type Deps, type QuotaDecision, type RouteResult, type UpstreamOutcome,
} from "../supabase/functions/walk-route/handler.ts";

const ORIGIN = { lat: 14.6300, lon: 121.0400 };
const CAMPUS = { lat: 14.6357, lon: 121.0395 };
const ROUTE: RouteResult = { distanceMetres: 700, durationSeconds: 504, points: [[14.63, 121.04], [14.6357, 121.0395]] };

function makeDeps(over: Partial<Deps> = {}) {
  const calls = { upstream: 0, quota: [] as boolean[], cachePut: 0 };
  const cache = new Map<string, RouteResult>();
  const deps: Deps = {
    verifyUser: async (t) => (t === "good" ? "user-1" : null),
    consumeQuota: async (_u, upstream): Promise<QuotaDecision> => { calls.quota.push(upstream); return { allowed: true }; },
    cacheGet: async (k) => cache.get(k) ?? null,
    cachePut: async (k, r) => { calls.cachePut++; cache.set(k, r); },
    fetchWalk: async (): Promise<UpstreamOutcome> => { calls.upstream++; return { kind: "ok", route: ROUTE }; },
    sha256Hex: async (s) => createHash("sha256").update(s).digest("hex"),
    config: { configured: true, maxStraightLineKm: 8, bounds: DEFAULT_BOUNDS },
    ...over,
  };
  return { deps, calls };
}

const req = (body: unknown, token = "good", method = "POST") =>
  new Request("https://x/functions/v1/walk-route", {
    method,
    headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
    body: method === "POST" ? JSON.stringify(body) : undefined,
  });

test("returns a route and caches it; second call is a cache hit without upstream quota", async () => {
  const { deps, calls } = makeDeps();
  const a = await handle(req({ from: ORIGIN, to: CAMPUS }), deps);
  assert.equal(a.status, 200);
  const body = await a.json();
  assert.equal(body.distanceMetres, 700);
  assert.equal(body.cached, false);
  const b = await handle(req({ from: ORIGIN, to: CAMPUS }), deps);
  assert.equal((await b.json()).cached, true);
  assert.equal(calls.upstream, 1);
  assert.deepEqual(calls.quota, [true, false]);
});

test("rejects missing or invalid sessions", async () => {
  const { deps } = makeDeps();
  assert.equal((await handle(req({ from: ORIGIN, to: CAMPUS }, ""), deps)).status, 401);
  assert.equal((await handle(req({ from: ORIGIN, to: CAMPUS }, "bad"), deps)).status, 401);
});

test("validates body, area and distance", async () => {
  const { deps, calls } = makeDeps();
  assert.equal((await handle(req({ from: ORIGIN }), deps)).status, 400);
  assert.equal((await handle(req({ from: { lat: "1", lon: 2 }, to: CAMPUS }), deps)).status, 400);
  assert.equal((await handle(req({ from: { lat: 35.68, lon: 139.76 }, to: CAMPUS }), deps)).status, 422);
  const far = await handle(req({ from: { lat: 14.40, lon: 121.0 }, to: CAMPUS }), deps);
  assert.equal(far.status, 422);
  assert.equal((await far.json()).error, "too_far");
  assert.equal((await handle(req(null, "good", "GET"), deps)).status, 405);
  assert.equal(calls.upstream, 0);
});

test("per-device limit returns 429 with Retry-After and never calls upstream", async () => {
  const { deps, calls } = makeDeps({
    consumeQuota: async () => ({ allowed: false, limit: "user_minute", scope: "user", retryAfter: 42 }),
  });
  const res = await handle(req({ from: ORIGIN, to: CAMPUS }), deps);
  assert.equal(res.status, 429);
  assert.equal(res.headers.get("Retry-After"), "42");
  assert.equal((await res.json()).error, "rate_limited");
  assert.equal(calls.upstream, 0);
});

test("global limit returns 503 service_busy", async () => {
  const { deps } = makeDeps({
    consumeQuota: async () => ({ allowed: false, limit: "global_day", scope: "global", retryAfter: 3600 }),
  });
  const res = await handle(req({ from: ORIGIN, to: CAMPUS }), deps);
  assert.equal(res.status, 503);
  assert.equal((await res.json()).error, "service_busy");
});

test("upstream outcomes map to stable error codes", async () => {
  for (const [outcome, status, code] of [
    [{ kind: "no_route" }, 422, "no_route"],
    [{ kind: "quota" }, 503, "service_busy"],
    [{ kind: "error", status: 500 }, 502, "upstream_error"],
  ] as const) {
    const { deps, calls } = makeDeps({ fetchWalk: async () => outcome as UpstreamOutcome });
    const res = await handle(req({ from: ORIGIN, to: CAMPUS }), deps);
    assert.equal(res.status, status);
    assert.equal((await res.json()).error, code);
    assert.equal(calls.cachePut, 0);
  }
});

test("missing ORS key reports misconfigured", async () => {
  const { deps } = makeDeps({ config: { configured: false, maxStraightLineKm: 8, bounds: DEFAULT_BOUNDS } });
  assert.equal((await handle(req({ from: ORIGIN, to: CAMPUS }), deps)).status, 503);
});

test("near-identical points skip upstream", async () => {
  const { deps, calls } = makeDeps();
  const res = await handle(req({ from: ORIGIN, to: { lat: ORIGIN.lat + 0.00001, lon: ORIGIN.lon } }), deps);
  assert.equal(res.status, 200);
  assert.equal(calls.upstream, 0);
});

test("ORS parsing and classification", () => {
  const geo = JSON.stringify({ features: [{ properties: { summary: { distance: 812.3, duration: 585 } },
    geometry: { coordinates: [[121.04, 14.63], [121.0395, 14.6357]] } }] });
  const parsed = parseOrsGeoJson(geo)!;
  assert.equal(parsed.distanceMetres, 812.3);
  assert.deepEqual(parsed.points[0], [14.63, 121.04]);
  assert.equal(classifyOrs(200, "{}").kind, "error");
  assert.equal(classifyOrs(403, "").kind, "quota");
  assert.equal(classifyOrs(429, "").kind, "quota");
  assert.equal(classifyOrs(404, JSON.stringify({ error: { code: 2010 } })).kind, "no_route");
  assert.equal(classifyOrs(500, "").kind, "error");
});
