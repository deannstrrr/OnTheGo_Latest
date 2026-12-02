package com.onthego.qc.domain.model

import kotlin.math.abs
import kotlin.math.ceil

/**
 * MRT-3, full line North Avenue–Taft Avenue.
 * Distances: cumulative km from North Avenue (Wikipedia MRT Line 3 station table).
 * Regular single-journey fare tiers by stations travelled: 1–2 ₱13, 3–4 ₱16, 5–7 ₱20, 8–10 ₱24, 11+ ₱28.
 */
object RailPilot {
    val stations = listOf(
        "North Avenue", "Quezon Avenue", "GMA-Kamuning", "Araneta-Cubao", "Santolan-Annapolis", "Ortigas",
        "Shaw Boulevard", "Boni", "Guadalupe", "Buendia", "Ayala", "Magallanes", "Taft Avenue",
    )
    val km = listOf(0.0, 1.2, 2.2, 4.1, 5.6, 7.9, 8.7, 9.7, 10.5, 12.5, 13.45, 14.65, 16.7)

    fun fare(from: Int, to: Int): Int? {
        if (from !in stations.indices || to !in stations.indices || from == to) return null
        return when (abs(from - to)) {
            1, 2 -> 1300
            3, 4 -> 1600
            in 5..7 -> 2000
            in 8..10 -> 2400
            else -> 2800
        }
    }

    fun stops(from: Int, to: Int): List<String> {
        if (fare(from, to) == null) return emptyList()
        return (if (from < to) from..to else from downTo to).map { stations[it] }
    }
}

/**
 * Metro Manila rail lines in station order. Distances are cumulative km along each line
 * (Wikipedia station tables, Dec 2026). Fares are regular single-journey tickets:
 * MRT-3 from its published tiers; LRT-1 and LRT-2 estimated from the published fare formulas
 * (LRT-1: ₱16.25 boarding + ₱1.47/km since 2 Apr 2025; LRT-2: ₱13.29 + ₱1.21/km),
 * rounded up to the next ₱5 as single-journey tickets are sold.
 */
enum class RailLine(val label: String, val stations: List<String>, val km: List<Double>, private val averageKmh: Double) {
    MRT3("MRT-3", RailPilot.stations, RailPilot.km, 25.0),
    LRT1(
        "LRT-1",
        listOf(
            "Fernando Poe Jr.", "Balintawak", "Monumento", "5th Avenue", "R. Papa", "Abad Santos", "Blumentritt",
            "Tayuman", "Bambang", "Doroteo Jose", "Carriedo", "Central Terminal", "United Nations", "Pedro Gil",
            "Quirino", "Vito Cruz", "Gil Puyat", "Libertad", "EDSA", "Baclaran", "Redemptorist-Aseana", "MIA Road",
            "PITX", "Ninoy Aquino Avenue", "Dr. Santos",
        ),
        listOf(
            0.0, 1.87, 4.12, 5.207, 6.161, 6.821, 7.748, 8.419, 9.037, 9.685, 10.37, 11.095, 12.309, 13.063,
            13.857, 14.684, 15.745, 16.475, 17.485, 18.073, 18.942, 20.245, 21.386, 22.779, 24.425,
        ),
        28.0,
    ),
    LRT2(
        "LRT-2",
        listOf(
            "Recto", "Legarda", "Pureza", "V. Mapa", "J. Ruiz", "Gilmore", "Betty Go-Belmonte",
            "Araneta Center-Cubao", "Anonas", "Katipunan", "Santolan", "Marikina-Pasig", "Antipolo",
        ),
        listOf(0.0, 1.05, 2.439, 3.796, 5.03, 5.958, 7.033, 8.197, 9.635, 10.59, 12.56, 14.355, 16.587),
        31.0,
    );

    /** Regular single-journey fare in centavos, or null for an invalid pair. */
    fun fare(from: Int, to: Int): Int? {
        if (from !in stations.indices || to !in stations.indices || from == to) return null
        val distance = abs(km[to] - km[from])
        fun roundUpToFive(pesos: Double) = (ceil(pesos / 5.0 - 1e-9) * 5).toInt() * 100
        return when (this) {
            MRT3 -> RailPilot.fare(from, to)
            LRT1 -> roundUpToFive(16.25 + 1.47 * distance).coerceIn(2000, 5500)
            LRT2 -> roundUpToFive(13.29 + 1.21 * distance).coerceIn(1500, 3500)
        }
    }

    /** Fare charged today, including any line-wide discount in [RailFares]. */
    fun currentFare(from: Int, to: Int): Int? = fare(from, to)?.let { RailFares.apply(this, it) }

    fun stops(from: Int, to: Int): List<String> = if (fare(from, to) == null) emptyList() else
        (if (from < to) from..to else from downTo to).map { stations[it] }

    /** In-vehicle minutes from distance and an average speed that includes station stops. */
    fun rideMinutes(from: Int, to: Int): Int {
        if (from !in stations.indices || to !in stations.indices || from == to) return 0
        return ceil(abs(km[to] - km[from]) / averageKmh * 60).toInt().coerceAtLeast(2)
    }

    /** Terminus the train is heading to, as shown on platform signs. */
    fun towards(from: Int, to: Int): String = if (to > from) stations.last() else stations.first()

    fun indexOf(station: String): Int = stations.indexOf(station)
}

/** Line-wide fare programmes. Switch [discountActive] off when the government ends the discount. */
object RailFares {
    /** DOTr 50% discount for all MRT-3 and LRT-2 passengers since 23 March 2026, "until further notice". */
    const val discountActive = true
    val discountedLines = setOf(RailLine.MRT3, RailLine.LRT2)
    const val discountNote = "Includes the 50% MRT-3 and LRT-2 fare discount in effect since 23 March 2026 (until further notice)."

    fun apply(line: RailLine, regularCentavos: Int): Int =
        if (discountActive && line in discountedLines) {
            if (line == RailLine.LRT2) ceil(regularCentavos / 200.0).toInt() * 100 else regularCentavos / 2
        } else regularCentavos
}

/** Walking connections between lines (separate tickets; fares are charged per line). */
data class RailInterchange(val a: RailLine, val aStation: String, val b: RailLine, val bStation: String, val metres: Int, val minutes: Int, val via: String)

val RailInterchanges = listOf(
    RailInterchange(RailLine.MRT3, "Araneta-Cubao", RailLine.LRT2, "Araneta Center-Cubao", 450, 8, "the Gateway Mall / Araneta City walkway"),
    RailInterchange(RailLine.MRT3, "Taft Avenue", RailLine.LRT1, "EDSA", 250, 5, "the Line 1–Line 3 walkway"),
    RailInterchange(RailLine.LRT1, "Doroteo Jose", RailLine.LRT2, "Recto", 350, 6, "the Recto–Doroteo Jose connecting bridgeway"),
)
