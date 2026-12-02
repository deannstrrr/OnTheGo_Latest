import com.onthego.qc.data.commute.TravelMode
import com.onthego.qc.data.commute.plausibleStationPoint
import com.onthego.qc.data.commute.railItinerary
import com.onthego.qc.data.commute.railLabel
import com.onthego.qc.data.commute.railTransferOptions
import com.onthego.qc.data.remote.WalkResult
import com.onthego.qc.domain.model.*
import org.osmdroid.util.GeoPoint

fun main() {
    var checks = 0
    fun check(condition: Boolean, label: String) { require(condition) { "FAILED: $label" }; checks++ }

    // Full lines and published fare endpoints.
    check(RailLine.MRT3.stations.size == 13 && RailLine.LRT1.stations.size == 25 && RailLine.LRT2.stations.size == 13, "station counts")
    check(RailLine.LRT1.fare(0, 24) == 5500 && RailLine.LRT1.fare(18, 19) == 2000, "LRT-1 ₱20–₱55")
    check(RailLine.LRT2.fare(0, 12) == 3500 && RailLine.LRT2.fare(0, 1) == 1500, "LRT-2 ₱15–₱35")
    check(RailLine.LRT2.currentFare(0, 12) == 1800 && RailLine.LRT2.currentFare(0, 1) == 800, "LRT-2 discounted ₱8–₱18")
    check(RailLine.MRT3.fare(0, 12) == 2800 && RailLine.MRT3.currentFare(0, 12) == 1400 && RailLine.MRT3.currentFare(0, 1) == 650, "MRT-3 discounted ₱6.50–₱14")
    check(RailLine.LRT1.currentFare(0, 24) == 5500, "no discount on LRT-1")
    check(RailLine.MRT3.rideMinutes(0, 12) == 41 && RailLine.MRT3.towards(2, 5) == "Taft Avenue" && RailLine.LRT2.towards(12, 7) == "Recto", "ride time + direction")

    // Itineraries across lines.
    val mrt = RailLine.MRT3
    val gma = mrt.indexOf("GMA-Kamuning")
    val fromLibertad = railItinerary(RailLine.LRT1 to RailLine.LRT1.indexOf("Libertad"), mrt to gma)!!
    check(fromLibertad.rides.map { it.line } == listOf(RailLine.LRT1, RailLine.MRT3), "Libertad → EDSA/Taft → GMA")
    check(RailLine.LRT1.stations[fromLibertad.rides[0].to] == "EDSA" && mrt.stations[fromLibertad.rides[1].from] == "Taft Avenue", "EDSA–Taft interchange")
    val fromAntipolo = railItinerary(RailLine.LRT2 to 12, mrt to gma)!!
    check(fromAntipolo.rides.map { it.line } == listOf(RailLine.LRT2, RailLine.MRT3) && RailLine.LRT2.stations[fromAntipolo.rides[0].to] == "Araneta Center-Cubao", "Antipolo → Cubao → GMA")
    val fromTayuman = railItinerary(RailLine.LRT1 to RailLine.LRT1.indexOf("Tayuman"), RailLine.LRT2 to RailLine.LRT2.indexOf("Betty Go-Belmonte"))!!
    check(fromTayuman.rides.map { it.line } == listOf(RailLine.LRT1, RailLine.LRT2), "Tayuman → Doroteo Jose/Recto → Betty Go")
    check(railItinerary(mrt to 0, mrt to 5)!!.rides.size == 1, "same line, no transfer")

    // Geocoded station sanity check.
    val known = mapOf(9 to GeoPoint(14.6310972, 121.0729583)) // LRT-2 Katipunan
    check(plausibleStationPoint(RailLine.LRT2, 10, GeoPoint(14.6221, 121.0857), known), "LRT-2 Santolan ~2 km from Katipunan accepted")
    check(!plausibleStationPoint(RailLine.LRT2, 10, GeoPoint(14.5300, 121.0900), known), "far-away match rejected")
    check(!plausibleStationPoint(RailLine.LRT2, 10, GeoPoint(10.3, 123.9), known), "out of Metro Manila rejected")

    // Long trip option: origin near LRT-1 Libertad, campus in Kamuning.
    val nodes = listOf(
        NetworkNode("libertad", railLabel(RailLine.LRT1, "Libertad"), 14.5477, 120.9985),
        NetworkNode("edsa", railLabel(RailLine.LRT1, "EDSA"), 14.5386, 121.0006),
        NetworkNode("taft", railLabel(mrt, "Taft Avenue"), 14.5375167, 121.0014056),
        NetworkNode("gma", railLabel(mrt, "GMA-Kamuning"), 14.6351444, 121.0433611),
        NetworkNode("cubao", railLabel(mrt, "Araneta-Cubao"), 14.6195, 121.0511),
    )
    val origin = GeoPoint(14.5490, 120.9970)
    val campus = GeoPoint(14.6357, 121.0395)
    var walks = 0
    val options = railTransferOptions(origin, campus, "CIIT Interweave", RoutingNetwork(nodes, emptyList())) { a, b ->
        walks++
        val m = a.distanceToAsDouble(b) * 1.25
        WalkResult(m, m / 1.3, listOf(a, b))
    }
    val best = options.first()
    check(best.title == "LRT-1 + MRT-3" && best.navigable, "long-trip option: ${best.title}")
    check(best.legs.map { it.mode } == listOf(TravelMode.WALK, TravelMode.RAIL, TravelMode.WALK, TravelMode.RAIL, TravelMode.WALK), "walk/rail/transfer/rail/walk")
    check(best.fareCentavos == RailLine.LRT1.currentFare(17, 18)!! + mrt.currentFare(12, gma)!!, "fares added per line")
    check(best.legs[3].stops.first().name == "Taft Avenue" && best.legs[3].stops.last().name == "GMA-Kamuning" && best.legs[3].stops.size == 11, "named stops on MRT-3 ride")
    check(best.legs[3].towards == "North Avenue" && best.legs[2].title.contains("Line 1–Line 3 walkway"), "direction + transfer instructions")
    check(best.notes.any { it.contains("50%") }, "discount noted")
    check(walks == 2, "only access and exit walks requested (transfers use walkway distances)")

    println("$checks rail trip checks passed")
}
