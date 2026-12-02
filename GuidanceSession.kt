package com.onthego.qc.guidance

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.onthego.qc.data.campus.Campus
import com.onthego.qc.data.commute.NamedStop
import com.onthego.qc.data.commute.TravelMode
import com.onthego.qc.data.guidance.GuideSnapshot
import com.onthego.qc.data.guidance.GuideStep
import com.onthego.qc.data.guidance.StepKind
import com.onthego.qc.data.guidance.WaitInfo
import com.onthego.qc.domain.model.Ranking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import org.osmdroid.util.GeoPoint

/** What the guided trip is heading to; used to re-plan from the rider's position. */
data class GuidanceTrip(val campus: Campus, val end: GeoPoint, val ranking: Ranking, val maxWalkingMetres: Double, val title: String)

enum class GpsState { Waiting, Live, NoPermission, ProvidersOff, Lost }

data class GuidanceUiState(
    val trip: GuidanceTrip,
    val steps: List<GuideStep>,
    val snapshot: GuideSnapshot,
    val gps: GpsState,
    val position: GeoPoint?,
    val accuracyMetres: Float?,
    val voiceOn: Boolean,
    val rerouting: Boolean,
)

internal interface GuidanceController {
    fun confirm()
    fun back()
    fun repeat()
    fun setVoice(on: Boolean)
    fun end()
}

/**
 * Bridge between the UI and [GuidanceService]. The service owns the engine, GPS and voice so
 * guidance keeps running with the screen off or the app in the background; the UI only observes
 * [state] and sends commands.
 */
object GuidanceSession {
    private val mutable = MutableStateFlow<GuidanceUiState?>(null)
    val state: StateFlow<GuidanceUiState?> = mutable

    @Volatile internal var controller: GuidanceController? = null
    @Volatile internal var pendingStart: Pair<List<GuideStep>, GuidanceTrip>? = null

    val active: Boolean get() = mutable.value != null

    /** Incremented when the app is opened from the trip notification. */
    val openRequests = MutableStateFlow(0)

    internal fun publish(value: GuidanceUiState?) { mutable.value = value }

    fun start(context: Context, steps: List<GuideStep>, trip: GuidanceTrip) {
        if (steps.isEmpty()) return
        pendingStart = steps to trip
        ContextCompat.startForegroundService(context, Intent(context, GuidanceService::class.java).setAction(GuidanceService.ACTION_START))
    }

    fun confirm() { controller?.confirm() }
    fun back() { controller?.back() }
    fun repeat() { controller?.repeat() }
    fun setVoice(on: Boolean) { controller?.setVoice(on) }

    fun end(context: Context) {
        controller?.end() ?: run {
            GuidanceStore(context).clear()
            context.stopService(Intent(context, GuidanceService::class.java))
        }
        mutable.value = null
    }

    /** True when Android won't restrict OnTheGo in the background (recommended for screen-off guidance). */
    fun batteryUnrestricted(context: Context): Boolean {
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return power.isIgnoringBatteryOptimizations(context.packageName)
    }

    /** Opens the system page where the user can set OnTheGo's battery use to "Unrestricted". */
    fun batterySettingsIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
}

