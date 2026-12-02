package com.onthego.qc.data.commute

import android.content.Context
import android.location.Geocoder
import com.onthego.qc.data.remote.WalkResult
import com.onthego.qc.domain.model.*
import org.osmdroid.util.GeoPoint
import java.util.Locale

data class BusWalkEstimate(val candidate: BusCandidate, val access: WalkResult, val exit: WalkResult, val estimate: JourneyEstimate)
class BusLookup(private val context: Context) {
    private var cached: Map<Pair<Int,Int>,BusPoint>? = null
    private var cachedAt = 0L
    @Synchronized fun points(): Map<Pair<Int,Int>,BusPoint> {
        val now = android.os.SystemClock.elapsedRealtime()
        cached?.let { if (now-cachedAt < 900000L) return it }
        require(Geocoder.isPresent()) { "Address lookup unavailable" }
        val geocoder = Geocoder(context, Locale("en", "PH"))
        val points = mutableMapOf<Pair<Int, Int>, BusPoint>()
        val queryResults = mutableMapOf<String, BusPoint?>()
        for (route in directions()) for ((index, name) in route.stops.withIndex()) {
            if (name !in queryResults) {
                @Suppress("DEPRECATION")
                val address = try {
                    geocoder.getFromLocationName("$name, Quezon City, Philippines", 1)?.firstOrNull()
                } catch (e: java.io.IOException) {
                    null
                }
                queryResults[name] = address?.takeIf {
                    it.hasLatitude() && it.hasLongitude() && it.countryCode.equals("PH", true) &&
                        it.latitude in 14.55..14.80 && it.longitude in 120.95..121.16
                }?.let { BusPoint(it.latitude, it.longitude) }
            }
            queryResults[name]?.let { points[route.directionKey to index] = it }
        }
        return points.toMap().also {
            if (it.isNotEmpty()) {
                cached = it
                cachedAt = android.os.SystemClock.elapsedRealtime()
            }
        }
    }
    fun directions(): List<BusReference> {
        val today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Manila"))
        if (today !in java.time.LocalDate.of(2026, 11, 12)..java.time.LocalDate.of(2026, 12, 31)) return BusReferences.directions
        return BusReferences.directions.map { route ->
            if (route.number != 4) route else route.copy(stops = route.stops.map { name ->
                if (name == "QC Hall (NHA) Interchange") "Quezon City Hall Gate 2 Parking" else name
            })
        }
    }
    fun discover(start: GeoPoint, end: GeoPoint) = discoverBusPairs(BusPoint(start.latitude,start.longitude),BusPoint(end.latitude,end.longitude),directions(),points())
}
fun buildBusWalkEstimate(discovery: BusDiscovery, start: GeoPoint, end: GeoPoint, walk: (GeoPoint, GeoPoint) -> WalkResult): BusWalkEstimate? {
    val points = discovery.points
    val shortlist = discovery.candidates.sortedBy { candidate ->
        (candidate.access + candidate.exit) / 1.3 + busScenario(candidate, 0.0, 0.0, 0.0).seconds
    }.take(4)
    for (candidate in shortlist) {
        val board = points.getValue(candidate.route.directionKey to candidate.from)
        val alight = points.getValue(candidate.route.directionKey to candidate.to)
        try {
            val access = walk(start, GeoPoint(board.lat, board.lon))
            val exit = walk(GeoPoint(alight.lat, alight.lon), end)
            return BusWalkEstimate(candidate, access, exit, busScenario(candidate, access.seconds, exit.seconds, access.metres + exit.metres))
        } catch (problem: com.onthego.qc.data.remote.RoutingProblem.NoRoute) {
            continue
        } catch (problem: com.onthego.qc.data.remote.RoutingProblem.OutOfArea) {
            continue
        }
    }
    return null
}

internal fun buildBusTransferOptions(
    lookup: BusLookup,
    origin: GeoPoint,
    end: GeoPoint,
    campus: String,
    walk: (GeoPoint, GeoPoint) -> WalkResult,
): List<RouteOption> {
    val points = lookup.points()
    val transfers = busTransfers(BusPoint(origin.latitude, origin.longitude), BusPoint(end.latitude, end.longitude), lookup.directions(), points)
    fun stop(c: BusCandidate, index: Int) = points.getValue(c.route.directionKey to index).let { GeoPoint(it.lat, it.lon) }
    fun walking(title: String, path: WalkResult) = RouteLeg(TravelMode.WALK, title, distanceLabel(path.metres), path.points, path.metres, path.seconds)
    return transfers.mapNotNull { (a, b, _) ->
        val paths = try {
            val access = walk(origin, stop(a, a.from))
            val firstEnd = stop(a, a.to)
            val secondStart = stop(b, b.from)
            val transfer = if (firstEnd.distanceToAsDouble(secondStart) < 1) {
                WalkResult(0.0, 0.0, listOf(firstEnd, secondStart))
            } else walk(firstEnd, secondStart)
            if (transfer.metres > 600) return@mapNotNull null
            Triple(access, transfer, walk(stop(b, b.to), end))
        } catch (problem: com.onthego.qc.data.remote.RoutingProblem.NoRoute) {
            return@mapNotNull null
        } catch (problem: com.onthego.qc.data.remote.RoutingProblem.OutOfArea) {
            return@mapNotNull null
        }
        val (access, transfer, exit) = paths
        val legs = listOf(
            walking("Walk to ${a.route.stops[a.from]} (approx. 100 m zone)", access), busRide(a, points),
            walking("Transfer at ${b.route.stops[b.from]} (approx. 100 m zone)", transfer), busRide(b, points),
            walking("Walk to $campus", exit),
        )
        RouteOption(
            "QC_BUS_${a.route.directionKey}_${a.from}_${a.to}_${b.route.directionKey}_${b.from}_${b.to}",
            TravelMode.BUS, "Q City Bus ${a.route.number} + ${b.route.number}",
            kotlin.math.ceil(legs.sumOf { it.seconds } / 60).toInt(), 0, access.metres + transfer.metres + exit.metres,
            legs, listOf("Free Q City Bus rides. Stop locations are approximate. Check the city advisory, designated boarding areas and current departures."),
            true, emptySet(),
        )
    }
}

internal fun busRide(c: BusCandidate, points: Map<Pair<Int, Int>, BusPoint>): RouteLeg {
    val path = (c.from..c.to).mapNotNull { points[c.route.directionKey to it] }.map { GeoPoint(it.lat, it.lon) }
    return RouteLeg(
        TravelMode.BUS,
        "Q City Bus ${c.route.number} toward ${c.route.stops.last()}: board at ${c.route.stops[c.from]}; alight at ${c.route.stops[c.to]}",
        "Estimated 10 min wait", path, requireNotNull(c.rideMetres), busScenario(c, 0.0, 0.0, 0.0).seconds,
        schematic = true, waitSeconds = 600.0,
        stops = (c.from..c.to).map { i -> NamedStop(c.route.stops[i], points[c.route.directionKey to i]?.let { GeoPoint(it.lat, it.lon) }) },
        towards = c.route.stops.last(),
    )
}
