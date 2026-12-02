package com.onthego.qc.data.reference

import android.content.Context
import com.onthego.qc.data.campus.Campus
import com.onthego.qc.data.remote.AnonymousSession
import com.onthego.qc.data.remote.RoutingConfig
import com.onthego.qc.data.remote.RoutingProblem
import com.onthego.qc.data.remote.httpGet
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer

/** A reference photo synced from the team's Google Drive (street sign, jeepney signboard, entrance…). */
data class ReferenceImage(
    val id: String,
    val placeKey: String,
    val caption: String,
    val storagePath: String,
    val width: Int,
    val height: Int,
) {
    val url: String get() = "${RoutingConfig.backendUrl}/storage/v1/object/authenticated/reference-images/$storagePath"
    val aspectRatio: Float get() = if (width > 0 && height > 0) width.toFloat() / height else 4f / 3f
}

/**
 * Place keys shared with the backend (`sync-reference-images/places.ts`).
 * A key is "<category>/<folder-slug>", e.g. "stations/mrt-3-gma-kamuning".
 */
object ReferenceKeys {
    fun slug(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
            .lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')

    fun campus(campus: Campus): String = "campuses/" + when (campus) {
        Campus.INTERWEAVE -> "interweave"
        Campus.GLITCH_TOWER -> "glitch-tower"
    }

    /** Station labels as in rail_reference.tsv, e.g. "MRT-3 GMA-Kamuning". */
    fun station(label: String): String = "stations/" + slug(label)

    fun busStop(name: String): String = "bus-stops/" + slug(name)

    /** Transport directory route ids, e.g. "puj-candidate-1", "qbus-2" (outbound stop lists share the route's photos). */
    fun route(id: String): String = "routes/" + id.removeSuffix("-out")

    fun qCityBus(number: Int): String = route("qbus-$number")

    private val categoryNames = mapOf("campuses" to "Campuses", "stations" to "Train stations", "bus-stops" to "Bus stops", "routes" to "Routes")
    val categories: List<String> = categoryNames.keys.toList()
    fun categoryLabel(category: String): String = categoryNames[category] ?: category.replaceFirstChar { it.uppercase() }

    /** Human-readable name for a key; falls back to the folder name. */
    fun displayName(key: String): String = knownNames[key]
        ?: key.substringAfter('/').split('-').joinToString(" ") { part -> part.replaceFirstChar { it.uppercase() } }

    private val knownNames: Map<String, String> by lazy {
        buildMap {
            put(campus(Campus.INTERWEAVE), Campus.INTERWEAVE.title)
            put(campus(Campus.GLITCH_TOWER), Campus.GLITCH_TOWER.title)
            listOf(
                "MRT-3 North Avenue", "MRT-3 Quezon Avenue", "MRT-3 GMA-Kamuning", "MRT-3 Araneta-Cubao", "MRT-3 Santolan-Annapolis",
                "LRT-1 Fernando Poe Jr.", "LRT-1 Balintawak", "LRT-2 Gilmore", "LRT-2 Betty Go-Belmonte",
                "LRT-2 Araneta Center-Cubao", "LRT-2 Anonas", "LRT-2 Katipunan",
            ).forEach { put(station(it), it) }
            com.onthego.qc.domain.model.BusReferences.routes.flatMap { it.stops }.forEach { put(busStop(it), it) }
            mapOf(
                "mrt3-qc" to "MRT-3 (Quezon City)", "lrt1-qc" to "LRT-1 (Quezon City)", "lrt2-qc" to "LRT-2 (Quezon City)",
                "puj-candidate-1" to "Jeepney: Cubao – Project 4", "puj-candidate-2" to "Jeepney: Cubao – Roces",
                "puv-n55" to "Modern PUV N55: SM North – SM Fairview",
                "uv-candidate-1" to "UV Express: Fairview – Philcoa", "uv-candidate-2" to "UV Express: Novaliches – Trinoma",
                "uv-candidate-3" to "UV Express: Calumpang – Cubao", "uv-candidate-4" to "UV Express: Bignay – SM City North",
                "bus-ref-sjdm" to "Bus: SJDM – Centris", "bus-ref-valenzuela" to "Bus: Valenzuela Gateway – Welcome Rotonda",
            ).forEach { (id, name) -> put(route(id), name) }
            (1..8).forEach { put(qCityBus(it), "Q City Bus $it") }
        }
    }
}

/** Snapshot of all synced photos, grouped by place key. */
data class ReferenceLibrary(val byPlace: Map<String, List<ReferenceImage>>, val fetchedAt: Long) {
    val count: Int get() = byPlace.values.sumOf { it.size }
    fun forKeys(keys: List<String>): List<ReferenceImage> = keys.distinct().flatMap { byPlace[it].orEmpty() }.distinctBy { it.id }

    companion object { val Empty = ReferenceLibrary(emptyMap(), 0L) }
}

/** Downloads the photo list from the backend and keeps a copy on the device for offline use. */
class ReferenceImageRepository(context: Context, private val session: AnonymousSession) {
    private val prefs = context.applicationContext.getSharedPreferences("reference_images", Context.MODE_PRIVATE)

    fun cached(): ReferenceLibrary? = runCatching {
        val text = prefs.getString("manifest", null) ?: return null
        ReferenceLibrary(parse(JSONArray(text)), prefs.getLong("fetchedAt", 0L))
    }.getOrNull()

    /** Blocking; call from Dispatchers.IO. Uses the cache when it is younger than [maxAgeMillis]. */
    fun load(maxAgeMillis: Long = 6 * 60 * 60 * 1000L): ReferenceLibrary {
        val cached = cached()
        if (cached != null && System.currentTimeMillis() - cached.fetchedAt < maxAgeMillis) return cached
        if (!RoutingConfig.isConfigured) throw RoutingProblem.NotConfigured
        val path = "/rest/v1/reference_images?select=drive_file_id,place_key,caption,storage_path,width,height&order=place_key.asc,sort_name.asc"
        var (status, body) = httpGet(path, session.accessToken())
        if (status == 401) {
            val retry = httpGet(path, session.accessToken(forceRefresh = true))
            status = retry.first; body = retry.second
        }
        if (status != 200) {
            // Table not created yet (backend not set up) or temporary error: keep showing what we have.
            return cached ?: throw RoutingProblem.Server("photos_$status")
        }
        val now = System.currentTimeMillis()
        prefs.edit().putString("manifest", body).putLong("fetchedAt", now).apply()
        return ReferenceLibrary(parse(JSONArray(body)), now)
    }

    /** Session token for authenticated image downloads. Blocking. */
    fun accessToken(): String = session.accessToken()

    private fun parse(array: JSONArray): Map<String, List<ReferenceImage>> =
        (0 until array.length()).mapNotNull { i ->
            runCatching {
                val o: JSONObject = array.getJSONObject(i)
                ReferenceImage(
                    id = o.getString("drive_file_id"),
                    placeKey = o.getString("place_key"),
                    caption = o.optString("caption"),
                    storagePath = o.getString("storage_path"),
                    width = o.optInt("width", 0),
                    height = o.optInt("height", 0),
                )
            }.getOrNull()
        }.groupBy { it.placeKey }
}
