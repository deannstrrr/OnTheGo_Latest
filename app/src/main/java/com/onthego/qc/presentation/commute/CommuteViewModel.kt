package com.onthego.qc.presentation.commute

import android.app.Application
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.onthego.qc.data.campus.Campus
import com.onthego.qc.data.campus.CampusLocator
import com.onthego.qc.data.commute.BusLookup
import com.onthego.qc.data.commute.NavigationLeg
import com.onthego.qc.data.local.JourneyLibrary
import com.onthego.qc.data.local.JourneyRecord
import com.onthego.qc.data.commute.BusWalkEstimate
import com.onthego.qc.data.commute.RailWalkPreview
import com.onthego.qc.data.commute.RouteOption
import com.onthego.qc.data.commute.TravelMode
import com.onthego.qc.data.commute.buildBusTransferOptions
import com.onthego.qc.data.commute.buildBusWalkEstimate
import com.onthego.qc.data.commute.buildRailWalkPreview
import com.onthego.qc.data.commute.railBusOptions
import com.onthego.qc.data.commute.roadOptions
import com.onthego.qc.data.commute.buildRouteOptions
import com.onthego.qc.data.location.LocationFix
import com.onthego.qc.data.location.hasLocationPermission
import com.onthego.qc.data.location.readCurrentLocation
import com.onthego.qc.data.reference.ReferenceImageRepository
import com.onthego.qc.data.reference.ReferenceKeys
import com.onthego.qc.data.reference.ReferenceLibrary
import com.onthego.qc.data.remote.AnonymousSession
import com.onthego.qc.data.remote.RoutingClient
import com.onthego.qc.data.remote.RoutingConfig
import com.onthego.qc.data.remote.RoutingProblem
import com.onthego.qc.data.remote.WalkCache
import com.onthego.qc.data.remote.WalkResult
import com.onthego.qc.domain.model.Ranking
import com.onthego.qc.domain.model.RoutingNetwork
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.osmdroid.util.GeoPoint

sealed interface LocationState {
    data object NeedsPermission : LocationState
    data object Locating : LocationState
    data class Ready(val point: GeoPoint, val accuracyMetres: Int?) : LocationState
    data class Problem(val message: String) : LocationState
}

sealed interface CampusState {
    data object None : CampusState
    data object Resolving : CampusState
    data class Ready(val point: GeoPoint) : CampusState
    data object Failed : CampusState
}

/** Progress of one transport mode within a search. */
sealed interface ModeResult<out T> {
    data object Loading : ModeResult<Nothing>
    data class Ready<T>(val value: T) : ModeResult<T>
    data class Unavailable(val reason: String, val problem: RoutingProblem? = null) : ModeResult<Nothing>
}

data class SearchState(
    val campus: Campus,
    val walk: ModeResult<WalkResult> = ModeResult.Loading,
    val rail: ModeResult<List<RailWalkPreview>> = ModeResult.Loading,
    val bus: ModeResult<BusWalkEstimate> = ModeResult.Loading,
    val road: ModeResult<List<RouteOption>> = ModeResult.Loading,
    val busTransfers: List<RouteOption> = emptyList(),
) {
    val running: Boolean get() = listOf(walk, rail, bus, road).any { it is ModeResult.Loading }
    fun of(mode: TravelMode): ModeResult<*> = when (mode) {
        TravelMode.WALK -> walk
        TravelMode.RAIL -> rail
        TravelMode.BUS -> bus
        TravelMode.JEEPNEY, TravelMode.MODERN_PUV, TravelMode.UV_EXPRESS -> road
    }

    /** A problem that blocks every mode (offline, quota, misconfiguration), if any. */
    val blockingProblem: RoutingProblem?
        get() {
            if (running) return null
            val problems = listOf(walk, rail, bus, road).map { (it as? ModeResult.Unavailable)?.problem }
            if (problems.any { it == null }) return null
            return problems.firstOrNull { it is RoutingProblem.NotConfigured || it is RoutingProblem.Offline || it is RoutingProblem.RateLimited || it is RoutingProblem.ServiceBusy }
        }
}

sealed interface PhotosStatus {
    data object Idle : PhotosStatus
    data object Loading : PhotosStatus
    data object Ready : PhotosStatus
    data class Unavailable(val message: String) : PhotosStatus
}

class CommuteViewModel(app: Application) : AndroidViewModel(app) {
    private val library = JourneyLibrary(app)
    private val campusLocator = CampusLocator(app)
    private val session = AnonymousSession(app)
    private val routing = RoutingClient(session)
    private val photoRepository = ReferenceImageRepository(app, session)
    private val walkCache = WalkCache(routing::walk)
    private val busLookup = BusLookup(app)
    private val prefs = app.getSharedPreferences("app_state", android.content.Context.MODE_PRIVATE)

