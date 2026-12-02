package com.onthego.qc.data.commute

import com.onthego.qc.data.reference.ReferenceKeys
import com.onthego.qc.data.remote.WalkResult
import com.onthego.qc.domain.model.JourneyEstimate
import com.onthego.qc.domain.model.Ranking
import com.onthego.qc.domain.model.rankJourneys
import org.osmdroid.util.GeoPoint
import kotlin.math.abs
import kotlin.math.ceil

/** A leg as followed during guidance. */
data class NavigationLeg(val instruction: String, val points: List<GeoPoint>, val metres: Double, val seconds: Double, val walking: Boolean, val photoKeys: List<String> = emptyList())

enum class TravelMode(val label: String) { WALK("Walk"), RAIL("Rail"), BUS("Bus"), JEEPNEY("Jeepney"), MODERN_PUV("Modern PUV"), UV_EXPRESS("UV Express") }

enum class RouteBadge { BEST, FASTEST, CHEAPEST, EXPERIMENTAL, OVER_LIMIT, TRANSIT_ALTERNATIVE }

/** One leg of a route option. `schematic` legs draw stop-to-stop lines, not real track/road geometry. */
data class RouteLeg(
    val mode: TravelMode,
    val title: String,
    val detail: String,
    val points: List<GeoPoint>,
    val metres: Double,
    val seconds: Double,
    val schematic: Boolean = false,
    /** Reference photo places to show for this leg (see ReferenceKeys). */
    val photoKeys: List<String> = emptyList(),
    val waitSeconds: Double = 0.0,
    /** Ordered stops for ride legs, boarding stop first; points may be null when unknown. */
    val stops: List<NamedStop> = emptyList(),
    /** Direction shown on the vehicle or platform, e.g. a terminus. */
    val towards: String? = null,
)

/** A named stop or station along a ride. */
data class NamedStop(val name: String, val point: GeoPoint?)

data class RouteOption(
    val id: String,
    val mode: TravelMode,
    val title: String,
    val minutes: Int,
    val fareCentavos: Int,
    val walkingMetres: Double,
    val legs: List<RouteLeg>,
    val notes: List<String>,
    val navigable: Boolean,
    val badges: Set<RouteBadge>,
    val equivalentJourneys: List<RouteOption> = emptyList(),
) {
    val withinLimit: Boolean get() = RouteBadge.OVER_LIMIT !in badges
    val transitAlternative: Boolean get() = RouteBadge.TRANSIT_ALTERNATIVE in badges
    val experimental: Boolean get() = RouteBadge.EXPERIMENTAL in badges
}

private fun minutesOf(seconds: Double) = ceil(seconds / 60.0).toInt()

/**
 * Turns raw estimates into ranked, display-ready options.
 * Eligible options (within the walking limit) come first in ranking order, then options over the limit.
 */
