# OnTheGo 1.0 Android project

Plan a commute to **CIIT Interweave** or **CIIT Glitch Tower** in Kamuning, Quezon City. The map and route cards show travel time, walking distance, estimated fare, and the named locations where you change vehicles. Set your walking limit and choose Fastest, Cheapest, or Least walking.

## Install in Android Studio

1. Extract the project ZIP to a new folder. In Android Studio, choose **Open** and select the project folder containing `settings.gradle.kts`.
2. Install Android SDK Platform 35 in SDK Manager if prompted. Select JDK 17 in **Settings → Build, Execution, Deployment → Build Tools → Gradle** and sync with the included Gradle wrapper.
3. Configure the existing Supabase project for this build using the instructions below.
4. Select the **app** run configuration, connect an Android device (Android 8.0 or newer), or start an emulator. Click **Run**.
5. Allow precise location for navigation, choose a campus, and tap **Find routes**. On an emulator, set a starting location in Quezon City. Use an internet connection for map tiles, address lookup, and walking paths.

## Connect the existing backend once per build

Open the project's git-ignored `local.properties`. Keep the Android SDK setting and add the Supabase HTTPS project origin and its **publishable client key**.

```properties
onthego.backendUrl=https://YOUR_PROJECT_REF.supabase.co
onthego.publishableKey=sb_publishable_YOUR_PUBLIC_KEY
```

A legacy Supabase key with the `anon` role is also accepted. Build automation can inject these two values as Gradle `-P` properties. The app opens an anonymous session automatically. Commuters have no API-key field or account setup. Builds without the two settings can open the app, but routing requests require a configured build.

Keep the OpenRouteService key in Supabase secrets, and keep the Supabase server credentials on the server. If the existing project needs provisioning, use the [backend setup and smoke test](backend/README.md). After building, check that Settings reports that route search is ready.

## Routing coverage and limits

- Q City Bus planning uses published stop orders for all eight numbered corridors. All eight have direction-specific stop sequences. The app can propose a continuous ride or one short transfer between Q City Buses or between a Q City Bus and MRT/LRT. Route 4 uses the Gate 2 parking stop during the city's November 12–December 31, 2026 advisory.
- MRT-3, LRT-1 and LRT-2 cover their full lines (North Avenue–Taft, FPJ–Dr. Santos, Recto–Antipolo), with transfers at Cubao, EDSA/Taft and Doroteo Jose/Recto for longer trips. Fares include the current 50% MRT-3/LRT-2 discount; LRT-1/LRT-2 fares are estimated from the published formulas. See [PHASE9.1.md](PHASE9.1.md). T210 and 303 remain experimental corridors with estimated fares, wait and approximate boarding zones. Their current operations are unconfirmed. The [data review](data-research/VERSION_1_COVERAGE.md) explains what remains in the historical inventory.
- Walking geometry comes from the existing Supabase routing proxy. Guidance runs in a foreground service with voice prompts, so it keeps working with the screen off. It detects boarding and alighting, counts down stops, and re-plans automatically after a wrong turn, a missed drop-off or a wrong-direction ride. Each ride starts at an explicit waiting point with direction and curb-side guidance. Experimental vehicle scenarios still provide manual guidance only.
- Stop coordinates returned by Android Geocoder are approximate. A 100 m zone is a planning aid. Use the designated loading area and verify the vehicle direction before boarding.
- Road ETAs use a labeled time-of-day congestion estimate. This build has no live traffic or vehicle-arrival provider. Schematic transit lines show order and approximate distance. Current service, local detours, and holiday schedules depend on operator advisories.
- Citywide coverage remains incomplete. Most historical jeepney services, modern PUVs, regular buses and UV Express services still lack adequate route or boarding evidence for this build. Transfers involving other road operators remain limited.

## Validation

From the extracted project folder:

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest
python3 tests/validate_research.py
node --experimental-strip-types --test backend/tests/handler.test.ts backend/tests/sync.test.ts
```

Windows users can run `gradlew.bat :app:assembleDebug :app:testDebugUnitTest`. The Android unit task runs route ranking, rail, directional bus transfer, GPS-deviation and packaged data checks. The [GitHub Actions history](https://github.com/deannstrrr/OnTheGo_Latest/actions/workflows/android-validation.yml?query=branch%3Aphase9-routing) records Android build results. Check location permission, address lookup, map display, the configured backend, and actual boarding points on a device before distributing the build.
