package com.onthego.qc.data.local

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "routes")
data class TransitRoute(@PrimaryKey val id: String, val name: String, val mode: String, val source: String, val reviewedDate: String, val status: String, val routingReady: Boolean = false)

@Entity(tableName = "stops")
data class TransitStop(@PrimaryKey val id: String, val name: String, val latitude: Double? = null, val longitude: Double? = null)

@Entity(tableName = "route_stops", primaryKeys = ["routeId", "sequence"], foreignKeys = [ForeignKey(entity = TransitRoute::class, parentColumns = ["id"], childColumns = ["routeId"], onDelete = ForeignKey.CASCADE), ForeignKey(entity = TransitStop::class, parentColumns = ["id"], childColumns = ["stopId"], onDelete = ForeignKey.CASCADE)], indices = [Index("stopId")])
data class RouteStop(val routeId: String, val sequence: Int, val stopId: String)

data class StopRow(val name: String, val sequence: Int)

@Dao
interface TransitDao {
    @Query("SELECT * FROM routes ORDER BY name") fun routes(): Flow<List<TransitRoute>>
    @Query("SELECT stops.name, route_stops.sequence FROM route_stops JOIN stops ON stops.id = route_stops.stopId WHERE routeId = :id ORDER BY sequence") fun stops(id: String): Flow<List<StopRow>>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertRoutes(rows: List<TransitRoute>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertStops(rows: List<TransitStop>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertLinks(rows: List<RouteStop>)
}

@Database(entities = [TransitRoute::class, TransitStop::class, RouteStop::class], version = 1, exportSchema = false)
abstract class TransitDatabase : RoomDatabase() {
    abstract fun transitDao(): TransitDao
    companion object {
        @Volatile private var instance: TransitDatabase? = null
        fun get(context: Context): TransitDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, TransitDatabase::class.java, "onthego_transit.db").build().also { instance = it }
        }
    }
}

