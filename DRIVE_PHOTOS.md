# Connecting your Google Drive reference photos

Photos of street signs, jeepney signboards, bus stops and station entrances live in a Google Drive
folder that your team manages. A backend function copies them into Supabase Storage. The app then
shows them at the right moment:

- **Route details and guidance:** a "Look for" photo strip on each step. For example, the station entrance on the walk to MRT-3 GMA-Kamuning, or the campus entrance on the last walk.
- **Transport directory:** photos on each route card, e.g. the signboard for Jeepney Cubao – Project 4.
- **Settings → Reference photos:** every synced photo, grouped by place, with a full-screen viewer.

To add or replace photos later, you only change the Drive folder. The app picks up the changes
after the next sync, with no app update.

```
Google Drive folder ──(service account, read-only)──▶ sync-reference-images ──▶ Supabase Storage (private)
                                                                              └▶ reference_images table
Android app ──(anonymous session)──▶ reads the photo list + downloads photos (cached on the phone)
```

> **Before you start:** finish the routing backend setup in [README.md](README.md) (Supabase project
> linked, app configured). You need the same Supabase CLI login.

---

## Step 1: Arrange the Drive folder

Create one main folder, e.g. **OnTheGo Reference Photos**. Inside it, create these four category
folders, and inside those, one folder per place:

```
OnTheGo Reference Photos/
├── campuses/
│   ├── interweave/          ← photos of the Interweave entrance
│   └── glitch-tower/
├── stations/
│   ├── mrt-3-gma-kamuning/  ← stairs, entrance, station sign
│   └── …
├── bus-stops/
│   └── cubao-araneta-city/
└── routes/
    ├── puj-candidate-1/     ← Jeepney Cubao – Project 4 signboard
    └── qbus-1/
```

Rules:
- **Folder names** come from the tables below. Upper/lower case and spaces don't matter (`MRT-3 GMA Kamuning` works too), but the words must match.
- **Photos go directly inside a place folder.** Use JPG, PNG or WebP, up to 10 MB each. iPhone HEIC photos are skipped: export them as JPG first, or set the iPhone camera to "Most Compatible".
- **Captions (optional):** in Drive, right-click a photo → **File information → Details**, and type a **Description** such as "Board at the yellow waiting shed facing Kamuning Rd". Otherwise the file name is used.
- **Other places:** photos in folders not on the list still sync and show up under Settings → Reference photos, but they aren't attached to a route step. To attach a new place, ask for it to be added to `places.ts` and `ReferenceKeys.kt`.

### Folder names the app knows

**campuses — campus entrances**

| Folder name | Place |
|---|---|
| `interweave` | CIIT Interweave |
| `glitch-tower` | CIIT Glitch Tower |

**stations — train station entrances, stairs, signs**

| Folder name | Place |
|---|---|
| `mrt-3-north-avenue` | MRT-3 North Avenue |
| `mrt-3-quezon-avenue` | MRT-3 Quezon Avenue |
| `mrt-3-gma-kamuning` | MRT-3 GMA-Kamuning |
| `mrt-3-araneta-cubao` | MRT-3 Araneta-Cubao |
| `mrt-3-santolan-annapolis` | MRT-3 Santolan-Annapolis |
| `lrt-1-fernando-poe-jr` | LRT-1 Fernando Poe Jr. |
| `lrt-1-balintawak` | LRT-1 Balintawak |
| `lrt-2-gilmore` | LRT-2 Gilmore |
| `lrt-2-betty-go-belmonte` | LRT-2 Betty Go-Belmonte |
| `lrt-2-araneta-center-cubao` | LRT-2 Araneta Center-Cubao |
| `lrt-2-anonas` | LRT-2 Anonas |
| `lrt-2-katipunan` | LRT-2 Katipunan |

**bus-stops — Q City Bus stop signs**

