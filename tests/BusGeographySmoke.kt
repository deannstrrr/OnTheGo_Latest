import com.onthego.qc.domain.model.*
fun main() {
 val a=BusPoint(14.63,121.04); val b=BusPoint(14.64,121.04)
 val r=BusReference(1,listOf("A","B"),""); val pts=mapOf((1 to 0) to a,(1 to 1) to b)
 check(a.distance(a)==0.0); check(a.distance(b) in 1100.0..1120.0)
 check(busCandidates(a,b,listOf(r),pts,100.0).size==1)
 check(busCandidates(b,a,listOf(r),pts,100.0).isEmpty())
 check(busCandidates(a,b,listOf(r),emptyMap()).isEmpty())
 check(busCandidates(a,b,listOf(r),mapOf((1 to 0) to a,(1 to 1) to a)).isEmpty())
 check(busCandidates(BusPoint(Double.NaN,0.0),b,listOf(r),pts).isEmpty())
 println("7 checks passed")
}
