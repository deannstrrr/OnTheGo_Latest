// Supabase Edge Function: sync-reference-images
// Copies photos from a shared Google Drive folder into the private 'reference-images' bucket
// and the public.reference_images table. Safe to run repeatedly: unchanged photos are skipped.
//
// Secrets: GOOGLE_SERVICE_ACCOUNT_JSON  (whole JSON key file of the service account)
//          DRIVE_FOLDER_ID              (id from the folder URL: drive.google.com/drive/folders/<id>)
//          SYNC_SECRET                  (any long random string; callers send it as x-sync-secret)
// Optional: SYNC_MAX_UPLOADS (default 40 per run)
// Call:    POST /functions/v1/sync-reference-images   with header  x-sync-secret: <SYNC_SECRET>
//          add ?dry_run=1 to see what would change without copying anything.

import { createClient } from "npm:@supabase/supabase-js@2";
import { accessToken, collectImages, download, parseServiceAccount } from "./google.ts";
import { type ExistingRow, planSync, slugify } from "./plan.ts";
import { KNOWN_KEYS } from "./places.ts";

const BUCKET = "reference-images";
const admin = createClient(Deno.env.get("SUPABASE_URL") ?? "", Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "", {
  auth: { persistSession: false, autoRefreshToken: false },
});

function json(status: number, body: unknown) {
  return new Response(JSON.stringify(body, null, 2), { status, headers: { "Content-Type": "application/json", "Cache-Control": "no-store" } });
}

function sameSecret(a: string, b: string): boolean {
  if (!a || !b || a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

Deno.serve(async (req) => {
  if (req.method !== "POST") return json(405, { error: "Use POST." });
  if (!sameSecret(req.headers.get("x-sync-secret") ?? "", Deno.env.get("SYNC_SECRET") ?? "")) {
    return json(401, { error: "Missing or wrong x-sync-secret." });
  }
  const saJson = Deno.env.get("GOOGLE_SERVICE_ACCOUNT_JSON");
  const folderId = Deno.env.get("DRIVE_FOLDER_ID");
  if (!saJson || !folderId) return json(503, { error: "Set GOOGLE_SERVICE_ACCOUNT_JSON and DRIVE_FOLDER_ID secrets first." });
  const dryRun = new URL(req.url).searchParams.get("dry_run") === "1";
  const maxUploads = Number(Deno.env.get("SYNC_MAX_UPLOADS") ?? "40");

  try {
    const sa = parseServiceAccount(saJson);
    const token = await accessToken(sa);
    const collected = await collectImages(token, folderId);

    const { data: existing, error: readError } = await admin
      .from("reference_images")
      .select("drive_file_id, md5, storage_path, caption, place_key");
    if (readError) throw new Error(`Could not read reference_images: ${readError.message}`);

    const plan = planSync(collected.images, (existing ?? []) as ExistingRow[], maxUploads);
    const failures: { name: string; error: string }[] = [];
    let uploaded = 0;

    if (!dryRun) {
      for (const { image, row, replacesPath } of plan.uploads) {
        try {
          const bytes = await download(token, image.id);
          const { error: upErr } = await admin.storage.from(BUCKET).upload(row.storage_path, bytes, { contentType: row.mime_type, upsert: true, cacheControl: "86400" });
          if (upErr) throw new Error(upErr.message);
          const { error: rowErr } = await admin.from("reference_images").upsert({ ...row, synced_at: new Date().toISOString() });
          if (rowErr) throw new Error(rowErr.message);
          if (replacesPath) await admin.storage.from(BUCKET).remove([replacesPath]);
          uploaded++;
        } catch (e) {
          failures.push({ name: `${image.kind}/${image.placeFolder}/${image.name}`, error: String((e as Error).message ?? e) });
        }
      }
      for (const row of plan.metadataOnly) {
        const { error } = await admin.from("reference_images").update({ caption: row.caption, place_key: row.place_key, sort_name: row.sort_name }).eq("drive_file_id", row.drive_file_id);
        if (error) failures.push({ name: row.storage_path, error: error.message });
      }
      if (plan.deletes.length) {
        await admin.storage.from(BUCKET).remove(plan.deletes.map((r) => r.storage_path));
        await admin.from("reference_images").delete().in("drive_file_id", plan.deletes.map((r) => r.drive_file_id));
      }
    }

    const placesInDrive = [...new Set(collected.images.map((i) => `${i.kind}/${i.placeFolder}`))];
    const unknownPlaces = [...new Set(collected.images.map((i) => `${i.kind}/${slugify(i.placeFolder)}`))]
      .filter((k) => !KNOWN_KEYS.has(k));

    const summary = {
      dryRun,
      photosInDrive: collected.images.length,
      placesInDrive: placesInDrive.length,
      uploaded: dryRun ? 0 : uploaded,
      wouldUpload: dryRun ? plan.uploads.length : undefined,
      captionUpdates: plan.metadataOnly.length,
      removed: dryRun ? 0 : plan.deletes.length,
      wouldRemove: dryRun ? plan.deletes.length : undefined,
      unchanged: plan.unchanged,
      remainingForNextRun: plan.deferred,
      skipped: plan.skipped,
      failures,
      unknownPlaceFolders: unknownPlaces,
      ignoredFolders: collected.ignoredFolders,
      filesOutsidePlaceFolders: collected.looseFiles,
    };
    if (!dryRun) await admin.from("reference_sync_log").insert({ summary }).then(() => undefined, () => undefined);
    return json(failures.length ? 207 : 200, summary);
  } catch (e) {
    console.error("sync failed", (e as Error).message);
    return json(502, { error: String((e as Error).message ?? e) });
  }
});
