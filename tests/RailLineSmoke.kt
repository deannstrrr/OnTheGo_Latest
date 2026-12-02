import com.onthego.qc.domain.model.RailLine
fun main() {
    check(RailLine.entries.sumOf { it.stations.size } == 51)
    var pairs=0
    for (line in RailLine.entries) {
        check(line.km.size == line.stations.size && line.km.zipWithNext().all { (a, b) -> b > a })
        for (a in line.stations.indices) for (b in line.stations.indices) {
            val f=line.fare(a,b)
            if(a==b) check(f==null && line.stops(a,b).isEmpty()) else {
                check(f!=null && f==line.fare(b,a) && f % 100 == 0)
                // Fares never fall as the trip gets longer from the same station.
                if (b > a + 1) check(f >= line.fare(a, b - 1)!!)
                check(line.currentFare(a,b)!! <= f)
                check(line.stops(a,b).first()==line.stations[a]); check(line.stops(a,b).last()==line.stations[b]); pairs++
            }
        }
    }
    println("$pairs directed station pairs checked")
}
