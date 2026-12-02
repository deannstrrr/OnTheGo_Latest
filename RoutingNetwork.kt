package com.onthego.qc.domain.model

import kotlin.math.*

data class NetworkNode(val id: String, val label: String, val lat: Double, val lon: Double)
data class RoutingNetwork(val nodes: List<NetworkNode>, val edges: List<Leg>) {
    fun nearby(origin: String?, radiusMetres: Double = 1000.0): List<Pair<NetworkNode, Double>> {
        val parts = origin?.split(',') ?: return emptyList()
        if (parts.size != 2) return emptyList()
        val lat = parts[0].trim().toDoubleOrNull() ?: return emptyList()
        val lon = parts[1].trim().toDoubleOrNull() ?: return emptyList()
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return emptyList()
        return nodes.map { it to distance(lat, lon, it.lat, it.lon) }.filter { it.second <= radiusMetres }.sortedBy { it.second }
    }
    fun plan(origin: String?, destination: String?, ranking: Ranking): List<Journey> {
        val coords = origin?.split(',')?.map { it.trim().toDoubleOrNull() } ?: return emptyList()
        if (coords.size != 2) return emptyList()
        val lat = coords[0] ?: return emptyList()
        val lon = coords[1] ?: return emptyList()
        if (!lat.isFinite() || !lon.isFinite()) return emptyList()
        // No inferred walking paths: require a surveyed origin node at the GPS position.
        val start = nodes.minByOrNull { distance(lat, lon, it.lat, it.lon) } ?: return emptyList()
        if (distance(lat, lon, start.lat, start.lon) > 10.0) return emptyList()
        val end = nodes.singleOrNull { it.label == destination } ?: return emptyList()
        val labels = nodes.associate { it.id to it.label }
        return CommuteEngine.plan(edges, start.id, end.id, ranking).map { journey ->
            Journey(journey.legs.map { it.copy(from = labels.getValue(it.from), to = labels.getValue(it.to)) })
        }
    }
    companion object {
        private fun distance(a: Double, b: Double, c: Double, d: Double): Double {
            val h = sin(Math.toRadians(c-a)/2).pow(2) + cos(Math.toRadians(a))*cos(Math.toRadians(c))*sin(Math.toRadians(d-b)/2).pow(2)
            return 12742000 * asin(sqrt(h.coerceIn(0.0, 1.0)))
        }
        fun parse(text: String): RoutingNetwork {
            val rows = text.lineSequence().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }.toList()
            require(rows.all { it.first() == "NODE" || it.first() == "EDGE" })
            val nodes = rows.filter { it.first() == "NODE" }.map { r ->
                require(r.size == 5)
                NetworkNode(r[1], r[2], r[3].toDouble(), r[4].toDouble()).also { require(it.id.isNotBlank() && it.label.isNotBlank() && it.lat in -90.0..90.0 && it.lon in -180.0..180.0) }
            }
            val ids = nodes.map { it.id }.toSet()
            require(ids.size == nodes.size)
            val edges = rows.filter { it.first() == "EDGE" }.map { r ->
                require(r.size == 11 && r[1] in ids && r[2] in ids && r[1] != r[2] && r[10].startsWith("https://"))
                Leg(r[1], r[2], r[3], r[4], r[5].toInt(), r[6].toInt(), r[8].toBooleanStrict(), r[9].toBooleanStrict(), if (r[7] == "?") null else r[7].toInt()).also { require(it.minutes > 0 && it.metres >= 0 && (it.fareCentavos == null || it.fareCentavos >= 0)) }
            }
            return RoutingNetwork(nodes, edges)
        }
    }
}
