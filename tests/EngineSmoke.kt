import com.onthego.qc.domain.model.*
fun main() {
 val a = Leg("A","B","BUS","B1",5,1000,true,true)
 val b = Leg("B","C","WALK","",3,200,true,true)
 check(CommuteEngine.plan(listOf(a,b),"A","C",Ranking.FASTEST).single().minutes == 8)
 check(CommuteEngine.plan(listOf(a.copy(verified=false),b),"A","C",Ranking.FASTEST).isEmpty())
 check(CommuteEngine.plan(listOf(a,b),"C","A",Ranking.FASTEST).isEmpty())
 println("3 checks passed")
}