/** Saves the active trip so guidance resumes if Android restarts the service. */
internal class GuidanceStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("guidance_session", Context.MODE_PRIVATE)

    fun save(steps: List<GuideStep>, index: Int, trip: GuidanceTrip, voiceOn: Boolean) {
        val json = JSONObject()
            .put("index", index)
            .put("voice", voiceOn)
            .put("campus", trip.campus.name)
            .put("endLat", trip.end.latitude).put("endLon", trip.end.longitude)
            .put("ranking", trip.ranking.name)
            .put("maxWalk", if (trip.maxWalkingMetres.isFinite()) trip.maxWalkingMetres else -1.0)
            .put("title", trip.title)
            .put("steps", JSONArray().also { array -> steps.forEach { array.put(encode(it)) } })
        prefs.edit().putString("session", json.toString()).putLong("savedAt", System.currentTimeMillis()).apply()
    }

    data class Saved(val steps: List<GuideStep>, val index: Int, val trip: GuidanceTrip, val voiceOn: Boolean)

    /** Restores a trip saved in the last 6 hours. */
    fun load(): Saved? = runCatching {
        if (System.currentTimeMillis() - prefs.getLong("savedAt", 0L) > 6 * 60 * 60 * 1000L) return null
        val json = JSONObject(prefs.getString("session", null) ?: return null)
        val array = json.getJSONArray("steps")
        val maxWalk = json.getDouble("maxWalk")
        Saved(
            (0 until array.length()).map { decode(array.getJSONObject(it)) },
            json.getInt("index"),
            GuidanceTrip(
                Campus.valueOf(json.getString("campus")),
                GeoPoint(json.getDouble("endLat"), json.getDouble("endLon")),
                Ranking.valueOf(json.getString("ranking")),
                if (maxWalk < 0) Double.POSITIVE_INFINITY else maxWalk,
                json.getString("title"),
            ),
            json.optBoolean("voice", true),
        )
    }.getOrNull()

    fun clear() = prefs.edit().clear().apply()

    private fun points(list: List<GeoPoint>) = JSONArray().also { a -> list.forEach { a.put(JSONArray().put(it.latitude).put(it.longitude)) } }
    private fun points(a: JSONArray) = (0 until a.length()).map { a.getJSONArray(it).let { p -> GeoPoint(p.getDouble(0), p.getDouble(1)) } }

    private fun encode(step: GuideStep): JSONObject = JSONObject()
        .put("kind", step.kind.name).put("mode", step.mode.name)
        .put("instruction", step.instruction).put("detail", step.detail)
        .put("points", points(step.points)).put("metres", step.metres).put("seconds", step.seconds)
        .put("photos", JSONArray().also { a -> step.photoKeys.forEach { a.put(it) } })
        .put("towards", step.towards ?: "").put("schematic", step.schematic)
        .put("stops", JSONArray().also { a ->
            // org.json rejects NaN, so unknown stop positions simply omit lat/lon.
            step.stops.forEach { s -> a.put(JSONObject().put("name", s.name).also { j -> s.point?.let { p -> j.put("lat", p.latitude).put("lon", p.longitude) } }) }
        })
        .put("wait", step.wait?.let { w ->
            JSONObject().put("lat", w.point.latitude).put("lon", w.point.longitude).put("radius", w.radiusMetres)
                .put("lookFor", w.lookFor).put("direction", w.direction).put("positioning", w.positioning).put("minutes", w.waitMinutes)
        } ?: JSONObject.NULL)

    private fun decode(o: JSONObject): GuideStep {
        val stops = o.getJSONArray("stops").let { a ->
            (0 until a.length()).map { i ->
                val s = a.getJSONObject(i)
                NamedStop(s.getString("name"), if (s.has("lat") && s.has("lon")) GeoPoint(s.getDouble("lat"), s.getDouble("lon")) else null)
            }
        }
        val wait = o.optJSONObject("wait")?.let { w ->
            WaitInfo(GeoPoint(w.getDouble("lat"), w.getDouble("lon")), w.getDouble("radius"), w.getString("lookFor"),
                w.getString("direction"), w.getString("positioning"), w.getInt("minutes"))
        }
        val photos = o.getJSONArray("photos").let { a -> (0 until a.length()).map { a.getString(it) } }
        return GuideStep(
            StepKind.valueOf(o.getString("kind")), TravelMode.valueOf(o.getString("mode")),
            o.getString("instruction"), o.getString("detail"), points(o.getJSONArray("points")),
            o.getDouble("metres"), o.getDouble("seconds"), photos, wait, stops,
            o.getString("towards").ifBlank { null }, o.getBoolean("schematic"),
        )
    }
}
