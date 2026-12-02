package com.onthego.qc.data.commute

import com.onthego.qc.domain.model.RoutingNetwork
import com.onthego.qc.data.remote.RoutingProblem
import com.onthego.qc.data.remote.WalkResult
import org.osmdroid.util.GeoPoint

/** Direct service segments only; each reviewed edge must describe a complete board-to-alight ride. */
internal fun roadOptions(network: RoutingNetwork, origin: GeoPoint, end: GeoPoint,
    campus: String, railRefs: RoutingNetwork = RoutingNetwork(emptyList(), emptyList()), walk: (GeoPoint, GeoPoint) -> WalkResult): List<RouteOption> {
    val nodes = (network.nodes + railRefs.nodes).associateBy { it.id }
    // Reuse identical walking connections across competing services and transfers.
    val walkingCache = mutableMapOf<List<Double>, WalkResult>()
    fun cachedWalk(a: GeoPoint, b: GeoPoint): WalkResult =
        walkingCache.getOrPut(listOf(a.latitude, a.longitude, b.latitude, b.longitude)) { walk(a, b) }
    // Search adjacent corridors as well as campus streets; actual walking paths
    // and the user's total walking preference determine final eligibility.
    val accessRadius = 2200.0
    val exitRadius = 1800.0
    // Ordered corridor anchors, not surveyed road geometry. Keep schematic styling.
    val corridors = listOf(
        listOf("t210_2110", "t210_2111", "t210_2118", "t210_2119", "t210_2120", "t210_2121", "t210_2122"),
        listOf("t223_2256", "t223_2255", "t223_2254", "t223_2253", "t223_2250", "t223_2251", "t223_2252", "t223_2116", "t223_2115", "t223_2114", "t223_2113", "t223_2111"),
        listOf("m303_2103", "m303_2102", "m303_2101", "m303_4500", "m303_4499", "m303_4497", "m303_4439", "m303_4440", "m303_4436", "m303_4435")
,
        listOf("fv_851", "fv_848", "fv_839", "fv_842", "fv_988", "fv_985", "fv_993", "fv_996", "fv_999", "fv_1002", "fv_1005", "fv_1008", "fv_1011", "fv_1014", "fv_2249", "fv_2252", "fv_2114", "fv_2111"),
        listOf("hist_725430_LTFRB_850", "hist_725430_LTFRB_837", "hist_725430_LTFRB_840", "hist_725430_LTFRB_990", "hist_725430_LTFRB_987", "hist_725430_LTFRB_991", "hist_725430_LTFRB_994", "hist_725430_LTFRB_997", "hist_725430_LTFRB_1000", "hist_725430_LTFRB_1003", "hist_725430_LTFRB_1006", "hist_725430_LTFRB_1009", "hist_725430_LTFRB_1012", "hist_725430_LTFRB_2247", "hist_725430_LTFRB_2250", "hist_725430_LTFRB_2116", "hist_725430_LTFRB_2113", "hist_725430_LTFRB_2111"),
        listOf("hist_726345_LTFRB_1011", "hist_726345_LTFRB_1014", "hist_726345_LTFRB_2249", "hist_726345_LTFRB_2252", "hist_726345_LTFRB_2114", "hist_726345_LTFRB_2111")
    )
    // Generated node IDs encode trip and original stop sequence.
    // Require a continuous chain of adjacent enabled edges to avoid bridging
    // gaps where the historical importer excluded stops outside QC.
    val historicalGroups = network.nodes.filter { it.id.startsWith("exp_") || it.id.startsWith("east_") }
        .groupBy { it.id.substringBeforeLast("_") }
        .mapValues { (_, group) -> group.sortedBy { it.id.substringAfterLast("_").toIntOrNull() ?: Int.MAX_VALUE }.map { it.id } }
    val enabledPairs = network.edges.filter { it.verified && it.available }.map { it.from to it.to }.toHashSet()
    fun historicalOrder(from: String, to: String): List<String>? {
        val group = historicalGroups[from.substringBeforeLast("_")] ?: return null
        val a = group.indexOf(from)
        val b = group.indexOf(to)
        if (a < 0 || b <= a) return null
        val segment = group.subList(a, b + 1)
        return segment.takeIf { it.zipWithNext().all { pair -> pair in enabledPairs } }
    }
    fun corridorPoints(from: String, to: String): List<GeoPoint> {
        val order = corridors.firstOrNull { from in it && to in it }
            ?: historicalOrder(from, to)
        val ids = if (order == null) listOf(from, to) else {
            val a = order.indexOf(from)
            val b = order.indexOf(to)
            if (a <= b) order.subList(a, b + 1) else order.subList(b, a + 1).asReversed()
        }
        return ids.mapNotNull { nodes[it]?.let { n -> GeoPoint(n.lat, n.lon) } }
    }
    // Keep separate candidate pools for time, walking and ride coverage.
    fun serviceLabel(service: String): String = when {
        service.startsWith("T210 toward ") -> "Jeepney T210: Project 2 & 3–Pantranco via Kamuning/Timog | toward " + service.substringAfter(" toward ")
        service.startsWith("303 toward ") || service.startsWith("M303 toward ") -> "Modern PUV 303: Roces Super Palengke–Cubao (Diamond) | toward " + service.substringAfter(" toward ")
        else -> service
    }
    val direct = listOf(TravelMode.JEEPNEY, TravelMode.MODERN_PUV, TravelMode.UV_EXPRESS, TravelMode.BUS).flatMap { mode ->
        val candidates = network.edges.filter { it.mode == mode.name && it.verified && it.available && it.fareCentavos != null }
            .mapNotNull edgeLoop@{ edge ->
                val a = nodes[edge.from] ?: return@edgeLoop null
                val b = nodes[edge.to] ?: return@edgeLoop null
                val start = GeoPoint(a.lat, a.lon)
                val finish = GeoPoint(b.lat, b.lon)
                val access = origin.distanceToAsDouble(start)
                val exit = end.distanceToAsDouble(finish)
                if (access > accessRadius || exit > exitRadius || edge.metres <= 0) null
                else Triple(edge, start, finish) to (access + exit)
            }
        // Let distinct services compete, rather than letting one corridor monopolize the shortlist.
        val groups = candidates.groupBy { it.first.first.service }.values
        val serviceWinners = groups.map { group -> group.minBy { it.second + it.first.first.minutes * 75 } }
            .sortedBy { it.second + it.first.first.minutes * 75 }.take(4)
        val candidatesByTime = candidates.sortedBy { it.second + it.first.first.minutes * 75 }.take(2)
        val candidatesByWalking = candidates.sortedBy { it.second }.take(2)
        val candidatesByRide = candidates.sortedByDescending { it.first.first.metres }.take(2)
        val shortlist = (serviceWinners + candidatesByWalking + candidatesByTime + candidatesByRide).distinctBy { it.first.first }.take(8)
        val options = shortlist.mapNotNull { candidate ->
        try {
        val (edge, start, finish) = candidate.first
        val access = cachedWalk(origin, start)
        val exit = cachedWalk(finish, end)
        val board = nodes.getValue(edge.from).label
        val alight = nodes.getValue(edge.to).label
        val ride = edge.minutes * 60.0
        val wait = 300.0
        RouteOption("${mode.name}_${edge.service}_${edge.from}_${edge.to}", mode, serviceLabel(edge.service), kotlin.math.ceil((access.seconds + ride + wait + exit.seconds)/60).toInt(),
            requireNotNull(edge.fareCentavos), access.metres + exit.metres,
            listOf(RouteLeg(TravelMode.WALK, "Walk toward $board (approx. 100 m radius)", distanceLabel(access.metres), access.points, access.metres, access.seconds),
                RouteLeg(mode, "Look for ${serviceLabel(edge.service)} near $board; ask to alight near $alight", "Estimated 5 min wait", corridorPoints(edge.from, edge.to), edge.metres.toDouble(), ride + wait, schematic = true, waitSeconds = wait,
                    stops = listOf(NamedStop(board, start), NamedStop(alight, finish)), towards = edge.service.substringAfter(" toward ", "").ifBlank { null }),
                RouteLeg(TravelMode.WALK, "Walk to $campus", distanceLabel(exit.metres), exit.points, exit.metres, exit.seconds)),
            listOf((if (edge.service.contains("[unverified]")) "Historical single-source corridor; current operation unverified. " else "Corroborated corridor, not confirmed current operation. ") + "Pickup and drop-off zones are approximate (100 m radius); use designated loading areas and confirm direction with driver. Fare and waiting time are assumptions. Map connects approximate corridor anchors, not actual road geometry."), false, setOf(RouteBadge.EXPERIMENTAL))
        } catch (e: RoutingProblem.NoRoute) { null } catch (e: RoutingProblem.OutOfArea) { null }
        }
        options
    }

    // At most one transfer; shortlist before making walking backend requests.
    val railPaths = mutableMapOf<Pair<String,String>, List<GeoPoint>>()
    val railEdges = com.onthego.qc.domain.model.RailLine.entries.flatMap { line ->
        val stations = line.stations.map { name -> railRefs.nodes.firstOrNull { it.label == "${line.label} $name" } }
        stations.indices.flatMap { from -> stations.indices.mapNotNull { to ->
            val fare = line.currentFare(from,to) ?: return@mapNotNull null
            val a = stations[from] ?: return@mapNotNull null
            val b = stations[to] ?: return@mapNotNull null
            val path = line.stops(from,to).map { name ->
                val n = stations[line.stations.indexOf(name)] ?: return@mapNotNull null
                GeoPoint(n.lat,n.lon)
            }
            val metres = path.zipWithNext().sumOf { (x,y) -> x.distanceToAsDouble(y) }.toInt()
            railPaths[a.id to b.id] = path
            com.onthego.qc.domain.model.Leg(a.id,b.id,"RAIL",line.label,line.rideMinutes(from,to),metres,true,true,fare)
        } }
    }
    fun ridePoints(a: String,b: String) = railPaths[a to b] ?: corridorPoints(a,b)
    val edges = (network.edges + railEdges).filter { it.verified && it.available && it.fareCentavos != null && it.metres > 0 && it.from in nodes && it.to in nodes && it.mode in setOf("JEEPNEY", "MODERN_PUV", "UV_EXPRESS", "BUS", "RAIL") }
    fun point(id: String): GeoPoint? = nodes[id]?.let { GeoPoint(it.lat, it.lon) }
    data class Transfer(val first: com.onthego.qc.domain.model.Leg, val second: com.onthego.qc.domain.model.Leg, val score: Double)
    val arrivals = edges.filter { point(it.to)?.distanceToAsDouble(end)?.let { d -> d <= exitRadius } == true }
    // Group by boarding node so proximity is evaluated once per distinct transfer location.
    val arrivalsByBoard = arrivals.groupBy { it.from }
    val nearbyArrivals = mutableMapOf<String, List<com.onthego.qc.domain.model.Leg>>()
    val transfers = edges.filter { point(it.from)?.distanceToAsDouble(origin)?.let { d -> d <= accessRadius } == true }.flatMap { a ->
        val nearby = nearbyArrivals.getOrPut(a.to) {
            val alight = point(a.to)!!
            arrivalsByBoard.filterKeys { id -> alight.distanceToAsDouble(point(id)!!) <= 350 }
                .values.flatten()
        }
        nearby.mapNotNull { b ->
            if (a.service.substringBefore(" toward ") == b.service.substringBefore(" toward ") || a.from == b.to) return@mapNotNull null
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
            val access = cachedWalk(origin, p)
            val transfer = if (q.distanceToAsDouble(s) > 10) cachedWalk(q, s) else null
            val exit = cachedWalk(u, end)
            if (transfer != null && transfer.metres > 600) return@mapNotNull null
            val legs = mutableListOf(RouteLeg(TravelMode.WALK, "Walk toward ${nodes.getValue(a.from).label}", distanceLabel(access.metres), access.points, access.metres, access.seconds))
            legs.add(RouteLeg(am, "Look for ${serviceLabel(a.service)}; alight near ${nodes.getValue(a.to).label}", "Estimated 5 min wait", ridePoints(a.from, a.to), a.metres.toDouble(), a.minutes*60.0+300, schematic = true, waitSeconds = 300.0))
            if (transfer != null) legs.add(RouteLeg(TravelMode.WALK, "Transfer toward ${nodes.getValue(b.from).label}", distanceLabel(transfer.metres), transfer.points, transfer.metres, transfer.seconds))
            legs.add(RouteLeg(bm, "Look for ${serviceLabel(b.service)}; alight near ${nodes.getValue(b.to).label}", "Estimated 5 min wait", ridePoints(b.from, b.to), b.metres.toDouble(), b.minutes*60.0+300, schematic = true, waitSeconds = 300.0))
            legs.add(RouteLeg(TravelMode.WALK, "Walk to $campus", distanceLabel(exit.metres), exit.points, exit.metres, exit.seconds))
            RouteOption("transfer_${a.service}_${a.from}_${a.to}_${b.service}_${b.from}_${b.to}", am, "${serviceLabel(a.service)} + ${serviceLabel(b.service)}", kotlin.math.ceil((access.seconds + (transfer?.seconds ?: 0.0) + exit.seconds + (a.minutes+b.minutes)*60 + 600)/60).toInt(), requireNotNull(a.fareCentavos)+requireNotNull(b.fareCentavos), access.metres+(transfer?.metres ?: 0.0)+exit.metres, legs, listOf("Experimental transfer; current operation unconfirmed. Confirm designated loading areas and direction within approximate 100 m zones. Fares, waits and vehicle paths are estimated."), false, setOf(RouteBadge.EXPERIMENTAL))
        } catch (e: RoutingProblem.NoRoute) { null } catch (e: RoutingProblem.OutOfArea) { null }
    }
    // Bounded three-vehicle search: retain a small diverse frontier per boarding
    // location and only request real walking paths for the final shortlist.
    val byBoard = edges.groupBy { it.from }
    val nearbyBoards = mutableMapOf<String, List<String>>()
    fun boardsNear(id: String): List<String> = nearbyBoards.getOrPut(id) {
        byBoard.keys.filter { point(id)!!.distanceToAsDouble(point(it)!!) <= 350 }
    }
    fun serviceKey(e: com.onthego.qc.domain.model.Leg) = e.service.substringBefore(" toward ")
    data class Chain(val rides: List<com.onthego.qc.domain.model.Leg>, val score: Double)
    val firstRides = edges.filter { point(it.from)!!.distanceToAsDouble(origin) <= accessRadius }
        .map { Chain(listOf(it), point(it.from)!!.distanceToAsDouble(origin) + (it.minutes + 5)*75) }
        .groupBy { it.rides.last().to }.values.flatMap { group -> group.sortedBy { it.score }.distinctBy { serviceKey(it.rides.first()) }.take(3) }
    fun extend(chain: Chain, final: Boolean): List<Chain> {
        val last = chain.rides.last()
        return boardsNear(last.to).flatMap { board ->
            byBoard.getValue(board).mapNotNull { e ->
                if (chain.rides.any { serviceKey(it) == serviceKey(e) || it.from == e.to || it.to == e.to }) return@mapNotNull null
                val exit = point(e.to)!!.distanceToAsDouble(end)
                if (final && exit > exitRadius) return@mapNotNull null
                val gap = point(last.to)!!.distanceToAsDouble(point(board)!!)
                Chain(chain.rides + e, chain.score + gap + (e.minutes + 8)*75 + if (final) exit else 0.0)
            }
        }
    }
    val middle = firstRides.flatMap { extend(it, false) }
        .groupBy { it.rides.last().to }.values.flatMap { group -> group.sortedBy { it.score }.distinctBy { it.rides.map { e -> serviceKey(e) } }.take(3) }
    val three = middle.flatMap { extend(it, true) }.sortedBy { it.score }
        .distinctBy { it.rides.map { e -> serviceKey(e) } }.take(2).mapNotNull { chain ->
        try {
            val rides = chain.rides
            val access = cachedWalk(origin, point(rides.first().from)!!)
            val exit = cachedWalk(point(rides.last().to)!!, end)
            val legs = mutableListOf(RouteLeg(TravelMode.WALK, "Walk toward ${nodes.getValue(rides.first().from).label}", distanceLabel(access.metres), access.points, access.metres, access.seconds))
            for ((i, e) in rides.withIndex()) {
                if (i > 0) {
                    val a = point(rides[i-1].to)!!
                    val b = point(e.from)!!
                    if (a.distanceToAsDouble(b) > 10) {
                        val w = cachedWalk(a,b)
                        if (w.metres > 600) return@mapNotNull null
                        legs.add(RouteLeg(TravelMode.WALK, "Transfer toward ${nodes.getValue(e.from).label}", distanceLabel(w.metres), w.points, w.metres, w.seconds))
                    }
                }
                legs.add(RouteLeg(TravelMode.valueOf(e.mode), "Look for ${serviceLabel(e.service)} near ${nodes.getValue(e.from).label}; alight near ${nodes.getValue(e.to).label}", "Estimated 5 min wait", ridePoints(e.from,e.to), e.metres.toDouble(), e.minutes*60.0+300, schematic = true, waitSeconds = 300.0))
            }
            legs.add(RouteLeg(TravelMode.WALK, "Walk to $campus", distanceLabel(exit.metres), exit.points, exit.metres, exit.seconds))
            RouteOption("three_" + rides.joinToString("_") { it.from + "_" + it.to + "_" + it.service }, TravelMode.valueOf(rides.first().mode), rides.joinToString(" + ") { serviceLabel(it.service) }, kotlin.math.ceil(legs.sumOf { it.seconds }/60).toInt(), rides.sumOf { requireNotNull(it.fareCentavos) }, legs.filter { it.mode == TravelMode.WALK }.sumOf { it.metres }, legs, listOf("Experimental two-transfer journey. Confirm current services and designated loading areas; fares, waits and paths are estimated."), false, setOf(RouteBadge.EXPERIMENTAL))
        } catch (e: RoutingProblem.NoRoute) { null } catch (e: RoutingProblem.OutOfArea) { null }
    }
    return direct + combined + three
}
