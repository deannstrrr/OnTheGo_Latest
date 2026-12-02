package com.onthego.qc.domain.model

/** Reviewed adjacent railway segments become through-ride edges, charged once per ride.
 * IDs use LINE:index (e.g. MRT3:0). No inferred reverse links or pedestrian paths.
 */
object RailNetwork {
    fun expand(network: RoutingNetwork): RoutingNetwork {
        val ids = network.nodes.map { it.id }.toSet()
        val segments = network.edges.filter { it.mode == "RAIL_SEGMENT" && it.verified && it.available }
        val rides = mutableListOf<Leg>()
        for (line in RailLine.entries) {
            for (from in line.stations.indices) for (to in line.stations.indices) {
                val fare = line.fare(from, to) ?: continue
                val indices = if (from < to) from..to else from downTo to
                val path = indices.map { "${line.name}:$it" }
                if (!path.all { it in ids }) continue
                val legs = path.zipWithNext().map { (a,b) -> segments.singleOrNull { it.from == a && it.to == b && it.service == line.label } }
                if (legs.any { it == null }) continue
                val reviewed = legs.filterNotNull()
                rides.add(Leg(path.first(), path.last(), "RAIL", line.label, reviewed.sumOf { it.minutes }, reviewed.sumOf { it.metres }, true, true, fare))
            }
        }
        return network.copy(edges = network.edges.filter { it.mode != "RAIL_SEGMENT" } + rides)
    }
}
