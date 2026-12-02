package com.onthego.qc.presentation.commute

import android.app.Application
import com.onthego.qc.data.campus.Campus
import com.onthego.qc.data.commute.BusLookup
import com.onthego.qc.data.commute.BusWalkEstimate
import com.onthego.qc.data.commute.RailStations
import com.onthego.qc.data.commute.RouteOption
import com.onthego.qc.data.commute.buildBusTransferOptions
import com.onthego.qc.data.commute.buildBusWalkEstimate
import com.onthego.qc.data.commute.buildRailWalkPreview
import com.onthego.qc.data.commute.buildRouteOptions
import com.onthego.qc.data.commute.railBusOptions
import com.onthego.qc.data.commute.railTransferOptions
import com.onthego.qc.data.commute.roadOptions
import com.onthego.qc.data.reference.ReferenceKeys
import com.onthego.qc.data.remote.AnonymousSession
import com.onthego.qc.data.remote.RoutingClient
import com.onthego.qc.data.remote.RoutingProblem
import com.onthego.qc.data.remote.WalkCache
import com.onthego.qc.data.remote.WalkResult
import com.onthego.qc.domain.model.Ranking
import com.onthego.qc.domain.model.RoutingNetwork
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.osmdroid.util.GeoPoint

/**
 * Builds every commute option for one origin → campus search. Shared by the planner screen and by
 * the background guidance service when it re-plans after a missed stop. Call [search] from a
 * main-thread scope: [update] is invoked on the caller's dispatcher as each mode finishes.
 */
class CommutePlanner(private val app: Application, session: AnonymousSession = AnonymousSession(app)) {
    private val routing = RoutingClient(session)
    private val walkCache = WalkCache(routing::walk)
    private val busLookup = BusLookup(app)
    val railStations = RailStations(app)

    /**
     * [walkBudget] caps walking-path requests for this search. The backend allows 25 per minute and
     * 120 per hour per device; re-plans during guidance use a smaller budget.
     */
    suspend fun search(origin: GeoPoint, target: Campus, end: GeoPoint, walkBudget: Int = 20, update: (SearchState) -> Unit = {}): SearchState {
        var state = SearchState(target)
        fun publish(next: SearchState) { state = next; update(next) }
        publish(state)
        coroutineScope { searchModes(origin, target, end, walkBudget, { state }, ::publish) }
        return state
    }

    private suspend fun searchModes(origin: GeoPoint, target: Campus, end: GeoPoint, walkBudget: Int, current: () -> SearchState, publish: (SearchState) -> Unit) = coroutineScope {
        // One search can examine many vehicle options. Keep it below the proxy's
        // 25-requests-per-minute device quota and reserve the direct walk first.
        val remaining = java.util.concurrent.atomic.AtomicInteger(walkBudget)
        fun searchWalk(a: GeoPoint, b: GeoPoint) = walkCache.get(a, b) {
            if (remaining.getAndDecrement() <= 0) throw RoutingProblem.NoRoute
        }
        publish(current().copy(walk = attempt { searchWalk(origin, end) }))
        launch {
            val result = attempt {
                val network = app.assets.open("routing_network.tsv").bufferedReader().use { RoutingNetwork.parse(it.readText()) }
                // Historical inventory stays outside the runtime network.
                roadOptions(network, origin, end, target.title, railStations.network()) { a, b -> searchWalk(a, b) }
            }
            publish(current().copy(road = if (result is ModeResult.Ready && result.value.isEmpty()) ModeResult.Unavailable("No reviewed road service available for this trip yet.") else result))
        }
        launch {
            val result = attempt { buildRailWalkPreview(origin, end, railStations.network()) { a, b -> searchWalk(a, b) } }
            publish(current().copy(rail = if (result is ModeResult.Ready && result.value.isEmpty()) ModeResult.Unavailable("No train stations within walking distance of both ends.") else result))
            // Longer trips: rail itineraries with transfers between MRT-3, LRT-1 and LRT-2.
            val transfers = attempt { railTransferOptions(origin, end, target.title, railStations.network(), walk = ::searchWalk) }
            if (transfers is ModeResult.Ready && transfers.value.isNotEmpty()) publish(current().copy(busTransfers = current().busTransfers + transfers.value))
        }
        launch {
            val result = attempt {
                val discovery = busLookup.discover(origin, end)
                buildBusWalkEstimate(discovery, origin, end) { a, b -> searchWalk(a, b) }
            }
            val bus: ModeResult<BusWalkEstimate> = when (result) {
                is ModeResult.Ready -> result.value?.let { ModeResult.Ready(it) }
                    ?: ModeResult.Unavailable("No Q City Bus itinerary could be built for this trip.")
                is ModeResult.Unavailable -> result
                ModeResult.Loading -> ModeResult.Loading
            }
            publish(current().copy(bus = bus))
            val transfers = attempt { buildBusTransferOptions(busLookup, origin, end, target.title, ::searchWalk) }
            if (transfers is ModeResult.Ready) publish(current().copy(busTransfers = current().busTransfers + transfers.value))
            val mixed = attempt { railBusOptions(origin, end, target.title, railStations.network(), busLookup.directions(), busLookup.points(), ::searchWalk) }
            if (mixed is ModeResult.Ready) publish(current().copy(busTransfers = current().busTransfers + mixed.value))
        }
    }

    /** Ranked display options for a finished or partial search. */
    fun options(state: SearchState, ranking: Ranking, maxWalkingMetres: Double): List<RouteOption> = buildRouteOptions(
        state.campus.title,
        (state.walk as? ModeResult.Ready)?.value,
        (state.rail as? ModeResult.Ready)?.value.orEmpty(),
        (state.bus as? ModeResult.Ready)?.value,
        ranking,
        maxWalkingMetres,
        ReferenceKeys.campus(state.campus),
        (state.road as? ModeResult.Ready)?.value.orEmpty() + state.busTransfers,
    )

    /** Best option that can be guided step by step, preferring ones within the walking limit. */
    suspend fun bestGuidedRoute(origin: GeoPoint, target: Campus, end: GeoPoint, ranking: Ranking, maxWalkingMetres: Double): RouteOption? {
        val final = search(origin, target, end, walkBudget = 12)
        val options = options(final, ranking, maxWalkingMetres).filter { it.navigable }
        return options.firstOrNull { it.withinLimit && !it.experimental } ?: options.firstOrNull { !it.experimental } ?: options.firstOrNull()
    }

    /** One walking path, or null when unavailable. */
    suspend fun walk(from: GeoPoint, to: GeoPoint): WalkResult? = when (val result = attempt { walkCache.get(from, to) }) {
        is ModeResult.Ready -> result.value
        else -> null
    }
}

internal suspend fun <T> attempt(block: () -> T): ModeResult<T> = try {
    ModeResult.Ready(withContext(Dispatchers.IO) { block() })
} catch (e: CancellationException) {
    throw e
} catch (e: RoutingProblem) {
    ModeResult.Unavailable(e.userMessage(), e)
} catch (e: Exception) {
    ModeResult.Unavailable("Couldn't check this option right now.")
}
