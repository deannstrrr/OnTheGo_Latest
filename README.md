# OnTheGo

OnTheGo is an Android commuter app that compares walking, train and Q City Bus options from your current location to the two CIIT campuses in Kamuning, Quezon City.

**Current phase: 8** — finished-app UI redesign and server-side routing key. See [PHASE8.md](PHASE8.md).

## Quick start

1. Set up the routing backend once: [backend/README.md](backend/README.md). This is a Supabase project with the `walk-route` function and your openrouteservice key stored as a server secret.
2. Add the backend URL and the publishable key to `local.properties` (see `local.properties.example`).
3. Open the project in Android Studio (JDK 17), sync Gradle and run `app`.
4. Optional: connect the team's Google Drive of street-sign and jeepney-sign photos with [backend/DRIVE_PHOTOS.md](backend/DRIVE_PHOTOS.md).

Users never enter an API key. They install, allow location, pick a campus and tap **Find routes**.

---

## Phase 2 notes (historical)

OnTheGo is an Android public-transport commuter assistant. This Phase 2 build adds an OpenStreetMap-based interactive map, current-location permission handling, and a fixed destination selector for the two CIIT campuses.

## Fixed destinations

The destination field is intentionally a dropdown with exactly two choices:

1. **CIIT Interweave** — 94 Kamuning Road, Barangay Kamuning, Quezon City, Philippines.
2. **CIIT Glitch Tower** — 65 Kamuning Road, Barangay Kamuning, Quezon City, Philippines.

These addresses are listed on CIIT's official contact page: https://www.ciit.edu.ph/contact-us/ . Free-text destination search and arbitrary map-pin destinations are intentionally not enabled because the product destination is restricted to these two locations.

## Phase 2 features

- OpenStreetMap tiles through osmdroid; internet access is required to load map tiles.
- Pan, zoom, and multi-touch map interaction.
- A dropdown containing only the two CIIT destinations.
- Address lookup using Android's Geocoder when a destination is selected; a campus marker is shown only when lookup returns a coordinate.
- Location permission request and a **Locate me** action. The implementation reads the device's last-known location; if Android has no recent fix, turn on Location and try again outdoors.
- OpenStreetMap attribution is displayed in the app.

## Open in Android Studio

1. Extract the ZIP.
2. In Android Studio choose **Open** and select the inner `OnTheGo` folder containing `settings.gradle.kts`.
3. Allow Gradle Sync and dependency downloads.
4. Connect an Android phone with USB debugging enabled, or start an emulator.
5. Select the `app` run configuration and click **Run**.

Use JDK 17. The project uses Android Gradle Plugin 8.7.3, Kotlin 2.0.21, compile SDK 35, and osmdroid 6.1.20.

## Important limitations

- Map tiles and address geocoding require internet connectivity. Geocoder results depend on the Android device's configured geocoding service and may occasionally fail; the app reports failure rather than inventing a campus coordinate.
- The map's initial Kamuning camera position is only an initial viewing frame, not a surveyed campus pin. Campus pins are geocoded when selected.
- The location button reads last-known GPS/network location. It does not yet run continuous foreground location updates.
- Phase 2 does not include transport routes, fares, live traffic, public-transport routing, or turn-by-turn navigation. Those are later phases and require validated transport datasets and/or provider APIs.
- OpenStreetMap is used for map display, not as a source of verified jeepney/bus/PUV routes.

## Next phases

Phase 3 will build the transport stop and route dataset. Phase 4 will connect those verified routes to the two fixed CIIT destinations and calculate multimodal commute options.