class TransitRepository(private val db: TransitDatabase) {
    val routes = db.transitDao().routes()
    fun stops(id: String) = db.transitDao().stops(id)
    suspend fun seed() = db.withTransaction {
        val stations = listOf("North Avenue", "Quezon Avenue", "GMA Kamuning", "Araneta Center-Cubao", "Santolan-Annapolis").mapIndexed { i, name -> TransitStop("mrt3-$i", name) }
        val dao = db.transitDao()
        dao.insertRoutes(listOf(TransitRoute("mrt3-qc", "MRT-3 • Quezon City segment", "MRT", "https://www.dotrmrt3.gov.ph/about-us", "2026-11-29", "Station order verified")))
        dao.insertStops(stations)
        dao.insertLinks(stations.mapIndexed { i, stop -> RouteStop("mrt3-qc", i + 1, stop.id) })
        val railSource = "https://www.lrta.gov.ph/distance-between-stations/"
        val railSegments = listOf(
            Triple("lrt1-qc", "LRT-1 • Quezon City segment", listOf("Fernando Poe Jr. (Roosevelt)", "Balintawak")),
            Triple("lrt2-qc", "LRT-2 • Quezon City segment", listOf("Gilmore", "Betty Go-Belmonte", "Araneta Center-Cubao", "Anonas", "Katipunan"))
        )
        for ((id, title, names) in railSegments) {
            val railStops = names.mapIndexed { index, name -> TransitStop("$id-$index", name) }
            dao.insertRoutes(listOf(TransitRoute(id, title, "LRT", railSource, "2026-11-29", "Station order verified • Both travel directions (reference)")))
            dao.insertStops(railStops)
            dao.insertLinks(railStops.mapIndexed { index, stop -> RouteStop(id, index + 1, stop.id) })
        }
        // Historical corridor references only; vehicle type and current operation unconfirmed.
        val jeepSource = "https://ltfrb.gov.ph/wp-content/uploads/2022/07/Metro-Manila-End-of-SCP-3-Operations_List-of-Routes.pdf"
        val jeepCandidates = listOf("Cubao – Project 4", "Cubao – Roces")
        dao.insertRoutes(jeepCandidates.mapIndexed { i, name ->
            TransitRoute("puj-candidate-${i+1}", "Jeepney candidate: $name", "Jeepney candidate", jeepSource, "2026-11-30", "Historical LTFRB listing (2022) • Vehicle class, service and signboard unconfirmed")
        })
        val modernSource = "https://ltfrb.gov.ph/wp-content/uploads/2020/11/LTFRB-MC-2020-074.pdf"
        dao.insertRoutes(listOf(TransitRoute("puv-n55", "N55: SM North – SM Fairview", "Modern PUV candidate", modernSource, "2026-11-30", "Historical modernization corridor • Current vehicle class, fare and service unconfirmed")))
        // Reference corridors only; no inferred stops or fares.
        val uvSource = "https://ltfrb.gov.ph/wp-content/uploads/2024/05/RESO-053-S-2024-1.pdf"
        val uvCandidates = listOf("Fairview – Philcoa", "Novaliches – Trinoma", "Calumpang – Cubao", "Bignay – SM City North")
        dao.insertRoutes(uvCandidates.mapIndexed { i, name ->
            TransitRoute("uv-candidate-${i+1}", "UV Express candidate: $name", "UV Express", uvSource, "2026-11-30", "LTFRB 2024 low-unit listing • Current service, terminals and fares unconfirmed")
        })
        val busSource = "https://ltfrb.gov.ph/wp-content/uploads/2021/02/LTFRB-MC-2021-008.pdf"
        dao.insertRoutes(listOf(
            TransitRoute("bus-ref-sjdm", "Bus corridor candidate: SJDM – Centris via Fairview / East Avenue", "Bus candidate", busSource, "2026-11-30", "Historical 2021 free-ride program corridor • Current service and fare unconfirmed"),
            TransitRoute("bus-ref-valenzuela", "Bus corridor candidate: Valenzuela Gateway Complex – Welcome Rotonda", "Bus candidate", busSource, "2026-11-30", "Historical 2021 free-ride program corridor • Current service and fare unconfirmed")
        ))
        val source = "https://quezoncity.gov.ph/qcitizen-guides/quezon-city-bus-service-program/"
        val corridors = listOf("QC Hall – Cubao", "QC Hall – Litex / IBP Road", "Welcome Rotonda – Aurora Katipunan", "QC Hall – General Luis", "QC Hall – Mindanao Avenue via Visayas Avenue", "QC Hall – Gilmore", "QC Hall – C5 / Ortigas Avenue Extension", "QC Hall – Muñoz")
        dao.insertRoutes(corridors.mapIndexed { i, name -> TransitRoute("qbus-${i+1}", "Q City Bus ${i+1}: $name", "Bus", source, "2026-11-29", "Official corridor • Free service (eligibility and schedule apply)") })
        val examples = listOf(
            Triple("qbus-2", "https://quezoncity.gov.ph/wp-content/uploads/2025/11/2.-CAO-26-SERVICES-0096-TOR-1.pdf", listOf("QC Hall (NHA) Interchange", "St. Peter Parish Church", "IBP Rd. Maclang General Hospital", "IBP Rd. Quezon City University - Batasan Hills", "IBP Rd. Litex")),
            Triple("qbus-8", "https://quezoncity.gov.ph/wp-content/uploads/2025/11/2.-CAO-26-SERVICES-0096-TOR-6.pdf", listOf("QC Hall (NHA) Interchange", "North Ave. Veterans Hospital / Vertis North", "North Ave. Philippine Medical Association", "Congressional Ave. cor. Abra St."))
        )
        for ((id, document, names) in examples) {
            val stops = names.mapIndexed { i, name -> TransitStop("$id-out-$i", name) }
            dao.insertRoutes(listOf(TransitRoute("$id-out", "$id outbound stop reference", "Bus", document, "2026-11-29", "Procurement stop list • current operation needs confirmation")))
            dao.insertStops(stops)
            dao.insertLinks(stops.mapIndexed { i, stop -> RouteStop("$id-out", i+1, stop.id) })
        }

    }
}
