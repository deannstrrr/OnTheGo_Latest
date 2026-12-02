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
    private val queryResults = mutableMapOf<String, BusPoint?>()
    @Synchronized fun points(): Map<Pair<Int,Int>,BusPoint> {
        val now = android.os.SystemClock.elapsedRealtime()
        cached?.let { if (now-cachedAt < 900000L) return it }
    queryResults.clear()
    require(Geocoder.isPresent()) { "Address lookup unavailable" }
    val geo = Geocoder(context, Locale("en", "PH"))
    val points = mutableMapOf<Pair<Int,Int>,BusPoint>()
    for (r in directions()) for ((i,name) in r.stops.withIndex()) {
        val lookupName = name
        val point = queryResults.getOrPut(lookupName) {
            @Suppress("DEPRECATION")
            val address = try { geo.getFromLocationName("$lookupName, Quezon City, Philippines", 1)?.firstOrNull() } catch (e: Exception) { null }
            address?.takeIf {
                it.hasLatitude() && it.hasLongitude() && it.countryCode.equals("PH", true) &&
                    it.latitude in 14.55..14.80 && it.longitude in 120.95..121.16
            }?.let { BusPoint(it.latitude, it.longitude) }
        }
        if (point != null) points[r.directionKey to i] = point
    }
        return points.toMap().also { if (it.isNotEmpty()) { cached = it; cachedAt = android.os.SystemClock.elapsedRealtime() } }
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
    val c = discovery.candidates.firstOrNull() ?: return null
    val a = points.getValue(c.route.directionKey to c.from); val b = points.getValue(c.route.directionKey to c.to)
    val access = walk(start, GeoPoint(a.lat,a.lon)); val exit = walk(GeoPoint(b.lat,b.lon),end)
    return BusWalkEstimate(c,access,exit,busScenario(c,access.seconds,exit.seconds,access.metres+exit.metres))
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
    fun ride(c: BusCandidate): RouteLeg {
        val path = (c.from..c.to).mapNotNull { points[c.route.directionKey to it] }.map { GeoPoint(it.lat, it.lon) }
        return RouteLeg(
            TravelMode.BUS,
            "Q City Bus ${c.route.number} toward ${c.route.stops.last()}: board at ${c.route.stops[c.from]}; alight at ${c.route.stops[c.to]}",
            "Estimated 10 min wait", path, requireNotNull(c.rideMetres), busScenario(c, 0.0, 0.0, 0.0).seconds,
            schematic = true, waitSeconds = 600.0,
        )
    }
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
            walking("Walk to ${a.route.stops[a.from]} (approx. 100 m zone)", access), ride(a),
            walking("Transfer at ${b.route.stops[b.from]} (approx. 100 m zone)", transfer), ride(b),
            walking("Walk to $campus", exit),
        )
        RouteOption(
            "QC_BUS_${a.route.directionKey}_${a.from}_${a.to}_${b.route.directionKey}_${b.from}_${b.to}",
            TravelMode.BUS, "Q City Bus ${a.route.number} + ${b.route.number}",
            kotlin.math.ceil(legs.sumOf { it.seconds } / 60).toInt(), 0, access.metres + transfer.metres + exit.metres,
            legs, listOf("Free Q City Bus rides. Stop locations are approximate. Check the city advisory, designated boarding areas and current departures."),
            false, setOf(RouteBadge.EXPERIMENTAL),
        )
    }
}
