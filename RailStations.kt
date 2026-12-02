package com.onthego.qc.data.commute

import android.content.Context
import android.location.Geocoder
import com.onthego.qc.domain.model.NetworkNode
import com.onthego.qc.domain.model.RailLine
import com.onthego.qc.domain.model.RoutingNetwork
import org.osmdroid.util.GeoPoint
import java.util.Locale
import kotlin.math.abs

fun railLabel(line: RailLine, station: String) = "${line.label} $station"

/**
 * Accepts a looked-up station point only if its distance to known stations on the same line
 * agrees with the published line distance (±40%, at least ±800 m). Rejects wrong-city matches
 * and same-name places (e.g. LRT-2 Santolan vs MRT-3 Santolan-Annapolis).
 */
internal fun plausibleStationPoint(line: RailLine, index: Int, candidate: GeoPoint, known: Map<Int, GeoPoint>): Boolean {
    if (candidate.latitude !in 14.35..14.80 || candidate.longitude !in 120.90..121.20) return false
    val anchors = known.entries.sortedBy { abs(it.key - index) }.take(2)
    if (anchors.isEmpty()) return true
    return anchors.all { (i, point) ->
        val expected = abs(line.km[i] - line.km[index]) * 1000
        val actual = candidate.distanceToAsDouble(point)
        abs(actual - expected) <= maxOf(800.0, expected * 0.4)
    }
}

/** Geocoder queries for station names that are ambiguous on their own. */
private val stationQueries = mapOf(
    railLabel(RailLine.LRT2, "Santolan") to "LRT-2 Santolan Station, Marcos Highway, Pasig",
    railLabel(RailLine.LRT2, "Antipolo") to "LRT-2 Antipolo Station, Marcos Highway, Antipolo, Rizal",
    railLabel(RailLine.LRT2, "Marikina-Pasig") to "LRT-2 Marikina-Pasig Station, Marcos Highway",
    railLabel(RailLine.LRT2, "Recto") to "LRT-2 Recto Station, Recto Avenue, Manila",
    railLabel(RailLine.LRT1, "EDSA") to "LRT-1 EDSA Station, Taft Avenue, Pasay",
    railLabel(RailLine.LRT1, "Central Terminal") to "LRT-1 Central Terminal Station, Ermita, Manila",
    railLabel(RailLine.LRT1, "United Nations") to "LRT-1 United Nations Station, Ermita, Manila",
    railLabel(RailLine.LRT1, "Quirino") to "LRT-1 Quirino Station, Malate, Manila",
    railLabel(RailLine.MRT3, "Guadalupe") to "MRT-3 Guadalupe Station, EDSA, Makati",
    railLabel(RailLine.MRT3, "Buendia") to "MRT-3 Buendia Station, EDSA, Makati",
)

/**
 * Station points for every MRT-3, LRT-1 and LRT-2 station. Reviewed points come from
 * rail_reference.tsv; the rest are looked up once with Android Geocoder, validated with
 * [plausibleStationPoint] and cached on the device. Stations that can't be placed are left out
 * (they are still counted as stops along a ride).
 */
class RailStations(private val context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("rail_station_points_v1", Context.MODE_PRIVATE)
    @Volatile private var resolved: RoutingNetwork? = null

    @Synchronized
    fun network(): RoutingNetwork {
        resolved?.let { return it }
        val reviewed = context.assets.open("rail_reference.tsv").bufferedReader().use { RoutingNetwork.parse(it.readText()) }
        val byLabel = reviewed.nodes.associateBy { it.label }.toMutableMap()
        val looked = mutableListOf<NetworkNode>()
        val geocoder = if (Geocoder.isPresent()) Geocoder(context, Locale("en", "PH")) else null
        for (line in RailLine.entries) {
            val known = line.stations.withIndex()
                .mapNotNull { (i, name) -> byLabel[railLabel(line, name)]?.let { i to GeoPoint(it.lat, it.lon) } }
                .toMap().toMutableMap()
            for ((index, name) in line.stations.withIndex()) {
                val label = railLabel(line, name)
                if (label in byLabel) continue
                val point = cached(label) ?: geocoder?.let { lookup(it, label) }?.takeIf { plausibleStationPoint(line, index, it, known) }
                    ?.also { remember(label, it) }
                if (point != null) {
                    known[index] = point
                    val node = NetworkNode("geo_${line.name}_$index", label, point.latitude, point.longitude)
                    looked += node
                    byLabel[label] = node
                }
            }
        }
        return RoutingNetwork(reviewed.nodes + looked, reviewed.edges).also { if (looked.size + reviewed.nodes.size >= totalStations()) resolved = it }
    }

    /** Labels of stations placed by address lookup rather than reviewed data. */
    fun approximateLabels(): Set<String> = network().nodes.filter { it.id.startsWith("geo_") }.map { it.label }.toSet()

    private fun totalStations() = RailLine.entries.sumOf { it.stations.size }

    private fun cached(label: String): GeoPoint? {
        val lat = prefs.getFloat("$label|lat", Float.NaN)
        val lon = prefs.getFloat("$label|lon", Float.NaN)
        return if (lat.isNaN() || lon.isNaN()) null else GeoPoint(lat.toDouble(), lon.toDouble())
    }

    private fun remember(label: String, point: GeoPoint) {
        prefs.edit().putFloat("$label|lat", point.latitude.toFloat()).putFloat("$label|lon", point.longitude.toFloat()).apply()
    }

    private fun lookup(geocoder: Geocoder, label: String): GeoPoint? = runCatching {
        val query = stationQueries[label] ?: "$label Station, Metro Manila, Philippines"
        @Suppress("DEPRECATION")
        geocoder.getFromLocationName(query, 1)?.firstOrNull()
            ?.takeIf { it.hasLatitude() && it.hasLongitude() }
            ?.let { GeoPoint(it.latitude, it.longitude) }
    }.getOrNull()
}