internal fun buildRouteOptions(
    campusName: String,
    direct: WalkResult?,
    rail: List<RailWalkPreview>,
    bus: BusWalkEstimate?,
    ranking: Ranking,
    maxWalkingMetres: Double,
    campusPhotoKey: String = "",
    road: List<RouteOption> = emptyList(),
    roadDelayPercent: Int = estimatedRoadDelayPercent(),
): List<RouteOption> {
    val campusKeys = listOf(campusPhotoKey).filter { it.isNotEmpty() }
    val raw = mutableListOf<Pair<RouteOption, JourneyEstimate>>()

    direct?.let { walk ->
        val option = RouteOption(
            id = "WALK",
            mode = TravelMode.WALK,
            title = "Walk",
            minutes = minutesOf(walk.seconds),
            fareCentavos = 0,
            walkingMetres = walk.metres,
            legs = listOf(RouteLeg(TravelMode.WALK, "Walk to $campusName", distanceLabel(walk.metres), walk.points, walk.metres, walk.seconds, photoKeys = campusKeys)),
            notes = listOf(
                "Walking path from openrouteservice. Campus entrance is not verified.",
                "No live traffic or crossing information.",
            ),
            navigable = true,
            badges = emptySet(),
        )
        raw += option to JourneyEstimate("WALK", walk.seconds, walk.metres, 0)
    }

    val pickRail = rail.filter { it.access.metres + it.exit.metres <= maxWalkingMetres }.let { rankRailPreviews(it, ranking) }
        ?: rankRailPreviews(rail, ranking)
    pickRail?.let { r ->
        val stations = abs(r.from - r.to)
        val rideSeconds = (5 + r.line.rideMinutes(r.from, r.to)) * 60.0
        val stopNames = r.line.stops(r.from, r.to)
        val walking = r.access.metres + r.exit.metres
        val option = RouteOption(
            id = "RAIL",
            mode = TravelMode.RAIL,
            title = r.line.label,
            minutes = r.minutes,
            fareCentavos = r.fare,
            walkingMetres = walking,
            legs = listOf(
                RouteLeg(TravelMode.WALK, "Walk to ${r.board.label}", distanceLabel(r.access.metres), r.access.points, r.access.metres, r.access.seconds, photoKeys = listOf(ReferenceKeys.station(r.board.label))),
                RouteLeg(
                    TravelMode.RAIL,
                    "${r.line.label}: ${r.line.stations[r.from]} → ${r.line.stations[r.to]}",
                    "$stations ${if (stations == 1) "stop" else "stops"} • toward ${r.line.towards(r.from, r.to)} • includes about 5 min wait",
                    r.railPoints, r.railMetres, rideSeconds, schematic = true,
                    photoKeys = listOf(ReferenceKeys.route(r.line.name.lowercase() + "-qc"), ReferenceKeys.station(r.alight.label)),
                    waitSeconds = 300.0,
                    stops = stopNames.mapIndexed { i, name -> NamedStop(name, r.railPoints.getOrNull(i).takeIf { r.railPoints.size == stopNames.size }) },
                    towards = r.line.towards(r.from, r.to),
                ),
                RouteLeg(TravelMode.WALK, "Walk to $campusName", distanceLabel(r.exit.metres), r.exit.points, r.exit.metres, r.exit.seconds, photoKeys = campusKeys),
            ),
            notes = listOf(
                "Ride time assumes a 5-minute wait and the line's average speed including stops. Not timetable data.",
                "Single-journey fare. " + (if (r.line in com.onthego.qc.domain.model.RailFares.discountedLines && com.onthego.qc.domain.model.RailFares.discountActive) com.onthego.qc.domain.model.RailFares.discountNote + " " else "") + "Student, senior and PWD discounts may apply.",
                "The line on the map shows station order, not the actual track.",
            ),
            navigable = true,
            badges = emptySet(),
        )
        raw += option to JourneyEstimate("RAIL", r.minutes * 60.0, walking, r.fare)
    }

    bus?.let { b ->
        val c = b.candidate
        val stopsBetween = c.to - c.from
        val rideSeconds = b.estimate.seconds - b.access.seconds - b.exit.seconds
        val busPoints = listOfNotNull(b.access.points.lastOrNull(), b.exit.points.firstOrNull())
        val option = RouteOption(
            id = "BUS",
            mode = TravelMode.BUS,
            title = "Q City Bus ${c.route.number}",
            minutes = minutesOf(b.estimate.seconds),
            fareCentavos = 0,
            walkingMetres = b.estimate.walkingMetres,
            legs = listOf(
                RouteLeg(TravelMode.WALK, "Walk to ${c.route.stops[c.from]} (approx. 100 m zone)", distanceLabel(b.access.metres), b.access.points, b.access.metres, b.access.seconds, photoKeys = listOf(ReferenceKeys.busStop(c.route.stops[c.from]))),
                RouteLeg(
                    TravelMode.BUS,
                    "Q City Bus ${c.route.number} toward ${c.route.stops.last()}: ${c.route.stops[c.from]} → ${c.route.stops[c.to]}",
                    "$stopsBetween ${if (stopsBetween == 1) "stop" else "stops"} • estimated wait 10 min · ride ${minutesOf((rideSeconds-600).coerceAtLeast(0.0))} min",
                    busPoints, c.rideMetres ?: busPoints.zipWithNext().sumOf { (x, y) -> x.distanceToAsDouble(y) }, rideSeconds, schematic = true, waitSeconds = 600.0,
                    stops = (c.from..c.to).map { i -> NamedStop(c.route.stops[i], when (i) { c.from -> busPoints.firstOrNull(); c.to -> busPoints.lastOrNull(); else -> null }) },
                    towards = c.route.stops.last(),
                    photoKeys = listOf(ReferenceKeys.qCityBus(c.route.number), ReferenceKeys.busStop(c.route.stops[c.to])),
                ),
                RouteLeg(TravelMode.WALK, "Walk to $campusName", distanceLabel(b.exit.metres), b.exit.points, b.exit.metres, b.exit.seconds, photoKeys = campusKeys),
            ),
            notes = listOf(
                "Bus stop positions come from address lookup and are approximate.",
                "Assumes a 10-minute wait, 18 km/h baseline speed, 30 seconds per stop and approximate corridor distance (20% allowance); not measured road distance or live arrivals.",
                "Free under the Q City Bus program. Check the city's latest service advisory.",
                "Confirm when you board or alight. Walking guidance can update from GPS.",
            ),
            navigable = true,
            badges = emptySet(),
        )
        raw += option to b.estimate
    }

    road.forEach { option -> raw += option to JourneyEstimate(option.id, option.legs.sumOf { it.seconds }, option.walkingMetres, option.fareCentavos) }
    // A transit detour that takes longer, costs at least as much and requires
    // at least as much walking as the direct walk offers no practical benefit.
    val adjusted = raw.map { (option, estimate) ->
        val roadLegs = setOf(TravelMode.BUS, TravelMode.JEEPNEY, TravelMode.MODERN_PUV, TravelMode.UV_EXPRESS)
        val delay = roadDelayPercent.coerceIn(0, 100)
        if (option.legs.none { it.mode in roadLegs } || delay == 0) option to estimate else {
            val legs = option.legs.map { leg -> if (leg.mode in roadLegs) leg.copy(seconds = leg.waitSeconds + (leg.seconds - leg.waitSeconds).coerceAtLeast(0.0) * (1 + delay / 100.0), detail = leg.detail + " · +$delay% ride delay") else leg }
            val seconds = legs.sumOf { it.seconds }
            option.copy(minutes = minutesOf(seconds), legs = legs, notes = option.notes + "Includes $delay% estimated vehicle travel delay (excluding wait); time-of-day assumption, not live traffic.") to
                JourneyEstimate(option.id, seconds, option.walkingMetres, option.fareCentavos)
        }
    }
    val practical = adjusted.filter { (option, estimate) ->
        option.mode == TravelMode.WALK || direct == null || worthTakingTransit(
            direct.seconds, direct.metres, estimate.seconds, estimate.walkingMetres,
            option.legs.count { it.mode != TravelMode.WALK }, maxWalkingMetres,
        )
    }
    // Drop transfer detours when a simpler transit option is no worse on all three measures.
    val useful = practical.filter { (option, estimate) ->
        val rides = option.legs.count { it.mode != TravelMode.WALK }
        rides < 2 || practical.none { (other, alternative) ->
            val otherRides = other.legs.count { it.mode != TravelMode.WALK }
            otherRides in 1 until rides &&
                alternative.seconds <= estimate.seconds &&
                alternative.walkingMetres <= estimate.walkingMetres &&
                other.fareCentavos <= option.fareCentavos
        }
    }
    val eligibleOrder = rankJourneys(useful.map { it.second }, ranking, maxWalkingMetres).map { it.id }
    val overOrder = rankJourneys(useful.map { it.second }, ranking, Double.POSITIVE_INFINITY).map { it.id }.filterNot { it in eligibleOrder }
    val byId = adjusted.associate { it.first.id to it.first }
    // Preserve different named services even if they use the same vehicle type.
    fun serviceKey(option: RouteOption) = option.mode to option.title
    // Collapse near-equivalent single-ride journeys even when historical
    // service names differ. Keep distinct modes, directions and corridors.
    fun equivalentLeg(x: RouteLeg, y: RouteLeg): Boolean {
        if (x.mode != y.mode || x.mode !in setOf(TravelMode.JEEPNEY, TravelMode.MODERN_PUV, TravelMode.UV_EXPRESS)) return false
        if (x.points.size < 2 || y.points.size < 2) return false
        if (x.points.first().distanceToAsDouble(y.points.first()) > 350 ||
            x.points.last().distanceToAsDouble(y.points.last()) > 250) return false
        fun samples(points: List<GeoPoint>): List<GeoPoint> = points.zipWithNext().flatMap { (p,q) ->
            val count = ceil(p.distanceToAsDouble(q)/75.0).toInt().coerceIn(1,300)
            (0 until count).map { i ->
                val t = i.toDouble()/count
                GeoPoint(p.latitude+(q.latitude-p.latitude)*t,p.longitude+(q.longitude-p.longitude)*t)
            }
        } + points.last()
        val xs = samples(x.points)
        val ys = samples(y.points)
        fun overlap(p: List<GeoPoint>, q: List<GeoPoint>) =
            p.count { u -> q.any { v -> u.distanceToAsDouble(v) <= 150 } }.toDouble()/p.size
        return overlap(xs,ys) >= 0.8 && overlap(ys,xs) >= 0.8
    }
    fun equivalent(a: RouteOption, b: RouteOption): Boolean {
        if (a.experimental != b.experimental) return false
        val x = a.legs.filter { it.mode != TravelMode.WALK }
        val y = b.legs.filter { it.mode != TravelMode.WALK }
        return x.isNotEmpty() && x.size == y.size && x.zip(y).all { (p,q) -> equivalentLeg(p,q) }
    }
    fun collapse(options: List<RouteOption>): List<RouteOption> {
        val kept = mutableListOf<RouteOption>()
        for (option in options) {
            val index = kept.indexOfFirst { equivalent(it, option) }
            if (index < 0) kept.add(option)
            else {
                val primary = kept[index]
                val variants = (primary.equivalentJourneys + option).distinctBy { it.id }
                kept[index] = primary.copy(equivalentJourneys = variants,
                    notes = primary.notes.filterNot { it.startsWith("Similar journey options:") } +
                        ("Similar journey options: " + variants.map { "${it.title} (${it.minutes} min, ${fareLabel(it.fareCentavos)}, ${distanceLabel(it.walkingMetres)} walk)" }.distinct().joinToString("; ") + ". These may use different boarding locations; confirm the service and direction before boarding."))
            }
        }
        return kept
    }
    val eligible = collapse(eligibleOrder.mapNotNull { byId[it] }).distinctBy { option -> serviceKey(option) }
    val alternatives = if (direct == null) emptyList() else {
        val representedModes = eligible.map { it.mode }.toSet()
        val candidates = adjusted.filter { (option, estimate) ->
            option.mode !in representedModes && option.mode != TravelMode.WALK &&
                option.legs.count { it.mode != TravelMode.WALK } == 1 &&
                estimate.walkingMetres <= maxWalkingMetres &&
                direct.metres - estimate.walkingMetres >= 100.0 &&
                estimate.seconds - direct.seconds in 0.0..900.0
        }
        rankJourneys(candidates.map { it.second }, ranking, maxWalkingMetres)
            .mapNotNull { byId[it.id] }.distinctBy { it.mode }.map { option ->
                val extraMinutes = (option.minutes - minutesOf(direct.seconds)).coerceAtLeast(0)
                val savedWalking = distanceLabel(direct.metres - option.walkingMetres)
                option.copy(
                    badges = option.badges + RouteBadge.TRANSIT_ALTERNATIVE,
                    notes = listOf("Compared with walking: $extraMinutes min longer and $savedWalking less walking.") + option.notes,
                )
            }
    }
    val recommendable = eligible.filter { !it.experimental && it.navigable }
    val best = recommendable.firstOrNull()?.id
    val fastest = recommendable.minWithOrNull(compareBy<RouteOption> { it.minutes }.thenBy { it.fareCentavos })?.id
    val cheapest = recommendable.minWithOrNull(compareBy<RouteOption> { it.fareCentavos }.thenBy { it.minutes })?.id

    return eligible.sortedBy { it.experimental || !it.navigable }.map { option ->
        val badges = option.badges.toMutableSet()
        if (option.id == best) badges += RouteBadge.BEST
        else {
            if (option.id == fastest) badges += RouteBadge.FASTEST
            if (option.id == cheapest) badges += RouteBadge.CHEAPEST
        }
        option.copy(badges = badges)
    } + alternatives + collapse(overOrder.mapNotNull { byId[it] }.filter { candidate -> eligible.none { serviceKey(it) == serviceKey(candidate) || equivalent(it, candidate) } }.distinctBy { option -> serviceKey(option) }).map { it.copy(badges = it.badges + RouteBadge.OVER_LIMIT) }
}

fun distanceLabel(metres: Double): String =
    if (metres < 1000) "${(metres / 10).toInt() * 10} m" else String.format(java.util.Locale.US, "%.1f km", metres / 1000)

fun fareLabel(centavos: Int): String =
    if (centavos == 0) "Free" else String.format(java.util.Locale.US, "₱%.2f", centavos / 100.0)

internal fun worthTakingTransit(
    walkSeconds: Double, walkMetres: Double, tripSeconds: Double, tripWalkMetres: Double,
    rides: Int = 1, maxWalkingMetres: Double = Double.POSITIVE_INFINITY,
): Boolean {
    val saved = walkMetres - tripWalkMetres
    val extra = tripSeconds - walkSeconds
    val meaningful = saved >= maxOf(250.0, walkMetres * 0.15)
    val withinTradeoff = extra <= minOf(1200.0, maxOf(300.0, saved / 0.8))
    val accessibility = walkMetres > maxWalkingMetres && tripWalkMetres <= maxWalkingMetres &&
        saved >= 250.0 && extra <= 1800.0
    return extra <= 0.0 || (meaningful && withinTradeoff && (rides < 2 || saved >= 500.0)) || accessibility
}
