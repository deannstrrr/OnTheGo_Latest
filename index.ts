// Supabase Edge Function: walk-route
// Holds the openrouteservice key server-side. The Android app never sees it.
//
// Required secret:  ORS_API_KEY          (supabase secrets set ORS_API_KEY=...)
// Optional secrets: ROUTE_CACHE_SECONDS  (default 900, 0 disables the cache)
//                   MAX_WALK_KM          (default 8)
// Auto-provided:    SUPABASE_URL, SUPABASE_SERVICE_ROLE_KEY

import { createClient } from "npm:@supabase/supabase-js@2";
import { classifyOrs, DEFAULT_BOUNDS, handle, type QuotaDecision, type RouteResult } from "./handler.ts";

const ORS_KEY = Deno.env.get("ORS_API_KEY") ?? "";
const CACHE_SECONDS = Number(Deno.env.get("ROUTE_CACHE_SECONDS") ?? "900");
const MAX_WALK_KM = Number(Deno.env.get("MAX_WALK_KM") ?? "8");

const admin = createClient(
  Deno.env.get("SUPABASE_URL") ?? "",
  Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "",
  { auth: { persistSession: false, autoRefreshToken: false } },
);

async function verifyUser(token: string): Promise<string | null> {
  // getClaims verifies locally against the project's JWKS when asymmetric signing keys are in use
  // and falls back to the Auth server otherwise.
  // deno-lint-ignore no-explicit-any
  const auth: any = admin.auth;
  if (typeof auth.getClaims === "function") {
    const { data, error } = await auth.getClaims(token);
    const sub = data?.claims?.sub;
    if (!error && typeof sub === "string" && data?.claims?.role === "authenticated") return sub;
    return null;
  }
  const { data, error } = await admin.auth.getUser(token);
  return error ? null : data.user?.id ?? null;
}

async function consumeQuota(userId: string, upstream: boolean): Promise<QuotaDecision> {
  const { data, error } = await admin.rpc("routing_consume", { p_user: userId, p_upstream: upstream });
  if (error || !data) {
    console.error("quota rpc failed", error?.message);
    // Fail closed: never call the paid/limited upstream when quota state is unknown.
    return { allowed: false, limit: "quota_unavailable", scope: "global", retryAfter: 60 };
  }
  if (data.allowed) return { allowed: true };
  return { allowed: false, limit: data.limit, scope: data.scope, retryAfter: data.retry_after ?? 60 };
}

async function cacheGet(key: string): Promise<RouteResult | null> {
  if (CACHE_SECONDS <= 0) return null;
  const { data } = await admin.rpc("routing_cache_get", { p_key: key });
  return (data as RouteResult | null) ?? null;
}

async function cachePut(key: string, route: RouteResult): Promise<void> {
  if (CACHE_SECONDS <= 0) return;
  await admin.rpc("routing_cache_put", { p_key: key, p_payload: route, p_ttl_seconds: CACHE_SECONDS });
}

async function fetchWalk(from: { lat: number; lon: number }, to: { lat: number; lon: number }) {
  const url = "https://api.heigit.org/openrouteservice/v2/directions/foot-walking" +
    `?start=${from.lon},${from.lat}&end=${to.lon},${to.lat}`;
  const res = await fetch(url, {
    headers: { Authorization: ORS_KEY, Accept: "application/geo+json" },
    redirect: "manual",
    signal: AbortSignal.timeout(15000),
  });
  const text = await res.text();
  if (res.status !== 200) console.warn("ors status", res.status); // never log coordinates
  return classifyOrs(res.status, text);
}

async function sha256Hex(text: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

Deno.serve((req) =>
  handle(req, {
    verifyUser,
    consumeQuota,
    cacheGet,
    cachePut,
    fetchWalk,
    sha256Hex,
    config: { configured: ORS_KEY.length > 0, maxStraightLineKm: MAX_WALK_KM, bounds: DEFAULT_BOUNDS },
  })
);
