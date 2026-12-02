package com.onthego.qc.domain.model

data class BusReference(val number: Int, val stops: List<String>, val source: String) {
    fun journey(from: Int, to: Int): List<String> = if (from !in stops.indices || to !in stops.indices || from >= to) emptyList() else stops.subList(from, to + 1)
}
object BusReferences {
    val routes = listOf(
        BusReference(1, listOf("QC Hall Gate 3 / NHA", "Masigla Street", "Kalayaan Avenue / Kamias Road", "Barangay Silangan Hall", "15th Avenue / Aurora Boulevard", "Cubao (Araneta City)"), "https://quezoncity.gov.ph/wp-content/uploads/2024/10/04.-CAO-24-PS2-1532-LAYOUT.pdf"),
        BusReference(2, listOf("QC Hall / NHA", "St. Peter Parish Church", "Maclang General Hospital", "Quezon City University - Batasan Hills", "IBP Road / Litex"), "https://quezoncity.gov.ph/wp-content/uploads/2025/11/2.-CAO-26-SERVICES-0096-TOR-1.pdf")
    )
    const val advisory = "https://quezoncity.gov.ph/q-city-bus-service-advisory-november-30-2026/"
}