| Folder name | Place |
|---|---|
| `qc-hall-gate-3-nha` | QC Hall Gate 3 / NHA |
| `masigla-street` | Masigla Street |
| `kalayaan-avenue-kamias-road` | Kalayaan Avenue / Kamias Road |
| `barangay-silangan-hall` | Barangay Silangan Hall |
| `15th-avenue-aurora-boulevard` | 15th Avenue / Aurora Boulevard |
| `cubao-araneta-city` | Cubao (Araneta City) |
| `qc-hall-nha` | QC Hall / NHA |
| `st-peter-parish-church` | St. Peter Parish Church |
| `maclang-general-hospital` | Maclang General Hospital |
| `quezon-city-university-batasan-hills` | Quezon City University - Batasan Hills |
| `ibp-road-litex` | IBP Road / Litex |

**routes — jeepney / UV / bus signboards and vehicles**

| Folder name | Place |
|---|---|
| `mrt3-qc` | MRT-3 • Quezon City segment |
| `lrt1-qc` | LRT-1 • Quezon City segment |
| `lrt2-qc` | LRT-2 • Quezon City segment |
| `puj-candidate-1` | Jeepney: Cubao – Project 4 |
| `puj-candidate-2` | Jeepney: Cubao – Roces |
| `puv-n55` | Modern PUV N55: SM North – SM Fairview |
| `uv-candidate-1` | UV Express: Fairview – Philcoa |
| `uv-candidate-2` | UV Express: Novaliches – Trinoma |
| `uv-candidate-3` | UV Express: Calumpang – Cubao |
| `uv-candidate-4` | UV Express: Bignay – SM City North |
| `bus-ref-sjdm` | Bus: SJDM – Centris via Fairview / East Avenue |
| `bus-ref-valenzuela` | Bus: Valenzuela Gateway Complex – Welcome Rotonda |
| `qbus-1` | Q City Bus 1: QC Hall – Cubao |
| `qbus-2` | Q City Bus 2: QC Hall – Litex / IBP Road |
| `qbus-3` | Q City Bus 3: Welcome Rotonda – Aurora Katipunan |
| `qbus-4` | Q City Bus 4: QC Hall – General Luis |
| `qbus-5` | Q City Bus 5: QC Hall – Mindanao Avenue via Visayas Avenue |
| `qbus-6` | Q City Bus 6: QC Hall – Gilmore |
| `qbus-7` | Q City Bus 7: QC Hall – C5 / Ortigas Avenue Extension |
| `qbus-8` | Q City Bus 8: QC Hall – Muñoz |

---

## Step 2: Create a Google service account (about 5 min)

A service account is a robot Google account that the backend uses to **read** the folder. Nobody's
personal Google password is involved.

1. Go to <https://console.cloud.google.com/> and sign in (your CIIT Google account works). Create a project, e.g. **OnTheGo**.
2. Open **APIs & Services → Library**, search for **Google Drive API** and click **Enable**.
3. Open **IAM & Admin → Service Accounts → Create service account**. Name it `onthego-photo-sync`, click **Create and continue**, skip the optional role steps, and click **Done**.
4. Click the new service account → **Keys → Add key → Create new key → JSON → Create**. A `.json` file downloads.
   **Treat this file like a password:** don't commit it to GitHub or send it in group chats.
5. Copy the service account's email. It looks like `onthego-photo-sync@onthego-123456.iam.gserviceaccount.com`.

> If **Create key** is blocked ("key creation is disabled by policy"), your school's Google Workspace
> restricts it. Create the Cloud project with a personal Gmail account instead. The Drive folder can
> still belong to anyone, since only sharing matters (Step 3).

## Step 3: Share the folder with the service account

1. In Google Drive, right-click **OnTheGo Reference Photos → Share**.
2. Paste the service account email, choose **Viewer**, untick "Notify people" and click **Share**.
   (For a **Shared drive**, add the email as a member with the Viewer role instead.)
3. Open the folder and copy its **ID** from the address bar: `https://drive.google.com/drive/folders/`**`1AbCdEfGh…`**

## Step 4: Give the backend the key and folder (secrets)

Run these in the `backend` folder. Each person runs the commands with their own values; never paste the key into code.

