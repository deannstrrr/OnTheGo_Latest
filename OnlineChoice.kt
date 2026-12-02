package com.onthego.qc.domain.model

// Compare only returned candidates; walking has zero transport fare.
fun chooseOnline(walkSeconds: Double?, railMinutes: Int?, ranking: Ranking): String? = when {
    walkSeconds == null && railMinutes == null -> null
    walkSeconds == null -> "RAIL"
    railMinutes == null -> "WALK"
    ranking == Ranking.CHEAPEST -> "WALK"
    walkSeconds <= railMinutes * 60.0 -> "WALK"
    else -> "RAIL"
}
