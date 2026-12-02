import com.onthego.qc.data.campus.Campus
import com.onthego.qc.data.commute.*
import com.onthego.qc.data.reference.ReferenceKeys
import com.onthego.qc.data.reference.ReferenceLibrary
import com.onthego.qc.data.reference.ReferenceImage
import com.onthego.qc.data.remote.RoutingProblem
import com.onthego.qc.data.remote.WalkCache
import com.onthego.qc.data.remote.WalkResult
import com.onthego.qc.domain.model.*
import com.onthego.qc.presentation.commute.ModeResult
import com.onthego.qc.presentation.commute.SearchState
import com.onthego.qc.presentation.commute.userMessage
import org.osmdroid.util.GeoPoint

private fun walk(m: Double, s: Double, a: GeoPoint = GeoPoint(14.63, 121.04), b: GeoPoint = GeoPoint(14.6357, 121.0395)) = WalkResult(m, s, listOf(a, b))

fun main() {
    var checks = 0
    fun check(condition: Boolean, label: String) { require(condition) { "FAILED: $label" }; checks++ }

    val board = NetworkNode("mrt_gma", "MRT-3 GMA-Kamuning", 14.635, 121.043)
    val alight = NetworkNode("mrt_cubao", "MRT-3 Araneta-Cubao", 14.619, 121.051)
    val rail = RailWalkPreview(RailLine.MRT3, 2, 3, board, alight, walk(400.0, 300.0), walk(500.0, 360.0),
        listOf(GeoPoint(14.635, 121.043), GeoPoint(14.619, 121.051)), 1900.0, 22, 1300)
    val longWalk = walk(3200.0, 2400.0) // 40 min, 3.2 km

    // Fastest within 4 km: rail (22 min) beats walking (40 min).
    var options = buildRouteOptions("CIIT Interweave", longWalk, listOf(rail), null, Ranking.FASTEST, 4000.0)
    check(options.map { it.id } == listOf("RAIL", "WALK"), "fastest order")
    check(RouteBadge.BEST in options[0].badges, "best badge on first")
    check(RouteBadge.CHEAPEST in options[1].badges, "walk is cheapest")
    check(options[0].legs.size == 3 && options[0].legs[1].schematic, "rail has 3 legs with schematic ride")
    check(options[0].fareCentavos == 1300 && options[0].walkingMetres == 900.0, "rail fare and walking")

    // Cheapest: walking (free) first.
    options = buildRouteOptions("CIIT Interweave", longWalk, listOf(rail), null, Ranking.CHEAPEST, 4000.0)
    check(options.first().id == "WALK", "cheapest picks free walk")

    // 2 km walking limit: walk moves to over-limit section, rail stays eligible.
    options = buildRouteOptions("CIIT Interweave", longWalk, listOf(rail), null, Ranking.FASTEST, 2000.0)
    check(options.map { it.id to it.withinLimit } == listOf("RAIL" to true, "WALK" to false), "walking limit split")
    check(RouteBadge.OVER_LIMIT in options[1].badges, "over-limit badge")

    // Published bus service supports step guidance.
    val route = BusReferences.routes.first()
    val candidate = BusCandidate(route, 0, 2, 300.0, 400.0)
    val busEstimate = busScenario(candidate, 240.0, 300.0, 700.0)
    val bus = BusWalkEstimate(candidate, walk(300.0, 240.0), walk(400.0, 300.0), busEstimate)
    options = buildRouteOptions("CIIT Glitch Tower", null, emptyList(), bus, Ranking.FASTEST, Double.POSITIVE_INFINITY, roadDelayPercent = 0)
    check(options.single().id == "BUS" && !options.single().experimental && options.single().navigable, "bus flags")
    check(options.single().minutes == kotlin.math.ceil(busEstimate.seconds / 60).toInt(), "bus minutes")

    check(RouteBadge.BEST in options.single().badges, "published bus is recommendable")
    val delayed = buildRouteOptions("CIIT Glitch Tower", null, emptyList(), bus, Ranking.FASTEST, Double.POSITIVE_INFINITY, roadDelayPercent = 35).single()
    check(delayed.minutes >= options.single().minutes, "congestion increases ETA")
    check(delayed.legs.first().seconds == options.single().legs.first().seconds, "walking unchanged")
    check(delayed.legs[1].seconds > options.single().legs[1].seconds, "road leg delayed")
    // Nothing returned: no options.
    check(buildRouteOptions("x", null, emptyList(), null, Ranking.FASTEST, 1000.0).isEmpty(), "empty")

    // Cache: second identical request is served from memory.
    var fetches = 0
    val cache = WalkCache { a, b -> fetches++; walk(100.0, 80.0, a, b) }
    val a = GeoPoint(14.63, 121.04); val b = GeoPoint(14.64, 121.05)
    cache.get(a, b); cache.get(a, b); cache.get(b, a)
    check(fetches == 2, "cache is directional and reuses results")

    // Blocking problems only when every mode failed for the same systemic reason.
    val offline = ModeResult.Unavailable("x", RoutingProblem.Offline)
    check(SearchState(Campus.INTERWEAVE, offline, offline, offline, offline).blockingProblem == RoutingProblem.Offline, "offline blocks")
    check(SearchState(Campus.INTERWEAVE, ModeResult.Ready(longWalk), offline, offline, offline).blockingProblem == null, "partial success does not block")
    check(SearchState(Campus.INTERWEAVE).blockingProblem == null && SearchState(Campus.INTERWEAVE).running, "loading state")
    check(RoutingProblem.RateLimited(42).userMessage().contains("a minute"), "rate limit message")
    check(RoutingProblem.ServiceBusy(7200).userMessage().contains("2 hours"), "busy message")

    check(distanceLabel(845.0) == "840 m" && distanceLabel(1540.0) == "1.5 km", "distance labels")
    check(fareLabel(0) == "Free" && fareLabel(1300) == "₱13.00", "fare labels")
    // Reference photo keys: must match backend slugify() and the documented folder names.
    check(ReferenceKeys.station("MRT-3 GMA-Kamuning") == "stations/mrt-3-gma-kamuning", "station key")
    check(ReferenceKeys.busStop("Cubao (Araneta City)") == "bus-stops/cubao-araneta-city", "bus stop key")
    check(ReferenceKeys.slug("QC Hall – Muñoz") == "qc-hall-munoz", "diacritics stripped")
    check(ReferenceKeys.route("qbus-2-out") == "routes/qbus-2", "outbound list shares route photos")
    check(ReferenceKeys.campus(Campus.GLITCH_TOWER) == "campuses/glitch-tower", "campus key")
    val withPhotos = buildRouteOptions("CIIT Interweave", longWalk, listOf(rail), null, Ranking.FASTEST, 4000.0, ReferenceKeys.campus(Campus.INTERWEAVE))
    val railLegs = withPhotos.first { it.id == "RAIL" }.legs
    check(railLegs[0].photoKeys == listOf("stations/mrt-3-gma-kamuning"), "walk-to-station photos")
    check(railLegs[1].photoKeys == listOf("routes/mrt3-qc", "stations/mrt-3-araneta-cubao"), "ride photos")
    check(railLegs[2].photoKeys == listOf("campuses/interweave"), "campus photos on last walk")
    val photo = ReferenceImage("p1", "stations/mrt-3-gma-kamuning", "North stairs", "stations/mrt-3-gma-kamuning/p1.jpg", 800, 600)
    val lib = ReferenceLibrary(mapOf(photo.placeKey to listOf(photo)), 0)
    check(lib.forKeys(railLegs[0].photoKeys + railLegs[0].photoKeys) == listOf(photo) && lib.count == 1, "library lookup de-duplicates")
    check(ReferenceKeys.displayName("stations/mrt-3-gma-kamuning") == "MRT-3 GMA-Kamuning" && ReferenceKeys.displayName("routes/my-new-jeep") == "My New Jeep", "display names")
    println("$checks route option checks passed")
}