```bash
cd backend

# The whole JSON key file, read from where you saved it:
supabase secrets set GOOGLE_SERVICE_ACCOUNT_JSON="$(cat ~/Downloads/onthego-123456-abcdef.json)"

supabase secrets set DRIVE_FOLDER_ID=1AbCdEfGh...

# A random password that protects the sync button (save it, you'll use it in Step 6):
supabase secrets set SYNC_SECRET=$(openssl rand -hex 24)
```

Windows PowerShell version of the first line:
`supabase secrets set GOOGLE_SERVICE_ACCOUNT_JSON="$(Get-Content -Raw $HOME\Downloads\onthego-123456-abcdef.json)"`
For `SYNC_SECRET`, any long random text works, e.g. from a password generator.

## Step 5: Create the photo storage and deploy the sync

```bash
supabase db push                                            # adds the reference_images table + private bucket
supabase functions deploy sync-reference-images --no-verify-jwt
```

## Step 6: Run the first sync

Preview first (copies nothing):

```bash
curl -s -X POST "https://<project-ref>.supabase.co/functions/v1/sync-reference-images?dry_run=1" \
  -H "x-sync-secret: <your SYNC_SECRET>"
```

If the numbers look right, run it for real (remove `?dry_run=1`):

```bash
curl -s -X POST "https://<project-ref>.supabase.co/functions/v1/sync-reference-images" \
  -H "x-sync-secret: <your SYNC_SECRET>"
```

What the summary means:

| Field | Meaning |
|---|---|
| `photosInDrive` | Photos found in place folders |
| `uploaded` / `removed` | Copied this run / deleted because they're gone from Drive |
| `remainingForNextRun` | Up to 40 photos are copied per run. **Run again** until this is 0 |
| `skipped` | Files that aren't JPG/PNG/WebP or are over 10 MB, with the reason |
| `unknownPlaceFolders` | Folder names not on the list (check spelling). They still sync to the photo library |
| `ignoredFolders` / `filesOutsidePlaceFolders` | Things in the wrong place in the folder structure |

## Step 7: See them in the app

Open **Settings → Reference photos** and tap **refresh** (the app also checks for new photos every
6 hours). Search a route: the "Look for" photos appear on each step in the route details and during
guidance.

## Optional: sync automatically every hour

In the Supabase Dashboard → **SQL Editor**, run once (replace the two placeholders):

```sql
create extension if not exists pg_cron;
create extension if not exists pg_net;
select vault.create_secret('<your SYNC_SECRET>', 'reference_sync_secret');

select cron.schedule('sync-reference-images', '7 * * * *', $$
  select net.http_post(
    url     := 'https://<project-ref>.supabase.co/functions/v1/sync-reference-images',
    headers := jsonb_build_object(
                 'Content-Type', 'application/json',
                 'x-sync-secret', (select decrypted_secret from vault.decrypted_secrets where name = 'reference_sync_secret')),
    body    := '{}'::jsonb,
    timeout_milliseconds := 120000);
$$);
```

To stop it: `select cron.unschedule('sync-reference-images');`

## Troubleshooting

| Message | Fix |
|---|---|
| `Drive folder not found` | Check `DRIVE_FOLDER_ID` and that the folder is shared with the service account email (Step 3). |
| `Google token request failed (400/401)` | The JSON key secret is wrong or the key was deleted. Create a new key and redo Step 4. |
| `Drive listing failed (403)` | Google Drive API isn't enabled in the Cloud project (Step 2.2). |
| `Missing or wrong x-sync-secret` | The header must exactly match `SYNC_SECRET`. |
| `Could not read reference_images` | `supabase db push` wasn't run (Step 5). |
| Photos don't show in the app | Settings → Reference photos → refresh. Check that Settings says "Route search is ready" (same backend). |

Past runs: `select ran_at, summary from public.reference_sync_log order by ran_at desc limit 5;`

## Privacy and access

- The service account can only **read** the one folder you shared, and only through the sync function.
- Photos are stored in a **private** bucket and only served to signed-in app sessions (anonymous app sessions included). They aren't public links.
- Avoid photos where people's faces or plate numbers are clearly visible, or blur them before uploading.
