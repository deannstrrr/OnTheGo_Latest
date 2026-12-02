// Platform-independent request handler for the OnTheGo walking-route proxy.
// index.ts wires it to Supabase (auth, quotas, cache) and openrouteservice.
// Kept free of Deno/npm imports so it can be unit-tested with plain Node.

export interface LatLon { lat: number; lon: number }

export interface RouteResult {
  distanceMetres: number;
  durationSeconds: number;
  points: [number, number][]; // [lat, lon]
}

export type QuotaDecision =
  | { allowed: true }
  | { allowed: false; limit: string; scope: "user" | "global"; retryAfter: number };

export type UpstreamOutcome =
  | { kind: "ok"; route: RouteResult }
  | { kind: "no_route" }
  | { kind: "quota" }
  | { kind: "error"; status: number };

export interface Deps {
  /** Returns the authenticated user id for a bearer token, or null. */
  verifyUser(token: string): Promise<string | null>;
  consumeQuota(userId: string, upstream: boolean): Promise<QuotaDecision>;
  cacheGet(key: string): Promise<RouteResult | null>;
  cachePut(key: string, route: RouteResult): Promise<void>;
  fetchWalk(from: LatLon, to: LatLon): Promise<UpstreamOutcome>;
  sha256Hex(text: string): Promise<string>;
  config: {
    configured: boolean;     // false when ORS_API_KEY is missing
    maxStraightLineKm: number;
    bounds: { minLat: number; maxLat: number; minLon: number; maxLon: number };
  };
}

// Greater Metro Manila. Generous on purpose: the walk legs reach stations and bus stops outside QC.
export const DEFAULT_BOUNDS = { minLat: 14.30, maxLat: 14.85, minLon: 120.85, maxLon: 121.25 };

const MAX_BODY_BYTES = 1024;

export function json(status: number, body: unknown, extra: Record<string, string> = {}): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store", ...extra },
  });
}

function problem(status: number, error: string, message: string, retryAfter?: number): Response {
  const body: Record<string, unknown> = { error, message };
  const headers: Record<string, string> = {};
  if (retryAfter !== undefined) {
    body.retryAfterSeconds = retryAfter;
    headers["Retry-After"] = String(retryAfter);
  }
  return json(status, body, headers);
}

export function haversineMetres(a: LatLon, b: LatLon): number {
  const r = (d: number) => (d * Math.PI) / 180;
  const h = Math.sin(r(b.lat - a.lat) / 2) ** 2 +
    Math.cos(r(a.lat)) * Math.cos(r(b.lat)) * Math.sin(r(b.lon - a.lon) / 2) ** 2;
  return 12742000 * Math.asin(Math.sqrt(Math.min(1, Math.max(0, h))));
}

function readPoint(value: unknown): LatLon | null {
  if (typeof value !== "object" || value === null) return null;
  const { lat, lon } = value as Record<string, unknown>;
  if (typeof lat !== "number" || typeof lon !== "number") return null;
  if (!Number.isFinite(lat) || !Number.isFinite(lon)) return null;
  if (lat < -90 || lat > 90 || lon < -180 || lon > 180) return null;
  return { lat, lon };
}

const round5 = (n: number) => Math.round(n * 1e5) / 1e5; // ~1.1 m

export function cacheKeyInput(from: LatLon, to: LatLon): string {
  return `foot-walking|${round5(from.lat)},${round5(from.lon)}|${round5(to.lat)},${round5(to.lon)}`;
}

