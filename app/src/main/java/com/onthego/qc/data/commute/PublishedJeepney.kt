package com.onthego.qc.data.commute

import android.content.Context
import android.location.Geocoder
import com.onthego.qc.data.remote.WalkResult
import org.osmdroid.util.GeoPoint
import java.util.Locale
import kotlin.math.ceil

/** Historical published stop order, not surveyed boarding points or live operations. */
internal fun publishedJeepney(context: Context, origin: GeoPoint, end: GeoPoint,
    campus: String, walk: (GeoPoint, GeoPoint) -> WalkResult): RouteOption? {
    if (!Geocoder.isPresent()) return null
    val names = listOf("Anonas Street and Molave Street", "Kamias Road and Anonas Extension",
        "Kamias Road and Kalayaan Avenue", "Kamias Road and Maliksi Street",
        "Kamuning Road and Scout Rallos Extension", "Kamuning Road and Judge Jimenez Street",
        "Kamuning Road and Teodoro Gener Street")
    val geo = Geocoder(context, Locale("en", "PH"))
    val stops = names.map { name ->
        @Suppress("DEPRECATION")
        val a = try { geo.getFromLocationName("$name, Quezon City, Philippines", 1)?.firstOrNull() }
            catch (e: java.io.IOException) { null }
        if (a != null && a.hasLatitude() && a.hasLongitude() && a.countryCode.equals("PH", true) &&
            a.latitude in 14.60..14.68 && a.longitude in 121.01..121.10)
            GeoPoint(a.latitude, a.longitude) else null
    }
    data class Candidate(val i: Int, val j: Int, val points: List<GeoPoint>, val metres: Double, val score: Double)
    val candidates = mutableListOf<Candidate>()
    for (i in names.indices) for (j in names.indices) {
        if (i == j) continue
        val indices = if (i < j) i..j else i downTo j
        val points = indices.mapNotNull { stops[it] }
        if (points.size != indices.count()) continue
        val a = origin.distanceToAsDouble(points.first())
        val b = end.distanceToAsDouble(points.last())
        val metres = points.zipWithNext().sumOf { (x,y) -> x.distanceToAsDouble(y) }
        if (a <= 1200 && b <= 850 && metres >= 400 && metres <= 5000 &&
            metres <= points.first().distanceToAsDouble(points.last()) * 1.8)
            candidates += Candidate(i,j,points,metres,a+b+metres*0.35)
    }
    val c = candidates.minByOrNull { it.score } ?: return null
    val access = walk(origin,c.points.first())
    val exit = walk(c.points.last(),end)
    val ride = c.metres / (12.0 / 3.6) + 300
    val direction = if (c.i < c.j) "Welcome Rotonda" else "Project 2 & 3"
    return RouteOption("JEEPNEY", TravelMode.JEEPNEY, "Project 2 & 3 – Welcome Rotonda",
        ceil((access.seconds+ride+exit.seconds)/60).toInt(), 1500, access.metres+exit.metres,
        listOf(RouteLeg(TravelMode.WALK,"Walk toward ${names[c.i]}",distanceLabel(access.metres),access.points,access.metres,access.seconds),
            RouteLeg(TravelMode.JEEPNEY,"Look for $direction via E. Rodriguez; ask to alight near ${names[c.j]}",
                "Approximate stops; 5 min assumed wait",c.points,c.metres,ride,schematic=true),
            RouteLeg(TravelMode.WALK,"Walk to $campus",distanceLabel(exit.metres),exit.points,exit.metres,exit.seconds)),
        listOf("Historical LTFRB stop sequence: https://www.transit.land/explore/operators/o-wdw-ltfrb/routes/r-wdw54-project2and3~welcomertdaviaerodriguez",
            "Confirm service, vehicle type, legal boarding point and fare locally. PHP 15 is a planning assumption, not a verified fare. Road distance and ETA are approximate."),
        false,setOf(RouteBadge.EXPERIMENTAL))
}
