package com.onthego.qc.domain.model

import kotlin.math.*
data class BusPoint(val lat: Double, val lon: Double) {
    fun valid() = lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0
    fun distance(other: BusPoint): Double {
        val a = sin(Math.toRadians(other.lat-lat)/2).pow(2) + cos(Math.toRadians(lat))*cos(Math.toRadians(other.lat))*sin(Math.toRadians(other.lon-lon)/2).pow(2)
        return 6371000 * 2 * asin(sqrt(a.coerceIn(0.0,1.0)))
    }
}
data class BusCandidate(val route: BusReference, val from: Int, val to: Int, val access: Double, val exit: Double, val rideMetres: Double? = null)
fun busCandidates(origin: BusPoint, campus: BusPoint, routes: List<BusReference>, points: Map<Pair<Int,Int>,BusPoint>, radius: Double = 1500.0): List<BusCandidate> {
    if (!origin.valid() || !campus.valid() || !radius.isFinite() || radius < 0) return emptyList()
    return routes.flatMap { r -> r.stops.indices.flatMap stops@{ i ->
        val a = points[r.directionKey to i]?.takeIf { it.valid() } ?: return@stops emptyList<BusCandidate>()
        val access = origin.distance(a)
        (i+1 until r.stops.size).mapNotNull { j ->
            val b = points[r.directionKey to j]?.takeIf { it.valid() } ?: return@mapNotNull null
            val exit = campus.distance(b)
            if (access <= radius && exit <= radius && a.distance(b) > 50) BusCandidate(r,i,j,access,exit,busCorridorMetres(r, i, j, points)) else null
        }
    } }.sortedBy { it.access + it.exit }
}

// Explicit scenario, not measured service time.
fun busScenario(c: BusCandidate, accessSeconds: Double, exitSeconds: Double, walkingMetres: Double): JourneyEstimate {
    require(c.from >= 0 && c.to < c.route.stops.size && c.to > c.from)
    require(accessSeconds.isFinite() && exitSeconds.isFinite() && accessSeconds >= 0 && exitSeconds >= 0 && walkingMetres.isFinite() && walkingMetres >= 0)
    val road = c.rideMetres?.let { it / (18.0 / 3.6) + (c.to-c.from)*30.0 } ?: (c.to-c.from)*300.0
    return JourneyEstimate("BUS", accessSeconds+exitSeconds+600.0+road, walkingMetres, 0, road)
}

 data class BusDiscovery(val points: Map<Pair<Int,Int>,BusPoint>, val radius: Double, val candidates: List<BusCandidate>, val nearestAccess: Double?, val nearestExit: Double?) {
    fun status(): String = "${points.size}/${BusReferences.directions.sumOf { it.stops.size }} approximate stop lookups returned. ${candidates.size} directional candidate pairs within ${radius/1000} km at each end. Nearest possible boarding: ${nearestAccess?.toInt()?.let { "$it m" } ?: "unknown"}; nearest possible alighting: ${nearestExit?.toInt()?.let { "$it m" } ?: "unknown"}."
}
fun discoverBusPairs(origin: BusPoint, campus: BusPoint, routes: List<BusReference>, points: Map<Pair<Int,Int>,BusPoint>): BusDiscovery {
    val radii = listOf(1500.0,2500.0,4000.0)
    val attempts = radii.map { it to busCandidates(origin,campus,routes,points,it) }
    val (radius,candidates) = attempts.firstOrNull { it.second.isNotEmpty() } ?: attempts.last()
    val access = routes.flatMap { r -> (0 until r.stops.lastIndex).mapNotNull { points[r.directionKey to it]?.takeIf { p -> p.valid() } } }.minOfOrNull { origin.distance(it) }
    val exit = routes.flatMap { r -> (1 until r.stops.size).mapNotNull { points[r.directionKey to it]?.takeIf { p -> p.valid() } } }.minOfOrNull { campus.distance(it) }
    return BusDiscovery(points,radius,candidates,access,exit)
}


internal fun busCorridorMetres(route: BusReference, from: Int, to: Int, points: Map<Pair<Int, Int>, BusPoint>) =
    (from..to).mapNotNull { points[route.directionKey to it]?.takeIf { point -> point.valid() } }
        .zipWithNext().sumOf { (a, b) -> a.distance(b) } * 1.2
