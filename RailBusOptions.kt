package com.onthego.qc.data.commute

import com.onthego.qc.data.remote.RoutingProblem
import com.onthego.qc.data.remote.WalkResult
import com.onthego.qc.domain.model.*
import org.osmdroid.util.GeoPoint
import kotlin.math.abs
import kotlin.math.ceil

internal fun railBusOptions(
    origin: GeoPoint,
    campus: GeoPoint,
    campusName: String,
    refs: RoutingNetwork,
    routes: List<BusReference>,
    stops: Map<Pair<Int, Int>, BusPoint>,
    walk: (GeoPoint, GeoPoint) -> WalkResult,
): List<RouteOption> {
    fun NetworkNode.geo() = GeoPoint(lat, lon)
    fun GeoPoint.busPoint() = BusPoint(latitude, longitude)
    fun BusCandidate.geo(index: Int) = stops.getValue(route.directionKey to index).let { GeoPoint(it.lat, it.lon) }
    val stationPairs = RailLine.entries.flatMap { line ->
        val stations = line.stations.map { name -> refs.nodes.firstOrNull { it.label == "${line.label} $name" } }
        stations.indices.flatMap { from ->
            stations.indices.mapNotNull { to ->
                val fare = line.currentFare(from, to) ?: return@mapNotNull null
                val board = stations[from] ?: return@mapNotNull null
                val alight = stations[to] ?: return@mapNotNull null
                val path = line.stops(from, to).map { name ->
                    stations[line.stations.indexOf(name)]?.geo() ?: return@mapNotNull null
                }
                val seconds = (5 + line.rideMinutes(from, to)) * 60.0
                Triple(board, alight, RouteLeg(
                    TravelMode.RAIL, "${line.label}: ${board.label} → ${alight.label}",
                    "Estimated 5 min wait • toward ${line.towards(from, to)}", path, abs(line.km[to] - line.km[from]) * 1000,
                    seconds, schematic = true, waitSeconds = 300.0,
                    stops = line.stops(from, to).zip(path) { name, point -> NamedStop(name, point) },
                    towards = line.towards(from, to),
                )) to fare
            }
        }
    }
    data class Connection(
        val bus: BusCandidate, val rail: RouteLeg, val fare: Int, val busFirst: Boolean,
        val board: GeoPoint, val exit: GeoPoint, val transferFrom: GeoPoint, val transferTo: GeoPoint,
        val boardName: String, val transferName: String, val score: Double,
    )
    val choices = stationPairs.flatMap { (stations, fare) ->
        val (board, alight, rail) = stations
        val boardPoint = board.geo()
        val alightPoint = alight.geo()
        val railAccess = origin.distanceToAsDouble(boardPoint)
        val railExit = campus.distanceToAsDouble(alightPoint)
        val busFirst = if (railExit <= 1_800) busCandidates(origin.busPoint(), boardPoint.busPoint(), routes, stops, 2_200.0)
            .filter { it.exit <= 350 }.map { bus ->
                Connection(bus, rail, fare, true, bus.geo(bus.from), alightPoint, bus.geo(bus.to), boardPoint,
                    bus.route.stops[bus.from], board.label, (bus.access + bus.exit + railExit) / 1.3)
            } else emptyList()
        val railFirst = if (railAccess <= 2_200) busCandidates(alightPoint.busPoint(), campus.busPoint(), routes, stops, 1_800.0)
            .filter { it.access <= 350 }.map { bus ->
                Connection(bus, rail, fare, false, boardPoint, bus.geo(bus.to), alightPoint, bus.geo(bus.from),
                    board.label, bus.route.stops[bus.from], (railAccess + bus.access + bus.exit) / 1.3)
            } else emptyList()
        busFirst + railFirst
    }.sortedBy { it.score + it.rail.seconds + busScenario(it.bus, 0.0, 0.0, 0.0).seconds }
        .distinctBy { Triple(it.bus.route.directionKey, it.rail.title.substringBefore(':'), it.busFirst) }.take(3)

    fun walking(title: String, path: WalkResult) =
        RouteLeg(TravelMode.WALK, title, distanceLabel(path.metres), path.points, path.metres, path.seconds)
    return choices.mapNotNull { c ->
        try {
            val access = walk(origin, c.board)
            val transfer = if (c.transferFrom.distanceToAsDouble(c.transferTo) < 1) {
                WalkResult(0.0, 0.0, listOf(c.transferFrom, c.transferTo))
            } else walk(c.transferFrom, c.transferTo)
            if (transfer.metres > 650) return@mapNotNull null
            val exit = walk(c.exit, campus)
            val bus = busRide(c.bus, stops)
            val first = if (c.busFirst) bus else c.rail
            val second = if (c.busFirst) c.rail else bus
            val legs = listOf(
                walking("Walk to ${c.boardName}", access), first,
                walking("Walk to ${c.transferName} for your transfer", transfer), second,
                walking("Walk to $campusName", exit),
            )
            val busName = "Q City Bus ${c.bus.route.number}"
            val railName = c.rail.title.substringBefore(':')
            val title = if (c.busFirst) "$busName + $railName" else "$railName + $busName"
            RouteOption(
                "RAIL_BUS_${c.bus.route.directionKey}_${c.busFirst}_${c.rail.title}", first.mode, title,
                ceil(legs.sumOf { it.seconds } / 60).toInt(), c.fare,
                access.metres + transfer.metres + exit.metres, legs,
                listOf("Q City Bus is free. Rail fare and waits are estimates. Bus stops are approximate within 100 m. Confirm designated stops and station entrances."),
                true, emptySet(),
            )
        } catch (problem: RoutingProblem.NoRoute) {
            null
        } catch (problem: RoutingProblem.OutOfArea) {
            null
        }
    }
}
