import com.onthego.qc.domain.model.*
fun main() {
 val a=BusPoint(14.63,121.04); val b=BusPoint(14.64,121.04)
 val r=BusReference(1,listOf("A","B"),""); val pts=mapOf((1 to 0) to a,(1 to 1) to b)
 check(discoverBusPairs(a,b,listOf(r),pts).radius==1500.0)
 check(discoverBusPairs(BusPoint(14.612,121.04),b,listOf(r),pts).radius==2500.0)
 check(discoverBusPairs(BusPoint(14.60,121.04),b,listOf(r),pts).radius==4000.0)
 check(discoverBusPairs(BusPoint(14.58,121.04),b,listOf(r),pts).candidates.isEmpty())
 check(discoverBusPairs(a,b,listOf(r),emptyMap()).nearestAccess==null)
 println("5 adaptive checks passed")
}