    var onboarded by mutableStateOf(prefs.getBoolean("onboarded", false))
        private set
    var location by mutableStateOf<LocationState>(LocationState.NeedsPermission)
        private set
    var campus by mutableStateOf<Campus?>(null)
        private set
    var campusState by mutableStateOf<CampusState>(CampusState.None)
        private set
    var ranking by mutableStateOf(library.ranking)
        private set
    var walkingLimit by mutableStateOf(library.walkingLimit)
        private set
    var search by mutableStateOf<SearchState?>(null)
        private set
    var selectedId by mutableStateOf<String?>(null)
    var navigation by mutableStateOf<List<NavigationLeg>?>(null)
        private set

    /** Reference photos synced from Google Drive, plus the session token needed to download them. */
    var photos by mutableStateOf(photoRepository.cached() ?: ReferenceLibrary.Empty)
        private set
    var photoToken by mutableStateOf<String?>(null)
        private set
    var photosStatus by mutableStateOf<PhotosStatus>(PhotosStatus.Idle)
        private set

    val routingConfigured: Boolean get() = RoutingConfig.isConfigured
    val originPoint: GeoPoint? get() = (location as? LocationState.Ready)?.point
    val campusPoint: GeoPoint? get() = (campusState as? CampusState.Ready)?.point
    val canSearch: Boolean get() = originPoint != null && campus != null && campusState !is CampusState.Resolving

    val maxWalkingMetres: Double get() = walkingLimit.toDoubleOrNull() ?: Double.POSITIVE_INFINITY

    val options: List<RouteOption> by derivedStateOf {
        val s = search ?: return@derivedStateOf emptyList()
        buildRouteOptions(
            s.campus.title,
            (s.walk as? ModeResult.Ready)?.value,
            (s.rail as? ModeResult.Ready)?.value.orEmpty(),
            (s.bus as? ModeResult.Ready)?.value,
            ranking,
            maxWalkingMetres,
            ReferenceKeys.campus(s.campus),
            (s.road as? ModeResult.Ready)?.value.orEmpty() + s.busTransfers,
        )
    }
    val selected: RouteOption? get() = options.firstOrNull { it.id == selectedId }

    private var locateJob: Job? = null
    private var searchJob: Job? = null

    init {
        if (hasLocationPermission(app)) locate()
        refreshPhotos()
    }

    /** Loads the photo list (cached for 6 hours unless [force]) and a fresh token for image downloads. */
    fun refreshPhotos(force: Boolean = false) {
        if (!RoutingConfig.isConfigured || photosStatus == PhotosStatus.Loading) return
        photosStatus = PhotosStatus.Loading
        viewModelScope.launch {
            photosStatus = try {
                val (library, token) = withContext(Dispatchers.IO) {
                    photoRepository.load(if (force) 0L else 6 * 60 * 60 * 1000L) to photoRepository.accessToken()
                }
                photos = library
                photoToken = token
                PhotosStatus.Ready
            } catch (e: CancellationException) {
                throw e
            } catch (e: RoutingProblem) {
                PhotosStatus.Unavailable(e.userMessage())
            } catch (e: Exception) {
                PhotosStatus.Unavailable("Couldn't load reference photos.")
            }
        }
    }

    fun finishOnboarding() {
        onboarded = true
        prefs.edit().putBoolean("onboarded", true).apply()
    }

    fun onPermissionResult(granted: Boolean) {
        if (granted) locate() else location = LocationState.NeedsPermission
    }

    fun locate() {
        if (locateJob?.isActive == true) return
        location = LocationState.Locating
        locateJob = viewModelScope.launch {
            location = when (val fix = readCurrentLocation(getApplication())) {
                is LocationFix.Found -> LocationState.Ready(fix.point, fix.accuracyMetres)
                LocationFix.NoPermission -> LocationState.NeedsPermission
                LocationFix.ProvidersOff -> LocationState.Problem("Location is turned off. Turn it on in quick settings, then try again.")
                LocationFix.NoFix -> LocationState.Problem("Couldn't get a fresh location. Try again near a window or outdoors.")
            }
        }
    }

    fun selectCampus(target: Campus) {
        if (campus == target && campusState is CampusState.Ready) return
        campus = target
        campusState = CampusState.Resolving
        viewModelScope.launch {
            val point = campusLocator.resolve(target)
            if (campus == target) campusState = if (point != null) CampusState.Ready(point) else CampusState.Failed
        }
    }

    fun updateRanking(value: Ranking) {
        ranking = value
        library.ranking = value
    }

    fun updateWalkingLimit(value: String) {
        walkingLimit = value
        library.walkingLimit = value
    }

