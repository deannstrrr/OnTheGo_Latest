package com.onthego.qc.domain.model

internal data class BusTransfer(val first: BusCandidate, val second: BusCandidate, val gapMetres: Double)

internal fun busTransfers(
    origin: BusPoint,
    campus: BusPoint,
    routes: List<BusReference>,
    points: Map<Pair<Int, Int>, BusPoint>,
): List<BusTransfer> {
    fun point(route: BusReference, index: Int) = points[route.directionKey to index]?.takeIf { it.valid() }
    val arrivals = routes.flatMap { route ->
        route.stops.indices.flatMap arrivalsAt@{ end ->
            val alight = point(route, end) ?: return@arrivalsAt emptyList()
            val exit = alight.distance(campus)
            if (exit > 1_800) return@arrivalsAt emptyList()
            (0 until end).mapNotNull { start ->
                val board = point(route, start) ?: return@mapNotNull null
                if (board.distance(alight) <= 50) return@mapNotNull null
                BusCandidate(route, start, end, 0.0, exit, busCorridorMetres(route, start, end, points)) to board
            }
        }
    }
    return routes.flatMap { route ->
        route.stops.indices.flatMap boardsAt@{ start ->
            val board = point(route, start) ?: return@boardsAt emptyList()
            val access = origin.distance(board)
            if (access > 2_200) return@boardsAt emptyList()
            (start + 1 until route.stops.size).flatMap alightsAt@{ end ->
                val alight = point(route, end) ?: return@alightsAt emptyList()
                if (board.distance(alight) <= 50) return@alightsAt emptyList()
                val first = BusCandidate(route, start, end, access, 0.0, busCorridorMetres(route, start, end, points))
                arrivals.mapNotNull { (second, transferBoard) ->
                    val gap = alight.distance(transferBoard)
                    if (route.number == second.route.number || gap > 300) null else BusTransfer(first, second, gap)
                }
            }
        }
    }.sortedBy { transfer ->
        val (a, b, gap) = transfer
        val walk = a.access + b.exit + gap
        walk / 1.3 + busScenario(a, 0.0, 0.0, 0.0).seconds + busScenario(b, 0.0, 0.0, 0.0).seconds
    }.distinctBy { it.first.route.directionKey to it.second.route.directionKey }.take(3)
}
