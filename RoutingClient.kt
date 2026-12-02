package com.onthego.qc.data.remote

import android.content.Context
import com.onthego.qc.BuildConfig
import org.json.JSONObject
import org.osmdroid.util.GeoPoint
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** A walking path returned by the OnTheGo routing service. */
data class WalkResult(val metres: Double, val seconds: Double, val points: List<GeoPoint>)

/** Why a routing request failed, in terms the UI can explain. */
sealed class RoutingProblem(message: String) : Exception(message) {
    object NotConfigured : RoutingProblem("Routing service is not configured in this build.")
    object Offline : RoutingProblem("You appear to be offline.")
    class RateLimited(val retryAfterSeconds: Int) : RoutingProblem("Too many searches from this device.")
    class ServiceBusy(val retryAfterSeconds: Int) : RoutingProblem("OnTheGo routing is busy.")
    object NoRoute : RoutingProblem("No walking path was found between these points.")
    object OutOfArea : RoutingProblem("This location is outside the OnTheGo service area.")
    class Server(val code: String) : RoutingProblem("Routing service error ($code).")
}

object RoutingConfig {
    val backendUrl: String = BuildConfig.BACKEND_URL.trimEnd('/')
    val publishableKey: String = BuildConfig.BACKEND_PUBLISHABLE_KEY
    val isConfigured: Boolean get() = backendUrl.startsWith("https://") && publishableKey.isNotBlank()
}

/**
 * Anonymous Supabase session for this install. Gives each device its own quota on the backend
 * without asking the user for an account, email or API key. Only the session tokens are stored.
 */
class AnonymousSession(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("routing_session", Context.MODE_PRIVATE)

    @Synchronized
    fun accessToken(forceRefresh: Boolean = false): String {
        val token = prefs.getString("access", null)
        val expiresAt = prefs.getLong("expiresAt", 0L)
        if (!forceRefresh && token != null && System.currentTimeMillis() < expiresAt - 60_000L) return token
        val refresh = prefs.getString("refresh", null)
        if (refresh != null) {
            val (status, body) = post("/auth/v1/token?grant_type=refresh_token", JSONObject().put("refresh_token", refresh), null)
            if (status == 200) return store(body)
            if (status in 500..599) throw RoutingProblem.Server("auth_$status")
            // 400/401: refresh token revoked or expired. Start a fresh anonymous session.
        }
        val (status, body) = post("/auth/v1/signup", JSONObject(), null)
        return when (status) {
            200 -> store(body)
            429 -> throw RoutingProblem.RateLimited(3600)
            else -> throw RoutingProblem.Server("auth_$status")
        }
    }

    private fun store(body: String): String {
        val json = JSONObject(body)
        val access = json.getString("access_token")
        prefs.edit()
            .putString("access", access)
            .putString("refresh", json.getString("refresh_token"))
            .putLong("expiresAt", System.currentTimeMillis() + json.optLong("expires_in", 3600L) * 1000L)
            .apply()
        return access
    }

    fun clear() = prefs.edit().clear().apply()
}

internal fun post(path: String, body: JSONObject, bearer: String?): Pair<Int, String> = request("POST", path, body, bearer)

internal fun httpGet(path: String, bearer: String?): Pair<Int, String> = request("GET", path, null, bearer)

internal fun request(method: String, path: String, body: JSONObject?, bearer: String?): Pair<Int, String> {
    val connection = URL(RoutingConfig.backendUrl + path).openConnection() as HttpsURLConnection
    try {
        connection.requestMethod = method
        connection.connectTimeout = 12_000
        connection.readTimeout = 25_000
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("apikey", RoutingConfig.publishableKey)
        if (bearer != null) connection.setRequestProperty("Authorization", "Bearer $bearer")
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(body.toString().toByteArray()) }
        }
        val status = connection.responseCode
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        return status to text
    } catch (e: IOException) {
        throw RoutingProblem.Offline
    } finally {
        connection.disconnect()
    }
}

/** Calls the `walk-route` edge function. Blocking; call from Dispatchers.IO. */
internal class RoutingClient(private val session: AnonymousSession) {
    fun walk(start: GeoPoint, end: GeoPoint): WalkResult {
        if (!RoutingConfig.isConfigured) throw RoutingProblem.NotConfigured
        val payload = JSONObject()
            .put("from", JSONObject().put("lat", start.latitude).put("lon", start.longitude))
            .put("to", JSONObject().put("lat", end.latitude).put("lon", end.longitude))
        var (status, body) = post("/functions/v1/walk-route", payload, session.accessToken())
        if (status == HttpURLConnection.HTTP_UNAUTHORIZED) {
            val retried = post("/functions/v1/walk-route", payload, session.accessToken(forceRefresh = true))
            status = retried.first; body = retried.second
        }
        if (status == 200) return parse(body)
        val json = runCatching { JSONObject(body) }.getOrNull()
        val code = json?.optString("error").orEmpty()
        val retry = json?.optInt("retryAfterSeconds", 60) ?: 60
        throw when {
            status == 429 -> RoutingProblem.RateLimited(retry)
            code == "service_busy" -> RoutingProblem.ServiceBusy(retry)
            code == "misconfigured" -> RoutingProblem.NotConfigured
            code == "no_route" || code == "too_far" -> RoutingProblem.NoRoute
            code == "out_of_area" -> RoutingProblem.OutOfArea
            else -> RoutingProblem.Server(code.ifBlank { "http_$status" })
        }
    }

    private fun parse(body: String): WalkResult {
        val json = JSONObject(body)
        val coordinates = json.getJSONArray("points")
        val points = (0 until coordinates.length()).map { i ->
            coordinates.getJSONArray(i).let { GeoPoint(it.getDouble(0), it.getDouble(1)) }
        }
        val metres = json.getDouble("distanceMetres")
        val seconds = json.getDouble("durationSeconds")
        if (points.size < 2 || !metres.isFinite() || !seconds.isFinite() || metres < 0 || seconds < 0) {
            throw RoutingProblem.Server("bad_payload")
        }
        return WalkResult(metres, seconds, points)
    }
}

/**
 * Session-only, directional cache keyed on exact coordinates (15 minutes, 64 entries).
 * Nothing is persisted. Network fetches happen outside the lock so searches can run in parallel.
 */
internal class WalkCache(private val fetch: (GeoPoint, GeoPoint) -> WalkResult) {
    private data class Entry(val time: Long, val result: WalkResult)
    private val entries = LinkedHashMap<List<Double>, Entry>()
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L }

    fun clear() = synchronized(entries) { entries.clear() }

    fun get(start: GeoPoint, end: GeoPoint): WalkResult = get(start, end) {}

    fun get(start: GeoPoint, end: GeoPoint, beforeFetch: () -> Unit): WalkResult {
        val id = listOf(start.latitude, start.longitude, end.latitude, end.longitude)
        synchronized(entries) {
            entries[id]?.takeIf { clock() - it.time < 15 * 60 * 1000L }?.let { return it.result }
        }
        beforeFetch()
        val result = fetch(start, end)
        synchronized(entries) {
            if (entries.size >= 64) entries.remove(entries.keys.first())
            entries[id] = Entry(clock(), result)
        }
        return result
    }
}
