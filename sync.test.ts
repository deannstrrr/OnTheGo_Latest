// Run: node --experimental-strip-types --test backend/tests/sync.test.ts
import { test } from "node:test";
import assert from "node:assert/strict";
import { createVerify, generateKeyPairSync } from "node:crypto";
import { captionFor, type DriveImage, kindOf, planSync, rowFor, slugify } from "../supabase/functions/sync-reference-images/plan.ts";
import { collectImages, signedJwt } from "../supabase/functions/sync-reference-images/google.ts";
import { KNOWN_KEYS } from "../supabase/functions/sync-reference-images/places.ts";

const img = (over: Partial<DriveImage> = {}): DriveImage => ({
  id: "f1", name: "Kamuning stairs.jpg", mimeType: "image/jpeg", md5: "aaa", size: 1000,
  kind: "stations", placeFolder: "MRT-3 GMA-Kamuning", ...over,
});

test("slugify matches the app's folder names", () => {
  assert.equal(slugify("MRT-3 GMA-Kamuning"), "mrt-3-gma-kamuning");
  assert.equal(slugify("Cubao (Araneta City)"), "cubao-araneta-city");
  assert.equal(slugify("QC Hall – Muñoz"), "qc-hall-munoz");
  assert.equal(slugify("  LRT-1 Fernando Poe Jr. "), "lrt-1-fernando-poe-jr");
  assert.ok(KNOWN_KEYS.has(`stations/${slugify("mrt 3 gma kamuning")}`), "spaces instead of dashes still match");
});

test("category folder names are forgiving", () => {
  assert.equal(kindOf("Stations"), "stations");
  assert.equal(kindOf("Bus Stops"), "bus-stops");
  assert.equal(kindOf("campus"), "campuses");
  assert.equal(kindOf("Random"), null);
});

test("rows get stable keys, paths and captions", () => {
  const row = rowFor(img({ description: "Use the north stairs" }));
  assert.equal(row.place_key, "stations/mrt-3-gma-kamuning");
  assert.equal(row.storage_path, "stations/mrt-3-gma-kamuning/f1.jpg");
  assert.equal(row.caption, "Use the north stairs");
  assert.equal(captionFor({ name: "jeep_sign-front.png" }), "jeep sign front");
});

test("plan uploads new, skips unchanged, updates captions, deletes removed", () => {
  const existing = [
    { drive_file_id: "same", md5: "m", storage_path: "stations/mrt-3-gma-kamuning/same.jpg", caption: "Kamuning stairs", place_key: "stations/mrt-3-gma-kamuning" },
    { drive_file_id: "cap", md5: "m", storage_path: "stations/mrt-3-gma-kamuning/cap.jpg", caption: "old", place_key: "stations/mrt-3-gma-kamuning" },
    { drive_file_id: "gone", md5: "m", storage_path: "routes/x/gone.jpg", caption: "", place_key: "routes/x" },
  ];
  const plan = planSync([img({ id: "new" }), img({ id: "same", md5: "m" }), img({ id: "cap", md5: "m", description: "new caption" })], existing, 10);
  assert.deepEqual(plan.uploads.map((u) => u.image.id), ["new"]);
  assert.equal(plan.unchanged, 1);
  assert.deepEqual(plan.metadataOnly.map((r) => r.caption), ["new caption"]);
  assert.deepEqual(plan.deletes.map((r) => r.drive_file_id), ["gone"]);
});

test("moving a photo to another folder re-uploads and removes the old object", () => {
  const existing = [{ drive_file_id: "f1", md5: "aaa", storage_path: "stations/old/f1.jpg", caption: "Kamuning stairs", place_key: "stations/old" }];
  const plan = planSync([img()], existing, 10);
  assert.equal(plan.uploads[0].replacesPath, "stations/old/f1.jpg");
});

test("skips unsupported, oversized photos and defers beyond the per-run limit", () => {
  const plan = planSync([
    img({ id: "h", name: "a.heic", mimeType: "image/heic" }),
    img({ id: "big", size: 20 * 1024 * 1024 }),
    img({ id: "1" }), img({ id: "2" }), img({ id: "3" }),
  ], [{ drive_file_id: "3", md5: "old", storage_path: "stations/mrt-3-gma-kamuning/3.jpg", caption: "", place_key: "stations/mrt-3-gma-kamuning" }], 2);
  assert.equal(plan.skipped.length, 2);
  assert.match(plan.skipped[0].reason, /JPG/);
  assert.equal(plan.uploads.length, 2);
  assert.equal(plan.deferred, 1);
  assert.equal(plan.deletes.length, 0, "deferred photo keeps its old row");
});

test("service-account JWT is a valid RS256 signature", async () => {
  const { privateKey, publicKey } = generateKeyPairSync("rsa", { modulusLength: 2048 });
  const pem = privateKey.export({ type: "pkcs8", format: "pem" }).toString();
  const jwt = await signedJwt({ client_email: "sync@demo.iam.gserviceaccount.com", private_key: pem }, "scope-x", 1000);
  const [h, c, s] = jwt.split(".");
  const claims = JSON.parse(Buffer.from(c, "base64url").toString());
  assert.equal(claims.iss, "sync@demo.iam.gserviceaccount.com");
  assert.equal(claims.exp, 4600);
  const ok = createVerify("RSA-SHA256").update(`${h}.${c}`).verify(publicKey, Buffer.from(s, "base64url"));
  assert.ok(ok);
});

test("collectImages walks root → category → place → photos", async () => {
  const FOLDER = "application/vnd.google-apps.folder";
  const tree: Record<string, unknown[]> = {
    root: [{ id: "st", name: "Stations", mimeType: FOLDER }, { id: "misc", name: "Old stuff", mimeType: FOLDER }, { id: "loose", name: "x.jpg", mimeType: "image/jpeg" }],
    st: [{ id: "gma", name: "MRT-3 GMA-Kamuning", mimeType: FOLDER }],
    gma: [{ id: "p1", name: "entrance.jpg", mimeType: "image/jpeg", md5Checksum: "z", size: "2048", imageMediaMetadata: { width: 800, height: 600 } }],
  };
  const fakeFetch = (async (url: string) => {
    const parent = /'([^']+)' in parents/.exec(decodeURIComponent(new URL(url).searchParams.get("q")!))![1];
    return new Response(JSON.stringify({ files: tree[parent] ?? [] }), { status: 200 });
  }) as typeof fetch;
  const out = await collectImages("t", "root", fakeFetch);
  assert.equal(out.images.length, 1);
  assert.equal(out.images[0].kind, "stations");
  assert.equal(out.images[0].width, 800);
  assert.equal(out.images[0].size, 2048);
  assert.deepEqual(out.ignoredFolders, ["Old stuff"]);
  assert.deepEqual(out.looseFiles, ["x.jpg"]);
});
