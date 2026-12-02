import com.onthego.qc.domain.model.*
fun main() {
    val n = RoutingNetwork(listOf(NetworkNode("a","A",14.63,121.04),NetworkNode("b","B",14.631,121.04),NetworkNode("c","C",14.7,121.04)), emptyList())
    check(n.nearby("14.63,121.04").map { it.first.id } == listOf("a","b"))
    check(n.nearby("14.63,121.04")[1].second in 110.0..112.0)
    check(n.nearby("NaN,121.04").isEmpty())
    check(n.nearby(null).isEmpty())
    check(n.nearby("14.63,121.04", 10.0).size == 1)
    println("5 geographic checks passed")
}
