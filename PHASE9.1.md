# Phase 9.1 — Guidance that follows you, waiting points, long trips, screen-off voice

Builds on the Phase 9 routing branch. No backend changes are needed; the existing Supabase setup works as is.

## 1. Automatic rerouting
Guidance now follows the rider's GPS and moves to the next step on its own. Manual buttons still work.

| Situation | How it's detected | What happens |
|---|---|---|
| Walking off the path | 3 accurate fixes (≤30 m) more than 45 m from the drawn path | New walking path to the same target (1 request) |
| Walking the wrong way | Moving and the target gets 60 m+ farther | Voice warning "turn around"; after 150 m, a new path |
| Missed the drop-off | Got within 600 m of the stop, then moving away 400 m+, or projected past it | "You've passed X. Get off at the next stop." Re-plans once the rider stops moving (off the vehicle) |
| Boarded the wrong direction | On board and the drop-off keeps getting farther | "This vehicle seems to be going the wrong way." Re-plans after getting off |
| Left the waiting point | 350 m+ from it without boarding | Re-plans from the current spot |

- Off the path or the wrong way while walking, it first requests a new walking path. If that fails, or after a missed stop, it re-plans the whole remaining trip from the current position with the same planner as the search screen, the user's ranking and walking limit.
- Quota protection: at most 4 full re-plans per trip, 90 s apart, each limited to 12 walking-path requests. Together with the first search that stays under the backend's 120 requests per device per hour.
- GPS fixes worse than 60 m are ignored for decisions; underground or tunnel gaps show "GPS lost".

## 2. Accurate waiting points and rides
- Each ride is split into a **Wait** step and a **Ride** step.
- Wait steps give the exact boarding point and how precise it is (stations about 80 m, geocoded stops about 100 m), what to look for, which way vehicles head, and where to stand:
  - What to look for: platform sign, route number, signboard.
  - Which way: compass direction plus the next stop.
  - Where to stand, road vehicles: the curb where traffic moves in your direction (vehicles keep right).
  - Where to stand, trains: the platform signed with the terminus.
- Boarding is detected from vehicle speed near the waiting point.
- Ride steps count stops down ("3 stops to Araneta-Cubao • next: Santolan-Annapolis").
  - **Get ready:** spoken 1.3 km before a station, or 600 m before a road stop.
  - **Get off now:** spoken 300 m before a station, or 180 m before a road stop.
  - Getting off is detected when the rider slows near the stop.
- Route details show a "Where to wait" card for every ride.

## 3. Longer commute trips
- Full MRT-3 (13 stations), LRT-1 (25, FPJ to Dr. Santos) and LRT-2 (13, Recto to Antipolo), with distances from the line station tables.
- Itineraries with transfers at Araneta-Cubao (MRT-3 ↔ LRT-2), Taft/EDSA (MRT-3 ↔ LRT-1) and Doroteo Jose/Recto (LRT-1 ↔ LRT-2). For example: Libertad → LRT-1 → EDSA → walkway → MRT-3 → GMA-Kamuning.
- **Fares**, per line, single-journey:
  - MRT-3: published tiers (₱13–₱28).
  - LRT-1: ₱16.25 + ₱1.47/km (since 2 Apr 2025), rounded up to ₱5 (₱20–₱55).
  - LRT-2: ₱13.29 + ₱1.21/km, rounded up to ₱5 (₱15–₱35).
  - Current discount: the DOTr 50% discount on MRT-3 and LRT-2 (since 23 Mar 2026, "until further notice") is applied. Switch `RailFares.discountActive` off when it ends.
- **Ride times:** from distance and each line's average speed (MRT-3 25 km/h, LRT-1 28 km/h, LRT-2 31 km/h) plus a 5-minute wait per boarding.
- **Boarding stations:** searched within 2.5 km of the origin, widening to 4 km when nothing closer exists.
- **Station points:** 21 stations have reviewed coordinates in `rail_reference.tsv`. The other 30 are looked up once with Android Geocoder, accepted only if their distance to known stations matches the line distance (±40%, at least ±800 m), then cached. Add verified coordinates to `rail_reference.tsv` to replace lookups.

