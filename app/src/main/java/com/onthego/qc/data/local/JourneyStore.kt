package com.onthego.qc.data.local

import android.content.Context
import com.onthego.qc.domain.model.Ranking
import org.json.JSONArray
import org.json.JSONObject

data class JourneyRecord(val campus: String, val mode: String, val minutes: Int, val walking: Double, val fare: Int, val time: Long) {
    fun json() = JSONObject().put("campus", campus).put("mode", mode).put("minutes", minutes).put("walking", walking).put("fare", fare).put("time", time)
    companion object {
        fun parse(o: JSONObject) = JourneyRecord(o.getString("campus"), o.getString("mode"), o.getInt("minutes"), o.getDouble("walking"), o.getInt("fare"), o.getLong("time"))
    }
}

/** Device-local preferences and journey summaries. No API keys, exact origins or geometry. */
class JourneyLibrary(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("journey_library", Context.MODE_PRIVATE)
    var ranking: Ranking
        get() = runCatching { Ranking.valueOf(prefs.getString("ranking", "FASTEST") ?: "FASTEST") }.getOrDefault(Ranking.FASTEST)
        set(value) { prefs.edit().putString("ranking", value.name).apply() }
    var walkingLimit: String
        get() = prefs.getString("walkingLimit", "2000").orEmpty().takeIf { it in listOf("1000", "2000", "4000", "unlimited") } ?: "2000"
        set(value) { prefs.edit().putString("walkingLimit", value).apply() }
    fun read(kind: String): List<JourneyRecord> = runCatching {
        val a = JSONArray(prefs.getString(kind, "[]") ?: "[]")
        (0 until a.length()).mapNotNull { runCatching { JourneyRecord.parse(a.getJSONObject(it)) }.getOrNull() }
    }.getOrDefault(emptyList())
    fun write(kind: String, records: List<JourneyRecord>) {
        val a = JSONArray(); records.take(50).forEach { a.put(it.json()) }; prefs.edit().putString(kind, a.toString()).apply()
    }
    fun add(kind: String, record: JourneyRecord) {
        val old = read(kind)
        write(kind, listOf(record) + if (kind == "saved") old.filterNot { it.copy(time = record.time) == record } else old)
    }
}
