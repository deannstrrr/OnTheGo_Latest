# Phase 8 — Product UI redesign and server-side routing key

## 1. API key moved to the backend
- Removed the openrouteservice key field and the per-request consent checkbox. Users install, allow location, pick a campus and search.
- New Supabase Edge Function `walk-route` holds the key and proxies `foot-walking` directions. Anonymous Supabase sessions identify each install for quotas (no account or personal data).
- Server-side protection: session verification, Metro Manila bounding box, 8 km leg limit, per-device and global quotas in Postgres (atomic with rollback), a 15-minute hashed response cache, fail-closed quota errors and a kill switch. The ORS Standard plan is free and hard-capped, so no surprise bills. See `backend/README.md`.
- App config comes from `local.properties` (`onthego.backendUrl`, `onthego.publishableKey`) into `BuildConfig`. An unconfigured build shows a clear "Route search unavailable" state.
- The anonymous session is excluded from Android backup.

## 2. UI redesign
- Design system (`core/theme`, `core/designsystem`): colour tokens with light and dark schemes, type scale, shapes, spacing, and fixed transport-mode colours (walk green, rail violet, bus orange) used on chips, map lines, timelines and comparison bars. Shared components: cards, pills, banners, empty/error states, segmented control, chips, skeleton loaders, mode icons, leg bars.
- `OtgMap`: one osmdroid wrapper with cased route lines, dashed schematic legs, custom pins, auto-fit, dark-mode tiles and lifecycle handling.
- New flow: Onboarding → Explore (full-screen map, campus tiles, location status, Find routes) → Results (Fastest/Cheapest, walking limit, side-by-side comparison of all modes, ranked route cards with badges) → Route detail (map, stats, step timeline, "Good to know" notes, Save/Start) → Guidance.
- Loading and error states: modes load in parallel with skeletons and per-mode reasons ("No train stations within walking distance…"). Offline, per-device limit, service busy and not-configured each get a full-screen state with retry.
- Responsive: at 720 dp and wider, a navigation rail replaces the bottom bar, Explore shows a side panel next to the map, and Results shows the list and the selected route side by side. Content width is capped on large screens. Edge-to-edge with correct insets.
- Bottom navigation reduced to Explore / Trips (Saved + Recent) / Settings. Earlier prototype panels (rail fares, Q City Bus stops, stop discovery, simulation, network import, directory) moved to Settings → Transit data & labs, with all their functionality kept.
- Adaptive launcher icon, app theme and dark mode.

## 3. Reference photos from Google Drive
- New Edge Function `sync-reference-images`: a Google service account (read-only) walks a shared Drive folder (`campuses/`, `stations/`, `bus-stops/`, `routes/` → one folder per place) and copies JPG/PNG/WebP photos into a private Supabase Storage bucket and the `reference_images` table. It's incremental (skips unchanged photos by MD5 checksum, re-uploads moved ones, deletes removed ones, 40 uploads per run), has a dry-run mode, is protected by `x-sync-secret`, and can be scheduled hourly with pg_cron.
- App: route legs carry photo places (station entrance on walk-to-station legs, line and exit station on the ride, campus entrance on the final walk, bus stops and route for bus). A "Look for" photo strip with a full-screen viewer appears in route details and guidance. The directory shows photos per route. Settings → Reference photos shows every synced photo by place.
- Photos load with Coil using the anonymous session token and are cached by file path, so they keep working across token renewals. The photo list is cached on the device for 6 hours.
- Setup guide and folder names: `backend/DRIVE_PHOTOS.md`.

## Architecture
- `CommuteViewModel` (AndroidViewModel) holds location, campus, preferences and search state, so it survives rotation. Walk, rail and bus searches run concurrently. `WalkCache` no longer holds its lock during network calls.
- `data/remote` (routing client and session), `data/commute` (rail/bus estimates and `buildRouteOptions` ranking), `data/campus`, `data/location`, `data/local/JourneyStore`.
- Domain rules unchanged: bus stays experimental, can't be navigated or saved, and is labelled. Rail ride time and fares are labelled as assumptions.

## Verification
- Backend: 17 tests (routing handler, sync planning, real RS256 signing, mocked Drive walk). Both migrations run in Postgres (PGlite), including photo access rules: signed-in sessions can read, anonymous API calls and client writes are denied.
- Earlier backend checks: 9 routing handler tests (Node). The quota/cache SQL was run in real Postgres (PGlite): rollback, global cap, kill switch, cache expiry, and client roles denied.
- Android non-UI code (domain, routing, commute, ViewModel) compiles with Kotlin 2.0.21 against API stand-ins. All 12 smoke tests pass, including the new `RouteOptionsSmoke` (29 checks, including photo keys that must match the backend folder rules).
- Compose UI: syntax-checked, with app-symbol and argument review. **Not compiled against Android/Compose and not run on a device**: Google Maven and Maven Central were unreachable from the build environment. Run a Gradle sync and build in Android Studio first.

## Known limitations / next steps
- Map tiles still use the public OpenStreetMap tile server. Its usage policy doesn't suit a widely distributed app, so switch to a tile provider before public release.
- Strings are still hard-coded in Kotlin. Move them to `strings.xml` for localisation (Filipino).
- Play Integrity attestation recommended before a Play Store launch (see `backend/README.md`).