## 4. Guidance with the screen off
- New `GuidanceService` (location foreground service) owns GPS, the guidance engine, voice and rerouting. It keeps working with the screen off, the phone locked, the app closed from Recents or another app open.
- **Voice:** text-to-speech on the navigation-guidance audio stream; briefly lowers music while speaking; mute and repeat buttons.
- **Lock-screen notification:** shows the current step, stop countdown or distance, with Repeat / Step done / End trip buttons. Tapping it reopens guidance.
- **Restarts:** the trip is saved after every step. If Android restarts the service, guidance resumes where it was (trips older than 6 h are discarded).
- **Keeping on time:** a partial wake lock keeps prompts on time between GPS fixes; it is released when the trip ends (4-hour safety cap).
- **Battery setting:** Settings and the guidance screen link to the "Unrestricted" battery setting. Some phone brands common in the Philippines (Xiaomi, OPPO, vivo, realme, Huawei) pause background apps aggressively.
- **Permissions added:** `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION`, `POST_NOTIFICATIONS` (asked when starting guidance on Android 13+) and `WAKE_LOCK`. No background-location permission is needed, because guidance is always started from the app.
- **Limit:** nothing can run while the phone is powered off. Guidance resumes when the service is restarted, but a powered-off phone can't speak.

## Files
- `data/guidance/GuideSteps.kt` builds walk/wait/ride steps; `GuidanceEngine.kt` is the GPS state machine (pure Kotlin, tested).
- `guidance/GuidanceService.kt`, `GuidanceSession.kt` (UI bridge and saved trip), `VoiceGuide.kt`.
- `presentation/commute/CommutePlanner.kt`: search logic moved out of the ViewModel, so the service can re-plan.
- `data/commute/RailTrips.kt` (multi-line itineraries) and `RailStations.kt` (station points); `domain/model/RailPilot.kt` (full lines, fares, interchanges).
- UI changes:
  - `NavigationPanel.kt` is rewritten; it shows the live service state.
  - `RouteDetailScreen.kt`: "Start guidance" and the "Where to wait" cards. The old in-page voice guide is removed, because it stopped when the screen turned off.
  - Trip-in-progress bar; Settings battery card.

## Verification done
- New `GuidanceSmoke` (38 checks, simulated GPS traces for every case above) and `RailTripSmoke` (22 checks). `RailLineSmoke` was updated for the full lines.
- All 14 smoke suites and all 7 `ReleaseChecks` pass, compiled with Kotlin 2.0.21 against API stand-ins.
- The guidance service, voice and session code compile against stand-ins for the Android service, notification, TTS and audio APIs.
- Compose screens were syntax-checked, and app symbols and arguments were reviewed.
- **Not yet run on Android.** Run `./gradlew :app:assembleDebug :app:testDebugUnitTest` (CI does), then the field tests below.

## Field test before merging (on a real phone)
1. Start guidance, lock the phone and put it in a pocket. Voice prompts continue; the lock-screen notification updates.
2. Walk 150 m the wrong way, and off the path. Expect a warning, then a new path.
3. Wait at a stop: "You're at the waiting point" plays; boarding is detected within about 10 s of the vehicle moving.
4. Ride past the drop-off on purpose. Expect a missed-stop prompt, then a new route after you get off.
5. Swipe OnTheGo out of Recents mid-trip; guidance keeps running. "End trip" in the notification stops it.
6. A long trip from LRT-1 (e.g. Libertad) or LRT-2 (e.g. Santolan): the transfer step and the fares look right.
7. Check that geocoded station points sit on the station (Settings → Labs map, or route details). Add verified coordinates for any that are off.
8. Test on at least one Xiaomi/OPPO/vivo phone, with and without the Unrestricted battery setting.
