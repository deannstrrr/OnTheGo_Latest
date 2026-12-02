package com.onthego.qc.data.commute

import com.onthego.qc.data.reference.ReferenceKeys
import com.onthego.qc.data.remote.RoutingProblem
import com.onthego.qc.data.remote.WalkResult
import com.onthego.qc.domain.model.RailFares
import com.onthego.qc.domain.model.RailInterchanges
import com.onthego.qc.domain.model.RailLine
import com.onthego.qc.domain.model.RoutingNetwork
import org.osmdroid.util.GeoPoint
import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.ceil

/** One ride on one line between two station indices. */
internal data class RailRide(val line: RailLine, val from: Int, val to: Int)

/** A station-to-station rail itinerary with transfers, before walking paths are added. */
internal data class RailItinerary(val rides: List<RailRide>, val minutes: Double)

/**
 * Fewest-minutes rail itinerary between two stations across MRT-3, LRT-1 and LRT-2, allowing
 * transfers only at [RailInterchanges]. Each boarding adds a 5-minute wait; each transfer adds
 * its walk plus a 3-minute penalty so direct rides win ties.
 */
internal fun railItinerary(start: Pair<RailLine, Int>, goal: Pair<RailLine, Int>): RailItinerary? {
    data class Node(val line: RailLine, val index: Int)
    data class Entry(val node: Node, val cost: Double)
    val best = HashMap<Node, Double>()
    val previous = HashMap<Node, Node>()
    val queue = PriorityQueue<Entry>(compareBy { it.cost })
    val origin = Node(start.first, start.second)
    best[origin] = 5.0
    queue.add(Entry(origin, 5.0))
    fun relax(from: Node, to: Node, cost: Double) {
        if (cost < (best[to] ?: Double.MAX_VALUE)) {
            best[to] = cost; previous[to] = from; queue.add(Entry(to, cost))
        }
    }
    val target = Node(goal.first, goal.second)
    while (queue.isNotEmpty()) {
        val (node, cost) = queue.poll()
        if (cost > (best[node] ?: Double.MAX_VALUE)) continue
        if (node == target) break
        val line = node.line
        for (next in listOf(node.index - 1, node.index + 1)) if (next in line.stations.indices) {
            relax(node, Node(line, next), cost + abs(line.km[next] - line.km[node.index]) / averageKmh(line) * 60)
        }
        val name = line.stations[node.index]
        for (x in RailInterchanges) {
            val other = when {
                x.a == line && x.aStation == name -> Node(x.b, x.b.indexOf(x.bStation))
                x.b == line && x.bStation == name -> Node(x.a, x.a.indexOf(x.aStation))
                else -> null
            } ?: continue
            relax(node, other, cost + x.minutes + 5 + 3)
        }
    }
    val total = best[target] ?: return null
    val path = generateSequence(target) { previous[it] }.toList().asReversed()
    if (path.firstOrNull() != origin) return null
    val rides = mutableListOf<RailRide>()
    var segmentStart = path.first()
    for ((a, b) in path.zipWithNext()) {
        if (a.line != b.line) {
            if (a != segmentStart) rides += RailRide(a.line, segmentStart.index, a.index)
            segmentStart = b
        }
    }
    val last = path.last()
    if (last != segmentStart) rides += RailRide(last.line, segmentStart.index, last.index)
    return RailItinerary(rides, total)
}

private fun averageKmh(line: RailLine): Double =
    abs(line.km.last() - line.km.first()) / line.rideMinutes(0, line.stations.lastIndex) * 60

/**
 * Long-trip rail options with one or two transfers (single-line trips come from [buildRailWalkPreview]).
 * Boarding stations are searched within [accessRadiusMetres] of the origin, widening to 4 km when
 * nothing closer exists; alighting stations within 2.5 km of campus. Only the final shortlist
 * requests real walking paths. Transfer walks use the published interchange distances.
 */
