import com.onthego.qc.domain.model.*
fun main() {
 val walk=JourneyEstimate("walk",1200.0,1800.0,0)
 val rail=JourneyEstimate("rail",900.0,600.0,1300)
 val unknown=JourneyEstimate("unknown",100.0,100.0,null)
 val bus=JourneyEstimate("bus",600.0,200.0,1000,400.0)
 check(rankJourneys(listOf(walk,rail),Ranking.FASTEST,2000.0).first()==rail)
 check(rankJourneys(listOf(walk,rail),Ranking.CHEAPEST,2000.0).first()==walk)
 check(rankJourneys(listOf(walk,rail),Ranking.CHEAPEST,1000.0).first()==rail)
 check(rankJourneys(listOf(walk,rail),Ranking.FASTEST,100.0).isEmpty())
 check(rankJourneys(listOf(unknown,rail),Ranking.CHEAPEST,2000.0).first()==rail)
 check(rankJourneys(listOf(unknown,rail),Ranking.FASTEST,2000.0).first()==unknown)
 check(bus.adjustedSeconds(50)==800.0)
 check(rail.adjustedSeconds(50)==900.0)
 check(rankJourneys(listOf(bus,rail),Ranking.FASTEST,2000.0,100).first()==rail)
 check(rankJourneys(listOf(bus,rail),Ranking.LEAST_WALKING,2000.0,100).first()==bus)
 println("10 journey policy checks passed")
}
