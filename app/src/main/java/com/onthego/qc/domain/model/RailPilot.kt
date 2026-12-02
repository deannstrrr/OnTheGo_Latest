package com.onthego.qc.domain.model

/** Published regular MRT-3 fares; not current promotional fares or live service. */
object RailPilot {
    val stations = listOf("North Avenue", "Quezon Avenue", "GMA-Kamuning", "Araneta-Cubao", "Santolan-Annapolis")
    fun fare(from: Int, to: Int): Int? {
        if (from !in stations.indices || to !in stations.indices || from == to) return null
        return if (kotlin.math.abs(from - to) <= 2) 1300 else 1600
    }
    fun stops(from: Int, to: Int): List<String> {
        if (fare(from, to) == null) return emptyList()
        return (if (from < to) from..to else from downTo to).map { stations[it] }
    }
}

/** Regular single-journey reference fares, not live prices. */
enum class RailLine(val label: String, val stations: List<String>) {
    MRT3("MRT-3", RailPilot.stations),
    LRT1("LRT-1", listOf("Fernando Poe Jr.", "Balintawak")),
    LRT2("LRT-2", listOf("Gilmore", "Betty Go-Belmonte", "Araneta Center-Cubao", "Anonas", "Katipunan"));
    fun fare(from: Int, to: Int): Int? {
        if (from !in stations.indices || to !in stations.indices || from == to) return null
        return when (this) {
            MRT3 -> RailPilot.fare(from, to)
            LRT1 -> 2000
            LRT2 -> if (kotlin.math.abs(from-to)==1) 1500 else 2000
        }
    }
    fun stops(from: Int, to: Int): List<String> = if (fare(from,to)==null) emptyList() else
        (if (from<to) from..to else from downTo to).map { stations[it] }
}
