# Phase 9 development branch

The existing routing_network.tsv is empty of reviewed production links. New modes appear in comparison, but actual options require reviewed data. Do not mark synthetic data verified.

Use existing NODE and EDGE TSV schema. Mode must be JEEPNEY, MODERN_PUV or UV_EXPRESS. Each directed EDGE represents a complete ride between legal boarding and alighting points, with service signage, ride minutes excluding wait, metres, fare in centavos, verified and available flags, and HTTPS source. Add reverse links only where independently supported. Unknown fares are not currently supported by road discovery. The source column is required by the parser but is not independently checked by the app.

Discovery currently selects one candidate per mode using straight-line access and exit distances (1500 m each), then resolves actual walking paths through existing cache/backend. Adds five minutes estimated wait. Road paths are schematic and navigation is disabled. No live traffic or automatic congestion changes in this commit.

## Test before merging
- Android Gradle compile and existing smoke tests.
- Empty dataset: new modes show no practical reviewed route.
- Reviewed test fixture: check boarding, alighting, fare and walking paths.
- Direct walk dominates a slower route with more walking: route excluded.
- Slower ride with less walking: retained subject to walking limit.
- Backend errors and quota: check existing routes remain available.
- Check both campuses, light/dark theme, map and saved journeys.

No production dataset was added, no backend changes, no Android build verification. Do not merge until tested.
