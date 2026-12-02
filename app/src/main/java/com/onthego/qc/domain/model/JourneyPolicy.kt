package com.onthego.qc.domain.model

/** Local scenario estimates, never live traffic. Walking and rail are not road traffic. */
data class JourneyEstimate(val id: String, val seconds: Double, val walkingMetres: Double, val fareCentavos: Int?, val roadSeconds: Double = 0.0) {
    fun adjustedSeconds(roadDelayPercent: Int): Double = seconds + roadSeconds * roadDelayPercent.coerceIn(0, 100) / 100.0
}
fun rankJourneys(candidates: List<JourneyEstimate>, ranking: Ranking, maxWalkingMetres: Double, roadDelayPercent: Int = 0): List<JourneyEstimate> {
    val eligible = candidates.filter { it.seconds.isFinite() && it.seconds >= 0 && it.walkingMetres.isFinite() && it.walkingMetres in 0.0..maxWalkingMetres && it.roadSeconds in 0.0..it.seconds && (it.fareCentavos == null || it.fareCentavos >= 0) && (ranking != Ranking.CHEAPEST || it.fareCentavos != null) }
    return if (ranking == Ranking.CHEAPEST) eligible.sortedWith(compareBy<JourneyEstimate> { it.fareCentavos }.thenBy { it.adjustedSeconds(roadDelayPercent) }) else eligible.sortedWith(compareBy<JourneyEstimate> { it.adjustedSeconds(roadDelayPercent) }.thenBy { it.fareCentavos ?: Int.MAX_VALUE })
}
