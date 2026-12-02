// Google service-account auth (RS256 JWT via WebCrypto) and read-only Drive listing.
// Runs on Deno and Node 22 (both provide fetch and crypto.subtle).

import { type DriveImage, kindOf } from "./plan.ts";

export interface ServiceAccount { client_email: string; private_key: string; token_uri?: string }

type Fetch = typeof fetch;

export function parseServiceAccount(json: string): ServiceAccount {
  const sa = JSON.parse(json);
  if (typeof sa?.client_email !== "string" || typeof sa?.private_key !== "string") {
    throw new Error("GOOGLE_SERVICE_ACCOUNT_JSON must be the JSON key file of a service account");
  }
  return sa;
}

const b64url = (bytes: Uint8Array) => {
  let s = "";
  for (const b of bytes) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
};
const b64urlText = (text: string) => b64url(new TextEncoder().encode(text));

function pemToDer(pem: string): ArrayBuffer {
  const body = pem.replace(/-----[^-]+-----/g, "").replace(/\s+/g, "");
  const raw = atob(body);
  const out = new Uint8Array(raw.length);
  for (let i = 0; i < raw.length; i++) out[i] = raw.charCodeAt(i);
  return out.buffer;
}

export async function signedJwt(sa: ServiceAccount, scope: string, nowSeconds = Math.floor(Date.now() / 1000)): Promise<string> {
  const header = b64urlText(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claims = b64urlText(JSON.stringify({
    iss: sa.client_email,
    scope,
    aud: sa.token_uri ?? "https://oauth2.googleapis.com/token",
    iat: nowSeconds,
    exp: nowSeconds + 3600,
  }));
  const key = await crypto.subtle.importKey(
    "pkcs8", pemToDer(sa.private_key), { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"],
  );
  const signature = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, new TextEncoder().encode(`${header}.${claims}`));
  return `${header}.${claims}.${b64url(new Uint8Array(signature))}`;
}

export async function accessToken(sa: ServiceAccount, fetchFn: Fetch = fetch): Promise<string> {
  const assertion = await signedJwt(sa, "https://www.googleapis.com/auth/drive.readonly");
  const res = await fetchFn(sa.token_uri ?? "https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer", assertion }),
  });
  const body = await res.json().catch(() => ({}));
  if (!res.ok || typeof body.access_token !== "string") throw new Error(`Google token request failed (${res.status})`);
  return body.access_token;
}

interface DriveFile {
  id: string; name: string; mimeType: string; md5Checksum?: string; size?: string;
  modifiedTime?: string; description?: string;
  imageMediaMetadata?: { width?: number; height?: number };
  shortcutDetails?: { targetId: string; targetMimeType: string };
}

const FOLDER = "application/vnd.google-apps.folder";
const FIELDS = "nextPageToken,files(id,name,mimeType,md5Checksum,size,modifiedTime,description,imageMediaMetadata(width,height),shortcutDetails)";

export async function listChildren(token: string, folderId: string, fetchFn: Fetch = fetch): Promise<DriveFile[]> {
  const files: DriveFile[] = [];
  let pageToken: string | undefined;
  do {
    const params = new URLSearchParams({
      q: `'${folderId.replace(/'/g, "\\'")}' in parents and trashed = false`,
      fields: FIELDS,
      pageSize: "1000",
      supportsAllDrives: "true",
      includeItemsFromAllDrives: "true",
    });
    if (pageToken) params.set("pageToken", pageToken);
    const res = await fetchFn(`https://www.googleapis.com/drive/v3/files?${params}`, { headers: { Authorization: `Bearer ${token}` } });
    if (res.status === 404) throw new Error("Drive folder not found. Check DRIVE_FOLDER_ID and that it is shared with the service account.");
    if (!res.ok) throw new Error(`Drive listing failed (${res.status})`);
    const body = await res.json();
    files.push(...(body.files ?? []));
    pageToken = body.nextPageToken;
  } while (pageToken);
  return files;
}

export interface Collected { images: DriveImage[]; ignoredFolders: string[]; looseFiles: string[] }

/** Walks root → category folders → place folders → photos. */
export async function collectImages(token: string, rootId: string, fetchFn: Fetch = fetch): Promise<Collected> {
  const out: Collected = { images: [], ignoredFolders: [], looseFiles: [] };
  for (const category of await listChildren(token, rootId, fetchFn)) {
    if (category.mimeType !== FOLDER) { out.looseFiles.push(category.name); continue; }
    const kind = kindOf(category.name);
    if (!kind) { out.ignoredFolders.push(category.name); continue; }
    for (const place of await listChildren(token, category.id, fetchFn)) {
      if (place.mimeType !== FOLDER) { out.looseFiles.push(`${category.name}/${place.name}`); continue; }
      for (const file of await listChildren(token, place.id, fetchFn)) {
        if (file.mimeType === FOLDER) { out.ignoredFolders.push(`${category.name}/${place.name}/${file.name}`); continue; }
        out.images.push({
          id: file.id,
          name: file.name,
          mimeType: file.mimeType,
          md5: file.md5Checksum,
          size: file.size ? Number(file.size) : undefined,
          modifiedTime: file.modifiedTime,
          description: file.description,
          width: file.imageMediaMetadata?.width,
          height: file.imageMediaMetadata?.height,
          kind,
          placeFolder: place.name,
        });
      }
    }
  }
  return out;
}

export async function download(token: string, fileId: string, fetchFn: Fetch = fetch): Promise<Uint8Array> {
  const res = await fetchFn(`https://www.googleapis.com/drive/v3/files/${encodeURIComponent(fileId)}?alt=media&supportsAllDrives=true`, {
    headers: { Authorization: `Bearer ${token}` },
  });
  if (!res.ok) throw new Error(`Drive download failed (${res.status})`);
  return new Uint8Array(await res.arrayBuffer());
}
