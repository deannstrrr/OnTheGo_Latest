import com.onthego.qc.domain.model.RailLine
fun main() {
    check(RailLine.entries.sumOf { it.stations.size } == 12)
    var pairs=0
    for (line in RailLine.entries) for (a in line.stations.indices) for (b in line.stations.indices) {
        val f=line.fare(a,b)
        if(a==b) check(f==null && line.stops(a,b).isEmpty()) else {
            val expected=when(line){ RailLine.MRT3 -> if(kotlin.math.abs(a-b)<=2)1300 else 1600; RailLine.LRT1 -> 2000; RailLine.LRT2 -> if(kotlin.math.abs(a-b)==1)1500 else 2000 }
            check(f==expected && f==line.fare(b,a)); check(line.stops(a,b).first()==line.stations[a]); check(line.stops(a,b).last()==line.stations[b]); pairs++
        }
    }
    println("$pairs directed station pairs checked")
}
