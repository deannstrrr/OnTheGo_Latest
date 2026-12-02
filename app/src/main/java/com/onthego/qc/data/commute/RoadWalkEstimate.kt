package com.onthego.qc.data.commute

import com.onthego.qc.domain.model.RoutingNetwork
import com.onthego.qc.data.remote.WalkResult
import org.osmdroid.util.GeoPoint

/** Direct service segments only; each reviewed edge must describe a complete board-to-alight ride. */
internal fun roadOptions(network: RoutingNetwork, origin: GeoPoint, end: GeoPoint,
    campus: String, walk: (GeoPoint, GeoPoint) -> WalkResult): List<RouteOption> {
    val nodes = network.nodes.associateBy { it.id }
    return listOf(TravelMode.JEEPNEY, TravelMode.MODERN_PUV, TravelMode.UV_EXPRESS).mapNotNull { mode ->
        val candidates = network.edges.filter { it.mode == mode.name && it.verified && it.available && it.fareCentavos != null }
            .mapNotNull edgeLoop@{ edge ->
                val a = nodes[edge.from] ?: return@edgeLoop null
                val b = nodes[edge.to] ?: return@edgeLoop null
                val start = GeoPoint(a.lat, a.lon)
                val finish = GeoPoint(b.lat, b.lon)
                val access = origin.distanceToAsDouble(start)
                val exit = end.distanceToAsDouble(finish)
                if (access > 1500 || exit > 1500 || edge.metres <= 0) null
                else Triple(edge, start, finish) to (access + exit + edge.minutes * 75)
            }.sortedBy { it.second }.take(3)
        val options = candidates.map { candidate ->
        val (edge, start, finish) = candidate.first
        val access = walk(origin, start)
        val exit = walk(finish, end)
        val board = nodes.getValue(edge.from).label
        val alight = nodes.getValue(edge.to).label
        val ride = edge.minutes * 60.0
        val wait = 300.0
        RouteOption(mode.name, mode, edge.service, kotlin.math.ceil((access.seconds + ride + wait + exit.seconds)/60).toInt(),
            requireNotNull(edge.fareCentavos), access.metres + exit.metres,
            listOf(RouteLeg(TravelMode.WALK, "Walk to $board", distanceLabel(access.metres), access.points, access.metres, access.seconds),
                RouteLeg(mode, "Board ${edge.service} at $board; alight at $alight", "Estimated 5 min wait", listOf(start, finish), edge.metres.toDouble(), ride + wait, schematic = true, waitSeconds = wait),
                RouteLeg(TravelMode.WALK, "Walk to $campus", distanceLabel(exit.metres), exit.points, exit.metres, exit.seconds)),
            listOf("Reviewed service segment; estimated fare and wait. Map shows stop-to-stop line, not road geometry."), false, setOf(RouteBadge.EXPERIMENTAL))
        }
        options.minWithOrNull(compareBy<RouteOption> { it.minutes }.thenBy { it.walkingMetres }.thenBy { it.fareCentavos })
    }
}
