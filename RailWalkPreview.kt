package com.onthego.qc.data.commute

import com.onthego.qc.data.remote.WalkResult
import com.onthego.qc.domain.model.*
import org.osmdroid.util.GeoPoint
import kotlin.math.ceil

data class RailWalkPreview(val line: RailLine, val from: Int, val to: Int, val board: NetworkNode, val alight: NetworkNode, val access: WalkResult, val exit: WalkResult, val railPoints: List<GeoPoint>, val railMetres: Double, val minutes: Int, val fare: Int)

fun buildRailWalkPreview(origin: GeoPoint, campus: GeoPoint, refs: RoutingNetwork, walk: (GeoPoint, GeoPoint) -> WalkResult): List<RailWalkPreview> {
    fun point(n: NetworkNode) = GeoPoint(n.lat, n.lon)
    val starts = refs.nearby("${origin.latitude},${origin.longitude}", 2500.0).take(4)
    val ends = refs.nearby("${campus.latitude},${campus.longitude}", 2500.0).take(4)
    data class PairCandidate(val line: RailLine, val from: Int, val to: Int, val board: NetworkNode, val alight: NetworkNode, val proximity: Double)
    val pairs = starts.flatMap { (a, ad) -> ends.mapNotNull { (b, bd) ->
        val line = RailLine.entries.firstOrNull { a.label.startsWith(it.label + " ") && b.label.startsWith(it.label + " ") } ?: return@mapNotNull null
        if (line.indexOf(a.label.removePrefix(line.label + " ")) < 0 || line.indexOf(b.label.removePrefix(line.label + " ")) < 0) return@mapNotNull null
        val from = line.stations.indexOf(a.label.removePrefix(line.label + " "))
        val to = line.stations.indexOf(b.label.removePrefix(line.label + " "))
        if (line.fare(from,to) == null) null else PairCandidate(line,from,to,a,b,ad+bd)
    } }.sortedBy { it.proximity }.take(4)
    val access = mutableMapOf<String, WalkResult>()
    val exit = mutableMapOf<String, WalkResult>()
    val results = pairs.map { p ->
        val a = access.getOrPut(p.board.id) { walk(origin, point(p.board)) }
        val b = exit.getOrPut(p.alight.id) { walk(point(p.alight), campus) }
        // Stations without a known point are skipped in the drawn line, not in the stop count.
        val rail = p.line.stops(p.from,p.to).mapNotNull { name -> refs.nodes.firstOrNull { it.label == "${p.line.label} $name" }?.let(::point) }
        val metres = kotlin.math.abs(p.line.km[p.to] - p.line.km[p.from]) * 1000
        val minutes = ceil((a.seconds+b.seconds)/60).toInt() + 5 + p.line.rideMinutes(p.from, p.to)
        RailWalkPreview(p.line,p.from,p.to,p.board,p.alight,a,b,rail,metres,minutes,p.line.currentFare(p.from,p.to)!!)
    }
    return results
}

fun rankRailPreviews(results: List<RailWalkPreview>, ranking: Ranking): RailWalkPreview? {
    val fastest = compareBy<RailWalkPreview> { it.minutes }.thenBy { it.fare }
    val order = when (ranking) {
        Ranking.FASTEST -> fastest
        Ranking.CHEAPEST -> compareBy<RailWalkPreview> { it.fare }.then(fastest)
        Ranking.LEAST_WALKING -> compareBy<RailWalkPreview> { it.access.metres + it.exit.metres }.then(fastest)
    }
    return results.minWithOrNull(order)
}
