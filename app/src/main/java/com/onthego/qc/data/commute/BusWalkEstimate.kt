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
    val geo = Geocoder(context, Locale("en", "PH"))
    val points = mutableMapOf<Pair<Int,Int>,BusPoint>()
    for (r in BusReferences.routes) for ((i,name) in r.stops.withIndex()) {
        @Suppress("DEPRECATION")
        val a = try { geo.getFromLocationName("$name, Quezon City, Philippines", 1)?.firstOrNull() } catch (e: Exception) { null }
        if (a != null && a.hasLatitude() && a.hasLongitude() && a.countryCode.equals("PH",true) && a.latitude in 14.55..14.80 && a.longitude in 120.95..121.16) points[r.number to i] = BusPoint(a.latitude,a.longitude)
    }
        return points.toMap().also { if (it.isNotEmpty()) { cached = it; cachedAt = android.os.SystemClock.elapsedRealtime() } }
    }
    fun discover(start: GeoPoint, end: GeoPoint) = discoverBusPairs(BusPoint(start.latitude,start.longitude),BusPoint(end.latitude,end.longitude),BusReferences.routes,points())
}
fun buildBusWalkEstimate(discovery: BusDiscovery, start: GeoPoint, end: GeoPoint, walk: (GeoPoint, GeoPoint) -> WalkResult): BusWalkEstimate? {
    val points = discovery.points
    val c = discovery.candidates.firstOrNull() ?: return null
    val a = points.getValue(c.route.number to c.from); val b = points.getValue(c.route.number to c.to)
    val access = walk(start, GeoPoint(a.lat,a.lon)); val exit = walk(GeoPoint(b.lat,b.lon),end)
    return BusWalkEstimate(c,access,exit,busScenario(c,access.seconds,exit.seconds,access.metres+exit.metres))
}
