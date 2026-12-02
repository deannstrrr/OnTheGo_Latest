package com.onthego.qc.data.commute

import com.onthego.qc.domain.model.RoutingNetwork
import com.onthego.qc.data.remote.WalkResult
import org.osmdroid.util.GeoPoint

/** Direct service segments only; each reviewed edge must describe a complete board-to-alight ride. */
internal fun roadOptions(network: RoutingNetwork, origin: GeoPoint, end: GeoPoint,
    campus: String, walk: (GeoPoint, GeoPoint) -> WalkResult): List<RouteOption> {
    val nodes = network.nodes.associateBy { it.id }
    val direct = listOf(TravelMode.JEEPNEY, TravelMode.MODERN_PUV, TravelMode.UV_EXPRESS).mapNotNull { mode ->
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
        val options = candidates.mapNotNull { candidate ->
        try {
        val (edge, start, finish) = candidate.first
        val access = walk(origin, start)
        val exit = walk(finish, end)
        val board = nodes.getValue(edge.from).label
        val alight = nodes.getValue(edge.to).label
        val ride = edge.minutes * 60.0
        val wait = 300.0
        RouteOption(mode.name, mode, edge.service, kotlin.math.ceil((access.seconds + ride + wait + exit.seconds)/60).toInt(),
            requireNotNull(edge.fareCentavos), access.metres + exit.metres,
            listOf(RouteLeg(TravelMode.WALK, "Walk toward $board (approx. 100 m radius)", distanceLabel(access.metres), access.points, access.metres, access.seconds),
                RouteLeg(mode, "Look for ${edge.service} near $board; ask to alight near $alight", "Estimated 5 min wait", listOf(start, finish), edge.metres.toDouble(), ride + wait, schematic = true, waitSeconds = wait),
                RouteLeg(TravelMode.WALK, "Walk to $campus", distanceLabel(exit.metres), exit.points, exit.metres, exit.seconds)),
            listOf("Corroborated corridor, not confirmed current operation. Pickup and drop-off zones are approximate (100 m radius); use designated loading areas and confirm direction with driver. Fare and waiting time are assumptions. Map shows stop-to-stop line, not road geometry."), false, setOf(RouteBadge.EXPERIMENTAL))
        } catch (e: java.io.IOException) { null }
        }
        options.minWithOrNull(compareBy<RouteOption> { it.minutes }.thenBy { it.walkingMetres }.thenBy { it.fareCentavos })
    }

    // At most one transfer; shortlist before making walking backend requests.
    val edges = network.edges.filter { it.verified && it.available && it.fareCentavos != null && it.metres > 0 }
    fun point(id: String): GeoPoint? = nodes[id]?.let { GeoPoint(it.lat, it.lon) }
    data class Transfer(val first: com.onthego.qc.domain.model.Leg, val second: com.onthego.qc.domain.model.Leg, val score: Double)
    val arrivals = edges.filter { point(it.to)?.distanceToAsDouble(end)?.let { d -> d <= 1500 } == true }
    val transfers = edges.filter { point(it.from)?.distanceToAsDouble(origin)?.let { d -> d <= 1500 } == true }.flatMap { a ->
        arrivals.mapNotNull { b ->
            if (a.service == b.service || a.from == b.to) return@mapNotNull null
            val gap = point(a.to)!!.distanceToAsDouble(point(b.from)!!)
            if (gap > 350) null else Transfer(a, b, point(a.from)!!.distanceToAsDouble(origin) + gap + point(b.to)!!.distanceToAsDouble(end) + (a.minutes + b.minutes + 5)*75)
        }
    }.sortedBy { it.score }.take(2)
    val combined = transfers.mapNotNull { t ->
        val a = t.first
        val b = t.second
        val am = TravelMode.entries.firstOrNull { it.name == a.mode } ?: return@mapNotNull null
        val bm = TravelMode.entries.firstOrNull { it.name == b.mode } ?: return@mapNotNull null
        try {
            val p = point(a.from)!!
            val q = point(a.to)!!
            val s = point(b.from)!!
            val u = point(b.to)!!
            val access = walk(origin, p)
            val transfer = if (q.distanceToAsDouble(s) > 10) walk(q, s) else null
            val exit = walk(u, end)
            if (transfer != null && transfer.metres > 600) return@mapNotNull null
            val legs = mutableListOf(RouteLeg(TravelMode.WALK, "Walk toward ${nodes.getValue(a.from).label}", distanceLabel(access.metres), access.points, access.metres, access.seconds))
            legs.add(RouteLeg(am, "Look for ${a.service}; alight near ${nodes.getValue(a.to).label}", "Estimated 5 min wait", listOf(p,q), a.metres.toDouble(), a.minutes*60.0+300, schematic = true, waitSeconds = 300.0))
            if (transfer != null) legs.add(RouteLeg(TravelMode.WALK, "Transfer toward ${nodes.getValue(b.from).label}", distanceLabel(transfer.metres), transfer.points, transfer.metres, transfer.seconds))
            legs.add(RouteLeg(bm, "Look for ${b.service}; alight near ${nodes.getValue(b.to).label}", "Estimated 5 min wait", listOf(s,u), b.metres.toDouble(), b.minutes*60.0+300, schematic = true, waitSeconds = 300.0))
            legs.add(RouteLeg(TravelMode.WALK, "Walk to $campus", distanceLabel(exit.metres), exit.points, exit.metres, exit.seconds))
            RouteOption("transfer_${a.from}_${a.to}_${b.from}_${b.to}", am, "${a.service} + ${b.service}", kotlin.math.ceil((access.seconds + (transfer?.seconds ?: 0.0) + exit.seconds + (a.minutes+b.minutes)*60 + 600)/60).toInt(), requireNotNull(a.fareCentavos)+requireNotNull(b.fareCentavos), access.metres+(transfer?.metres ?: 0.0)+exit.metres, legs, listOf("Experimental transfer; current operation unconfirmed. Confirm designated loading areas and direction within approximate 100 m zones. Fares, waits and vehicle paths are estimated."), false, setOf(RouteBadge.EXPERIMENTAL))
        } catch (e: java.io.IOException) { null }
    }
    return direct + combined
}
