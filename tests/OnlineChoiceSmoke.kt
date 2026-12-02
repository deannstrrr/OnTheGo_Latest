import com.onthego.qc.domain.model.*
fun main() {
 check(chooseOnline(600.0, 15, Ranking.FASTEST)=="WALK")
 check(chooseOnline(1200.0, 15, Ranking.FASTEST)=="RAIL")
 check(chooseOnline(1200.0, 15, Ranking.CHEAPEST)=="WALK")
 check(chooseOnline(null, 15, Ranking.FASTEST)=="RAIL")
 check(chooseOnline(600.0, null, Ranking.FASTEST)=="WALK")
 check(chooseOnline(null, null, Ranking.CHEAPEST)==null)
 println("6 online ranking checks passed")
}
