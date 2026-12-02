package com.onthego.qc.domain.model

data class BusReference(val number: Int, val stops: List<String>, val source: String, val inbound: Boolean = false) {
    val directionKey: Int get() = if (inbound) -number else number

    fun journey(from: Int, to: Int): List<String> = if (from !in stops.indices || to !in stops.indices || from >= to) emptyList() else stops.subList(from, to + 1)
}
object BusReferences {
    val routes = listOf(
        BusReference(1, listOf("QC Hall Gate 3 / NHA", "Masigla Street", "Kalayaan Avenue / Kamias Road", "Barangay Silangan Hall", "15th Avenue / Aurora Boulevard", "Cubao (Araneta City)"), "https://quezoncity.gov.ph/wp-content/uploads/2024/10/04.-CAO-24-PS2-1532-LAYOUT.pdf"),
        BusReference(3, listOf("LRT 2 Katipunan Station", "Aurora Boulevard / JP Rizal Street", "LRT 2 Anonas Station", "Anonas Road / Chico Street", "Kamias Road / Anonas", "Kalayaan Avenue / Kamias Road", "Kamias Road / EDSA", "Kamuning Road / K-E Street", "Delgado Hospital", "E Rodriguez / Gilmore", "St Lukes Medical Center Quezon City", "Quezon Institute", "Welcome Rotonda"), "https://quezoncity.gov.ph/wp-content/uploads/2025/11/2.-CAO-26-SERVICES-0096-TOR-2.pdf"),
        BusReference(2, listOf("QC Hall / NHA", "St. Peter Parish Church", "Maclang General Hospital", "Quezon City University - Batasan Hills", "IBP Road / Litex"), "https://quezoncity.gov.ph/wp-content/uploads/2025/11/2.-CAO-26-SERVICES-0096-TOR-1.pdf")
    )
    private const val procurement = "https://quezoncity.gov.ph/wp-content/uploads/2025/11/2.-CAO-26-SERVICES-0096-TOR"
    private val route4 = BusReference(4, listOf(
        "QC Hall (NHA) Interchange", "North Avenue Veterans Hospital / Vertis North",
        "Mindanao Avenue / Road 1", "Mindanao Avenue / Tullahan Bridge", "Mindanao Avenue / Congressional Avenue",
        "Mindanao Avenue / Tandang Sora Avenue", "Mindanao Avenue / D. Muñoz Street",
        "Mindanao Avenue / Old Sauyo Road", "Mindanao Avenue / Quirino Highway",
        "Quezon City University Main Campus / Novaliches District Hospital", "Quirino Highway / SM Novaliches",
        "Quirino Highway / Forest Hills Drive", "Gen. Luis Nova Bayan", "Gen. Luis / Banahaw Street",
        "Gen. Luis SB Road"
    ), "$procurement-3.pdf")
    private val route5 = BusReference(5, listOf(
        "QC Hall (NHA) Interchange", "Visayas Avenue / Central Avenue", "Visayas Avenue / Vargas Street",
        "Congressional Avenue / Visayas Avenue", "Congressional Avenue / Circle C",
        "Mindanao Avenue / Congressional Avenue", "Mindanao Avenue / Tandang Sora Avenue",
        "Mindanao Avenue / D. Muñoz Street", "Mindanao Avenue / Old Sauyo Road",
        "Mindanao Avenue / Quirino Highway"
    ), "$procurement-4.pdf")
    private val route6 = BusReference(6, listOf(
        "QC Hall (NHA) Interchange", "Quezon Avenue / Philippine Children's Medical Center",
        "Quezon Avenue / EDSA (Ibabaw)", "Quezon Avenue / Examiner Street", "Quezon Avenue / Delta",
        "Scout Tobias Street / Timog Avenue", "Scout Tobias Street / A. Roces Avenue",
        "E. Rodriguez / Gilmore Interchange", "LRT 2 Gilmore Station / Robinsons Magnolia"
    ), "https://quezoncity.gov.ph/wp-content/uploads/2022/11/REVISED-TOR-ROUTE-06.pdf")
    private val route7 = BusReference(7, listOf(
        "QC Hall (NHA) Interchange", "Krus na Ligas", "Katipunan Avenue / Sta. Maria Della Strada Parish",
        "Katipunan Avenue / Ateneo de Manila Gate 3", "LRT 2 Katipunan Station",
        "Katipunan Avenue / P. Tuazon Avenue (Quirino Memorial Medical Center)",
        "Katipunan Avenue / Boni Serrano Avenue", "E. Rodriguez Jr. Avenue / Eastwood City",
        "E. Rodriguez Jr. Avenue / Green Meadows Avenue", "E. Rodriguez Jr. Avenue / Ortigas Avenue Flyover"
    ), "$procurement-5.pdf")
    private val route8 = BusReference(8, listOf(
        "QC Hall (NHA) Interchange", "North Avenue Veterans Hospital / Vertis North",
        "North Avenue Philippine Medical Association (MRT 3 North Avenue / Trinoma)",
        "Congressional Avenue / Abra Street"
    ), "$procurement-6.pdf")
    private fun BusReference.publishedReverse() = copy(stops = stops.reversed(), inbound = true)
    // Each reverse below was checked against the separate inbound column in the procurement document.
    val directions = routes + listOf(
        routes[0].publishedReverse().copy(source = "https://quezoncity.gov.ph/wp-content/uploads/2022/11/REVISED-TOR-ROUTE-01.pdf"),
        routes[1].publishedReverse(), routes[2].publishedReverse(),
        route4, route4.publishedReverse(), route5, route5.publishedReverse(),
        route6, route6.publishedReverse(), route7, route7.publishedReverse(), route8,
        route8.copy(stops = listOf(
            "Congressional Avenue / Abra Street", "Barangay Ramon Magsaysay Hall",
            "Corregidor Street / Ilocos Sur Street", "SM City North EDSA / Quezon City University San Francisco",
            "North Avenue Veterans Hospital / Vertis North", "QC Hall (NHA) Interchange"
        ), inbound = true)
    )
    const val advisory = "https://quezoncity.gov.ph/q-city-bus-service-advisory-november-30-2026/"
}
