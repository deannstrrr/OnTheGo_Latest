package com.onthego.qc.domain.model

import java.util.PriorityQueue

enum class Ranking { FASTEST, CHEAPEST, LEAST_WALKING }
data class Leg(val from: String, val to: String, val mode: String, val service: String, val minutes: Int, val metres: Int, val verified: Boolean, val available: Boolean, val fareCentavos: Int? = null)
data class Journey(val legs: List<Leg>) {
    // Incremental verified fare per edge; walking is free. Unknown is not zero.
    val fareCentavos: Long? get() = if (legs.any { it.mode != "WALK" && it.fareCentavos == null }) null
        else legs.sumOf { if (it.mode == "WALK") 0L else it.fareCentavos!!.toLong() }
    val minutes get() = legs.sumOf { it.minutes }
    val walking get() = legs.filter { it.mode == "WALK" }.sumOf { it.metres }
    val transfers get() = (legs.filter { it.mode != "WALK" }.map { it.service }.fold(emptyList<String>()) { acc, s -> if (acc.lastOrNull() == s) acc else acc + s }.size - 1).coerceAtLeast(0)
}
object CommuteEngine {
    fun plan(edges: List<Leg>, origin: String, destination: String, ranking: Ranking): List<Journey> {
        val graph = edges.filter { it.verified && it.available && it.minutes > 0 && it.metres >= 0 && (it.fareCentavos == null || it.fareCentavos >= 0) && (ranking != Ranking.CHEAPEST || it.mode == "WALK" || it.fareCentavos != null) }.groupBy { it.from }
        fun score(j: Journey): Long = when (ranking) {
            Ranking.LEAST_WALKING -> j.walking.toLong()
            Ranking.FASTEST -> j.minutes.toLong()
            Ranking.CHEAPEST -> j.fareCentavos ?: Long.MAX_VALUE
        }
        data class State(val node: String, val visited: Set<String>, val legs: List<Leg>)
        val queue = PriorityQueue<State>(compareBy<State> { score(Journey(it.legs)) }.thenBy { Journey(it.legs).minutes })
        queue.add(State(origin, setOf(origin), emptyList()))
        val results = mutableListOf<Journey>()
        var expanded = 0
        while (queue.isNotEmpty() && results.size < 3 && expanded++ < 20000) {
            val state = queue.remove()
            if (state.node == destination && state.legs.isNotEmpty()) { results.add(Journey(state.legs)); continue }
            for (edge in graph[state.node].orEmpty()) {
                if (edge.mode == "RAIL" && state.legs.lastOrNull()?.let { it.mode == "RAIL" && it.service == edge.service } == true) continue
                if (edge.to !in state.visited) queue.add(State(edge.to, state.visited + edge.to, state.legs + edge))
            }
        }
        return results
    }
}
