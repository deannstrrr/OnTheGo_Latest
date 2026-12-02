package com.onthego.qc

import com.onthego.qc.data.commute.outsideWalkingPath
import com.onthego.qc.data.commute.railBusOptions
import com.onthego.qc.data.commute.TravelMode
import com.onthego.qc.data.remote.WalkResult
import com.onthego.qc.domain.model.*
import java.io.File
import org.junit.Test
import org.osmdroid.util.GeoPoint

class ReleaseChecks {
    @Test fun walkingTradeoffsFromReportedTrip() {
        val walk = 24 * 60.0
        check(!com.onthego.qc.data.commute.worthTakingTransit(walk, 2000.0, 67 * 60.0, 1400.0))
        check(!com.onthego.qc.data.commute.worthTakingTransit(walk, 2000.0, 36 * 60.0, 1900.0))
        check(!com.onthego.qc.data.commute.worthTakingTransit(walk, 2000.0, 31 * 60.0, 1700.0))
        check(com.onthego.qc.data.commute.worthTakingTransit(walk, 2000.0, 27 * 60.0, 1200.0))
        check(com.onthego.qc.data.commute.worthTakingTransit(walk, 2000.0, 19 * 60.0, 1800.0))
    }

    @Test fun reportedTripKeepsSingleRideAlternatives() {
        val walk = WalkResult(2000.0, 1440.0, emptyList())
        fun route(id: String, mode: TravelMode, minutes: Int, metres: Double, rides: Int) =
            com.onthego.qc.data.commute.RouteOption(
                id, mode, id, minutes, 0, metres,
                List(rides) {
                    com.onthego.qc.data.commute.RouteLeg(mode, id, "", emptyList(), 500.0, minutes * 60.0 / rides)
                }, emptyList(), true, emptySet(),
            )
        val options = com.onthego.qc.data.commute.buildRouteOptions(
            "CIIT Interweave", walk, emptyList(), null, Ranking.FASTEST, Double.POSITIVE_INFINITY,
            road = listOf(
                route("T210", TravelMode.JEEPNEY, 31, 1700.0, 1),
                route("Bus 3", TravelMode.BUS, 36, 1900.0, 1),
                route("Bus 6 + 3", TravelMode.BUS, 67, 1400.0, 2),
            ), roadDelayPercent = 0,
        )
        check(options.first().mode == TravelMode.WALK)
        check(options.filter { it.transitAlternative }.map { it.id } == listOf("T210", "Bus 3"))
        check(options.none { it.id == "Bus 6 + 3" })
    }

    @Test fun domainSmokeScripts() {
        listOf(
            "BusAdaptive", "BusGeography", "BusReference", "Engine", "Geography",
            "JourneyPolicy", "Multimodal", "OnlineChoice", "RailLine", "RailNetwork", "RailPilot", "RouteOptions",
            "Guidance", "RailTrip",
        ).forEach { name ->
            val entry = Class.forName("${name}SmokeKt").declaredMethods.single { it.name == "main" && it.parameterCount == 0 }
            entry.invoke(null)
        }
    }

    @Test fun directionalBusTransferKeepsWholeRides() {
        val first = BusReference(4, listOf("First", "Intermediate", "Hub"), "")
        val second = BusReference(6, listOf("Hub", "Final"), "", inbound = true)
        val origin = BusPoint(14.700, 121.040)
        val hub = BusPoint(14.665, 121.050)
        val campus = BusPoint(14.630, 121.040)
        val points = mapOf(
            (4 to 0) to origin, (4 to 1) to BusPoint(14.682, 121.045), (4 to 2) to hub,
            (-6 to 0) to hub, (-6 to 1) to campus,
        )
        val result = busTransfers(origin, campus, listOf(first, second), points).single()
        check(result.first.from == 0 && result.first.to == 2)
        check(result.second.from == 0 && result.second.to == 1)
        check(result.gapMetres == 0.0)
        check(busTransfers(campus, origin, listOf(first, second), points).isEmpty())
    }

    @Test fun busAndRailTransferUsesPublishedDirectionAndRailFare() {
        val origin = GeoPoint(14.700, 121.04)
        val board = NetworkNode("north", "MRT-3 North Avenue", 14.6524, 121.0321)
        val middle = NetworkNode("quezon", "MRT-3 Quezon Avenue", 14.6425, 121.0387)
        val alight = NetworkNode("kamuning", "MRT-3 GMA-Kamuning", 14.6351, 121.0433)
        val campus = GeoPoint(14.635, 121.041)
        val route = BusReference(5, listOf("Origin stop", "North Avenue stop"), "")
        val points = mapOf((5 to 0) to BusPoint(14.699, 121.04), (5 to 1) to BusPoint(14.6525, 121.0321))
        val options = railBusOptions(origin, campus, "CIIT", RoutingNetwork(listOf(board, middle, alight), emptyList()), listOf(route), points) { a, b ->
            val metres = a.distanceToAsDouble(b)
            WalkResult(metres, metres / 1.3, listOf(a, b))
        }
        val option = options.single()
        check(option.legs.map { it.mode } == listOf(TravelMode.WALK, TravelMode.BUS, TravelMode.WALK, TravelMode.RAIL, TravelMode.WALK))
        check(option.fareCentavos == RailLine.MRT3.currentFare(0, 2))
        check(option.navigable)
    }

    @Test fun walkingDeviationUsesSegmentsAndAccuracy() {
        val path = listOf(GeoPoint(14.63, 121.04), GeoPoint(14.64, 121.04))
        check(!outsideWalkingPath(GeoPoint(14.635, 121.04), path, 10.0))
        check(outsideWalkingPath(GeoPoint(14.635, 121.041), path, 10.0))
        check(!outsideWalkingPath(GeoPoint(14.635, 121.0405), path, 30.0))
        check(!outsideWalkingPath(GeoPoint(14.635, 121.041), emptyList(), 10.0))
    }

    @Test fun packagedDatasetHasUniqueDirectionalEdges() {
        val assets = File("src/main/assets").takeIf { it.isDirectory } ?: File("app/src/main/assets")
        val road = RoutingNetwork.parse(assets.resolve("routing_network.tsv").readText())
        check(road.nodes.isNotEmpty())
        check(road.edges.size == road.edges.distinctBy { Triple(it.from, it.to, it.service) }.size)
        check(road.edges.all { it.metres > 0 && it.fareCentavos != null && it.service.isNotBlank() })
        check(road.nodes.all { it.lat in 14.55..14.80 && it.lon in 120.95..121.16 })
        check(RoutingNetwork.parse(assets.resolve("rail_reference.tsv").readText()).nodes.isNotEmpty())
        val directions = BusReferences.directions
        check(directions.map { it.directionKey }.toSet() == ((-8..-1) + (1..8)).toSet())
        check(directions.map { it.number }.toSet() == (1..8).toSet())
        check(directions.all { it.stops.size == it.stops.distinct().size && it.source.startsWith("https://") })
    }
}
