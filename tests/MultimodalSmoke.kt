import com.onthego.qc.domain.model.*
import java.io.File
fun main() {
 val n=RoutingNetwork.parse(File("app/src/main/assets/multimodal_demo.tsv").readText())
 for ((campus,fast,cheap) in listOf(Triple("CIIT Interweave",23,45),Triple("CIIT Glitch Tower",24,47))) {
 val f=n.plan("14.63,121.04",campus,Ranking.FASTEST).first()
 val c=n.plan("14.63,121.04",campus,Ranking.CHEAPEST).first()
 check(f.minutes==fast && f.fareCentavos==5600L)
 check(c.minutes==cheap && c.fareCentavos==3500L)
 check(f.legs.map{it.mode}==listOf("WALK","JEEPNEY","RAIL","RAIL","BUS"))
 check(c.legs.map{it.mode}==listOf("WALK","Q_CITY_BUS","UV_EXPRESS","MODERN_PUV"))
 }
 println("8 checks passed")
}
