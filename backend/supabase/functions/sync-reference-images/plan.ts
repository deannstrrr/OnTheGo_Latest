// Folder convention and sync planning for reference photos. No Deno/npm imports (unit-tested in Node).
//
// Drive layout (folder names are case-insensitive; spaces and punctuation are ignored):
//   <root folder shared with the service account>/
//     campuses/   interweave/ glitch-tower/
//     stations/   mrt-3-gma-kamuning/ lrt-2-anonas/ ...
//     bus-stops/  qc-hall-gate-3-nha/ cubao-araneta-city/ ...
//     routes/     puj-candidate-1/ qbus-1/ ...
//   Photos go directly inside a place folder. The Drive file description (optional) becomes the caption.

export const KINDS = ["campuses", "stations", "bus-stops", "routes"] as const;
export type Kind = typeof KINDS[number];

export const ACCEPTED_MIME: Record<string, string> = {
  "image/jpeg": "jpg",
  "image/png": "png",
  "image/webp": "webp",
};
export const MAX_BYTES = 10 * 1024 * 1024;

/** Must match ReferenceKeys.slug() in the Android app. */
export function slugify(text: string): string {
  return text
    .normalize("NFD").replace(/[̀-ͯ]/g, "")
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, "-")
    .replace(/^-+|-+$/g, "");
}

export function kindOf(folderName: string): Kind | null {
  const slug = slugify(folderName);
  const aliases: Record<string, Kind> = {
    campuses: "campuses", campus: "campuses",
    stations: "stations", station: "stations",
    "bus-stops": "bus-stops", "bus-stop": "bus-stops", busstops: "bus-stops",
    routes: "routes", route: "routes",
  };
  return aliases[slug] ?? null;
}

export interface DriveImage {
  id: string;
  name: string;
  mimeType: string;
  md5?: string;
  size?: number;
  modifiedTime?: string;
  description?: string;
  width?: number;
  height?: number;
  kind: Kind;
  placeFolder: string; // raw Drive folder name
}

export interface ExistingRow {
  drive_file_id: string;
  md5: string | null;
  storage_path: string;
  caption: string;
  place_key: string;
}

export interface ImageRow {
  drive_file_id: string;
  kind: Kind;
  place_key: string;
  caption: string;
  storage_path: string;
  mime_type: string;
  width: number | null;
  height: number | null;
  md5: string | null;
  sort_name: string;
  drive_modified_at: string | null;
}

export function captionFor(img: Pick<DriveImage, "name" | "description">): string {
  const description = img.description?.trim();
  if (description) return description.slice(0, 200);
  return img.name.replace(/\.[^.]+$/, "").replace(/[_-]+/g, " ").trim().slice(0, 200);
}

export function rowFor(img: DriveImage): ImageRow {
  const place = slugify(img.placeFolder);
  return {
    drive_file_id: img.id,
    kind: img.kind,
    place_key: `${img.kind}/${place}`,
    caption: captionFor(img),
    storage_path: `${img.kind}/${place}/${img.id}.${ACCEPTED_MIME[img.mimeType]}`,
    mime_type: img.mimeType,
    width: img.width ?? null,
    height: img.height ?? null,
    md5: img.md5 ?? null,
    sort_name: img.name.toLowerCase(),
    drive_modified_at: img.modifiedTime ?? null,
  };
}

export interface SyncPlan {
  uploads: { image: DriveImage; row: ImageRow; replacesPath?: string }[];
  metadataOnly: ImageRow[];
  deletes: ExistingRow[];
  unchanged: number;
  deferred: number;
  skipped: { name: string; folder: string; reason: string }[];
}

/** Decides what to upload, update or delete. Uploads beyond `maxUploads` are deferred to the next run. */
export function planSync(images: DriveImage[], existing: ExistingRow[], maxUploads: number): SyncPlan {
  const plan: SyncPlan = { uploads: [], metadataOnly: [], deletes: [], unchanged: 0, deferred: 0, skipped: [] };
  const byId = new Map(existing.map((r) => [r.drive_file_id, r]));
  const seen = new Set<string>();

  for (const image of images) {
    if (!ACCEPTED_MIME[image.mimeType]) {
      const hint = image.mimeType.includes("heic") || image.mimeType.includes("heif") ? "HEIC photos: export as JPG first" : "not a JPG, PNG or WebP image";
      plan.skipped.push({ name: image.name, folder: image.placeFolder, reason: hint });
      continue;
    }
    if (image.size !== undefined && image.size > MAX_BYTES) {
      plan.skipped.push({ name: image.name, folder: image.placeFolder, reason: "larger than 10 MB" });
      continue;
    }
    if (!slugify(image.placeFolder)) {
      plan.skipped.push({ name: image.name, folder: image.placeFolder, reason: "folder name has no letters or digits" });
      continue;
    }
    seen.add(image.id);
    const row = rowFor(image);
    const old = byId.get(image.id);
    const contentChanged = !old || old.md5 !== row.md5 || old.storage_path !== row.storage_path;
    if (contentChanged) {
      if (plan.uploads.length >= maxUploads) {
        plan.deferred++; // already in `seen`, so its current row (if any) is kept
        continue;
      }
      plan.uploads.push({ image, row, replacesPath: old && old.storage_path !== row.storage_path ? old.storage_path : undefined });
    } else if (old.caption !== row.caption || old.place_key !== row.place_key) {
      plan.metadataOnly.push(row);
    } else {
      plan.unchanged++;
    }
  }
  // Deferred photos still exist in Drive, so their old rows are kept until the next run uploads them.
  for (const row of existing) if (!seen.has(row.drive_file_id)) plan.deletes.push(row);
  return plan;
}