export async function handle(req: Request, deps: Deps): Promise<Response> {
  if (req.method === "OPTIONS") return new Response(null, { status: 204 });
  if (req.method !== "POST") return problem(405, "method_not_allowed", "Use POST.");
  if (!deps.config.configured) return problem(503, "misconfigured", "Routing service is not configured.");

  const auth = req.headers.get("Authorization") ?? "";
  const token = auth.startsWith("Bearer ") ? auth.slice(7).trim() : "";
  if (!token) return problem(401, "unauthorized", "Missing session.");
  const userId = await deps.verifyUser(token).catch(() => null);
  if (!userId) return problem(401, "unauthorized", "Session expired or invalid.");

  const raw = await req.text();
  if (raw.length > MAX_BODY_BYTES) return problem(413, "bad_request", "Request too large.");
  let body: Record<string, unknown>;
  try {
    body = JSON.parse(raw);
  } catch {
    return problem(400, "bad_request", "Body must be JSON.");
  }
  const from = readPoint(body?.from);
  const to = readPoint(body?.to);
  if (!from || !to) return problem(400, "bad_request", "Expected {from:{lat,lon}, to:{lat,lon}}.");

  const b = deps.config.bounds;
  const inside = (p: LatLon) => p.lat >= b.minLat && p.lat <= b.maxLat && p.lon >= b.minLon && p.lon <= b.maxLon;
  if (!inside(from) || !inside(to)) return problem(422, "out_of_area", "OnTheGo routes within Metro Manila only.");

  const straight = haversineMetres(from, to);
  if (straight > deps.config.maxStraightLineKm * 1000) {
    return problem(422, "too_far", "Walking leg is too long to estimate.");
  }

  // Practically the same point: no upstream call needed.
  if (straight < 8) {
    const decision = await deps.consumeQuota(userId, false);
    if (!decision.allowed) return quotaProblem(decision);
    return json(200, {
      distanceMetres: Math.round(straight),
      durationSeconds: Math.round(straight / 1.3),
      points: [[from.lat, from.lon], [to.lat, to.lon]],
      cached: false,
    });
  }

  const key = await deps.sha256Hex(cacheKeyInput(from, to));
  const cached = await deps.cacheGet(key).catch(() => null);

  const decision = await deps.consumeQuota(userId, cached === null);
  if (!decision.allowed) return quotaProblem(decision);

  if (cached) return json(200, { ...cached, cached: true });

  const outcome = await deps.fetchWalk(from, to).catch(() => ({ kind: "error", status: 0 }) as UpstreamOutcome);
  switch (outcome.kind) {
    case "ok":
      await deps.cachePut(key, outcome.route).catch(() => undefined);
      return json(200, { ...outcome.route, cached: false });
    case "no_route":
      return problem(422, "no_route", "No walking path found between these points.");
    case "quota":
      return problem(503, "service_busy", "Routing capacity reached. Try again later.", 300);
    default:
      return problem(502, "upstream_error", "Routing provider unavailable.");
  }
}

function quotaProblem(d: Extract<QuotaDecision, { allowed: false }>): Response {
  return d.scope === "user"
    ? problem(429, "rate_limited", "Too many route requests from this device.", d.retryAfter)
    : problem(503, "service_busy", "OnTheGo is busy right now. Try again shortly.", d.retryAfter);
}

/** Parses an openrouteservice GeoJSON directions response. */
export function parseOrsGeoJson(text: string): RouteResult | null {
  try {
    const feature = JSON.parse(text)?.features?.[0];
    const summary = feature?.properties?.summary ?? {};
    const coords: unknown = feature?.geometry?.coordinates;
    if (!Array.isArray(coords) || coords.length < 2) return null;
    const points: [number, number][] = [];
    for (const c of coords) {
      if (!Array.isArray(c) || typeof c[0] !== "number" || typeof c[1] !== "number") return null;
      points.push([round5(c[1]), round5(c[0])]);
    }
    // ORS omits distance/duration when both are 0.
    const distance = typeof summary.distance === "number" ? summary.distance : 0;
    const duration = typeof summary.duration === "number" ? summary.duration : 0;
    if (!Number.isFinite(distance) || !Number.isFinite(duration) || distance < 0 || duration < 0) return null;
    return { distanceMetres: distance, durationSeconds: duration, points };
  } catch {
    return null;
  }
}

/** Maps an ORS HTTP status (+ body) to an outcome. */
export function classifyOrs(status: number, text: string): UpstreamOutcome {
  if (status === 200) {
    const route = parseOrsGeoJson(text);
    return route ? { kind: "ok", route } : { kind: "error", status };
  }
  if (status === 403 || status === 429) return { kind: "quota" };
  if (status === 404 || status === 400) {
    // 2009/2010/2004: route not found / point not routable / distance limit.
    try {
      const code = JSON.parse(text)?.error?.code;
      if ([2004, 2009, 2010].includes(code)) return { kind: "no_route" };
    } catch { /* fall through */ }
  }
  return { kind: "error", status };
}
