import com.onthego.qc.domain.model.BusReferences
fun main() {
 val a = BusReferences.routes[0]; val b = BusReferences.routes[1]
 check(a.stops.size == 6); check(b.stops.size == 13)
 check(a.journey(0,5) == a.stops); check(b.journey(1,3).size == 3)
 check(a.journey(3,1).isEmpty()); check(a.journey(1,1).isEmpty()); check(b.journey(-1,2).isEmpty())
 println("7 checks passed")
}