internal fun railTransferOptions(
    origin: GeoPoint,
    campus: GeoPoint,
    campusName: String,
    stations: RoutingNetwork,
    accessRadiusMetres: Double = 2500.0,
    walk: (GeoPoint, GeoPoint) -> WalkResult,
): List<RouteOption> {
    fun locate(label: String) = stations.nodes.firstOrNull { it.label == label }?.let { GeoPoint(it.lat, it.lon) }
    data class Station(val line: RailLine, val index: Int, val point: GeoPoint, val distance: Double)
    fun near(point: GeoPoint, radius: Double) = RailLine.entries.flatMap { line ->
        line.stations.indices.mapNotNull { i ->
            locate(railLabel(line, line.stations[i]))?.let { p -> Station(line, i, p, point.distanceToAsDouble(p)) }
        }
    }.filter { it.distance <= radius }.sortedBy { it.distance }
    val boards = (near(origin, accessRadiusMetres).ifEmpty { near(origin, maxOf(accessRadiusMetres, 4000.0)) })
        .distinctBy { it.line }.take(3)
    val alights = near(campus, 2500.0).distinctBy { it.line }.take(3)
    data class Candidate(val board: Station, val alight: Station, val itinerary: RailItinerary, val score: Double)
    val candidates = boards.flatMap { b ->
        alights.mapNotNull { a ->
            val itinerary = railItinerary(b.line to b.index, a.line to a.index) ?: return@mapNotNull null
            if (itinerary.rides.size < 2) return@mapNotNull null
            Candidate(b, a, itinerary, itinerary.minutes + (b.distance + a.distance) / 1.3 / 60)
        }
    }.sortedBy { it.score }.distinctBy { c -> c.itinerary.rides.map { it.line } }.take(2)

    return candidates.mapNotNull { c ->
        try {
            val access = walk(origin, c.board.point)
            val exit = walk(c.alight.point, campus)
            val legs = mutableListOf<RouteLeg>()
            val boardLabel = railLabel(c.board.line, c.board.line.stations[c.board.index])
            legs += RouteLeg(TravelMode.WALK, "Walk to $boardLabel", distanceLabel(access.metres), access.points, access.metres, access.seconds,
                photoKeys = listOf(ReferenceKeys.station(boardLabel)))
            var fare = 0
            var transferMetres = 0.0
            c.itinerary.rides.forEachIndexed { i, ride ->
                val line = ride.line
                if (i > 0) {
                    val prev = c.itinerary.rides[i - 1]
                    val fromName = prev.line.stations[prev.to]
                    val toName = line.stations[ride.from]
                    val x = RailInterchanges.first {
                        (it.a == prev.line && it.aStation == fromName && it.b == line && it.bStation == toName) ||
                            (it.b == prev.line && it.bStation == fromName && it.a == line && it.aStation == toName)
                    }
                    val a = locate(railLabel(prev.line, fromName))
                    val b = locate(railLabel(line, toName))
                    transferMetres += x.metres
                    legs += RouteLeg(TravelMode.WALK, "Transfer to ${railLabel(line, toName)} via ${x.via}", "${x.metres} m • buy a new ${line.label} ticket",
                        listOfNotNull(a, b), x.metres.toDouble(), x.minutes * 60.0, schematic = true,
                        photoKeys = listOf(ReferenceKeys.station(railLabel(line, toName))))
                }
                val names = line.stops(ride.from, ride.to)
                val points = names.map { locate(railLabel(line, it)) }
                fare += requireNotNull(line.currentFare(ride.from, ride.to))
                val count = abs(ride.to - ride.from)
                legs += RouteLeg(
                    TravelMode.RAIL,
                    "${line.label}: ${names.first()} → ${names.last()}",
                    "$count ${if (count == 1) "stop" else "stops"} • toward ${line.towards(ride.from, ride.to)} • includes about 5 min wait",
                    points.filterNotNull(), abs(line.km[ride.to] - line.km[ride.from]) * 1000,
                    (5 + line.rideMinutes(ride.from, ride.to)) * 60.0, schematic = true, waitSeconds = 300.0,
                    photoKeys = listOf(ReferenceKeys.station(railLabel(line, names.last()))),
                    stops = names.zip(points) { name, point -> NamedStop(name, point) },
                    towards = line.towards(ride.from, ride.to),
                )
            }
            legs += RouteLeg(TravelMode.WALK, "Walk to $campusName", distanceLabel(exit.metres), exit.points, exit.metres, exit.seconds)
            val lines = c.itinerary.rides.map { it.line }
            val discounted = lines.any { it in RailFares.discountedLines } && RailFares.discountActive
            RouteOption(
                id = "RAILX_" + c.itinerary.rides.joinToString("_") { "${it.line.name}${it.from}-${it.to}" },
                mode = TravelMode.RAIL,
                title = lines.joinToString(" + ") { it.label },
                minutes = ceil(legs.sumOf { it.seconds } / 60).toInt(),
                fareCentavos = fare,
                walkingMetres = access.metres + transferMetres + exit.metres,
                legs = legs,
                notes = listOfNotNull(
                    "Each line needs its own ticket or beep tap; fares are added per line.",
                    if (discounted) RailFares.discountNote else null,
                    "LRT-1 and LRT-2 fares are estimated from the published fare formulas. Ride times use average line speeds, not timetables.",
                    "Transfer walks use the station walkway distances; follow the transfer signs inside the stations.",
                ),
                navigable = true,
                badges = emptySet(),
            )
        } catch (e: RoutingProblem.NoRoute) {
            null
        } catch (e: RoutingProblem.OutOfArea) {
            null
        }
    }
}