    fun findRoutes() {
        val origin = originPoint ?: return
        val target = campus ?: return
        searchJob?.cancel()
        selectedId = null
        search = SearchState(target)
        searchJob = viewModelScope.launch {
            val end = campusPoint ?: campusLocator.resolve(target)?.also { campusState = CampusState.Ready(it) }
            if (end == null) {
                campusState = CampusState.Failed
                val reason = "Couldn't find the campus on the map. Check your connection and try again."
                search = SearchState(target, ModeResult.Unavailable(reason), ModeResult.Unavailable(reason), ModeResult.Unavailable(reason), ModeResult.Unavailable(reason))
                return@launch
            }
            // One search can examine many vehicle options. Keep it below the proxy's
            // 25-requests-per-minute device quota and reserve the direct walk first.
            val remaining = java.util.concurrent.atomic.AtomicInteger(20)
            fun searchWalk(a: GeoPoint, b: GeoPoint) = walkCache.get(a, b) {
                if (remaining.getAndDecrement() <= 0) throw RoutingProblem.NoRoute
            }
            val walk = attempt { searchWalk(origin, end) }
            search = search?.copy(walk = walk)
            launch {
                val result = attempt {
                    val network = getApplication<Application>().assets.open("routing_network.tsv").bufferedReader().use { RoutingNetwork.parse(it.readText()) }
                    // Historical inventory stays outside the runtime network.
                    val railRefs = getApplication<Application>().assets.open("rail_reference.tsv").bufferedReader().use { RoutingNetwork.parse(it.readText()) }
                    roadOptions(network, origin, end, target.title, railRefs) { a, b -> searchWalk(a, b) }
                }
                search = search?.copy(road = if (result is ModeResult.Ready && result.value.isEmpty()) ModeResult.Unavailable("No reviewed road service available for this trip yet.") else result)
            }
            launch {
                val result = attempt {
                    val refs = getApplication<Application>().assets.open("rail_reference.tsv").bufferedReader().use { RoutingNetwork.parse(it.readText()) }
                    buildRailWalkPreview(origin, end, refs) { a, b -> searchWalk(a, b) }
                }
                search = search?.copy(rail = if (result is ModeResult.Ready && result.value.isEmpty()) ModeResult.Unavailable("No train stations within walking distance of both ends.") else result)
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
                search = search?.copy(bus = bus)
                val transfers = attempt {
                    buildBusTransferOptions(busLookup, origin, end, target.title, ::searchWalk)
                }
                if (transfers is ModeResult.Ready) search = search?.copy(busTransfers = transfers.value)
                val mixed = attempt {
                    val refs = getApplication<Application>().assets.open("rail_reference.tsv").bufferedReader()
                        .use { RoutingNetwork.parse(it.readText()) }
                    railBusOptions(origin, end, target.title, refs, busLookup.directions(), busLookup.points(), ::searchWalk)
                }
                if (mixed is ModeResult.Ready) search = search?.let { it.copy(busTransfers = it.busTransfers + mixed.value) }
            }
        }
    }

    private suspend fun <T> attempt(block: () -> T): ModeResult<T> = try {
        ModeResult.Ready(withContext(Dispatchers.IO) { block() })
    } catch (e: CancellationException) {
        throw e
    } catch (e: RoutingProblem) {
        ModeResult.Unavailable(e.userMessage(), e)
    } catch (e: Exception) {
        ModeResult.Unavailable("Couldn't check this option right now.")
    }

    fun saveSelected(option: RouteOption): Boolean {
        val target = search?.campus ?: return false
        if (!option.navigable) return false
        library.add("saved", option.toRecord(target))
        return true
    }

    fun startNavigation(option: RouteOption) {
        val target = search?.campus ?: return
        if (!option.navigable) return
        library.add("history", option.toRecord(target))
        navigation = option.legs.map { NavigationLeg(it.title, it.points, it.metres, it.seconds, it.mode == TravelMode.WALK, it.photoKeys) }
        refreshPhotos() // renews the image token for long trips (manifest stays cached)
    }

    suspend fun rerouteWalking(leg: NavigationLeg, from: GeoPoint): NavigationLeg? {
        if (!leg.walking) return null
        val end = leg.points.lastOrNull() ?: return null
        return when (val result = attempt { walkCache.get(from, end) }) {
            is ModeResult.Ready -> result.value.let { leg.copy(points = it.points, metres = it.metres, seconds = it.seconds) }
            else -> null
        }
    }

    fun endNavigation() {
        navigation = null
    }

    private fun RouteOption.toRecord(target: Campus) =
        JourneyRecord(target.title, mode.name, minutes, walkingMetres, fareCentavos, System.currentTimeMillis())
}

fun RoutingProblem.userMessage(): String = when (this) {
    RoutingProblem.NotConfigured -> "Route search isn't set up in this build of OnTheGo."
    RoutingProblem.Offline -> "You're offline. Check your connection and try again."
    is RoutingProblem.RateLimited -> "You've searched a lot in a short time. Try again in ${waitLabel(retryAfterSeconds)}."
    is RoutingProblem.ServiceBusy -> "OnTheGo is busy right now. Try again in ${waitLabel(retryAfterSeconds)}."
    RoutingProblem.NoRoute -> "No walking path found for this option."
    RoutingProblem.OutOfArea -> "Your location is outside the area OnTheGo covers (Metro Manila)."
    is RoutingProblem.Server -> "The routing service had a problem. Try again shortly."
}

private fun waitLabel(seconds: Int): String = when {
    seconds < 90 -> "a minute"
    seconds < 3600 -> "${(seconds + 59) / 60} minutes"
    else -> "${(seconds + 3599) / 3600} hours"
}
