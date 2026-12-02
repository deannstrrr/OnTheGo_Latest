import com.onthego.qc.domain.model.*
fun main() {
    val nodes = (0..2).map { NetworkNode("MRT3:$it", "Station $it", 14.6 + it * .01, 121.0) } + NetworkNode("campus", "CIIT Interweave",14.63,121.0)
    fun segment(a:Int,b:Int) = Leg("MRT3:$a","MRT3:$b","RAIL_SEGMENT","MRT-3",3,1000,true,true)
    val walk = Leg("MRT3:2","campus","WALK","Walk",5,300,true,true,0)
    val raw = RoutingNetwork(nodes,listOf(segment(0,1),segment(1,2),walk))
    val graph = RailNetwork.expand(raw)
    check(graph.edges.count { it.mode == "RAIL" } == 3)
    check(graph.edges.none { it.from == "MRT3:2" && it.to == "MRT3:0" })
    for (ranking in Ranking.entries) {
        val j = graph.plan("14.6,121.0","CIIT Interweave",ranking).single()
        check(j.fareCentavos == 1300L && j.minutes == 11 && j.legs.size == 2)
    }
    check(RailNetwork.expand(raw.copy(edges = raw.edges.drop(1))).plan("14.6,121.0","CIIT Interweave",Ranking.FASTEST).isEmpty())
    check(RailNetwork.expand(raw.copy(edges = raw.edges.dropLast(1))).plan("14.6,121.0","CIIT Interweave",Ranking.CHEAPEST).isEmpty())
    println("Rail network smoke checks passed")
}
