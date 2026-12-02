import com.onthego.qc.domain.model.RailPilot
fun main() {
    check(RailPilot.fare(0,2)==1300)
    check(RailPilot.fare(0,4)==1600)
    check(RailPilot.fare(4,0)==1600)
    check(RailPilot.fare(2,2)==null)
    check(RailPilot.fare(-1,2)==null)
    check(RailPilot.stops(4,2)==listOf("Santolan-Annapolis","Araneta-Cubao","GMA-Kamuning"))
    check(RailPilot.stops(0,2).size==3)
    println("7 railway checks passed")
}
