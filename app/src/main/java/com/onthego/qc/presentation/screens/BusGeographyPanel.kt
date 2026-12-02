package com.onthego.qc.presentation.screens

import android.location.Geocoder
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.onthego.qc.core.designsystem.OtgCard
import com.onthego.qc.core.designsystem.SectionHeader
import com.onthego.qc.core.theme.Space
import com.onthego.qc.data.commute.BusLookup
import com.onthego.qc.domain.model.*
import kotlinx.coroutines.*
import java.util.Locale

@Composable
internal fun BusGeographyPanel(origin: String?, destination: String?, busLookup: BusLookup) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var candidates by remember { mutableStateOf<List<BusCandidate>>(emptyList()) }
    
    val address = when(destination) {
        "CIIT Interweave" -> "94 Kamuning Road, Quezon City, Philippines"
        "CIIT Glitch Tower" -> "65 Kamuning Road, Quezon City, Philippines"
        else -> null
    }
    OtgCard(Modifier.fillMaxWidth()) { Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
        SectionHeader("Bus stop discovery", subtitle = "Experimental • uses on-device address lookup")
        Text("Finds published outbound stops near you and the campus. Locations are approximate. Your location stays on the device for this check.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(enabled = !busy && origin != null && address != null, onClick = {
            val start = origin ?: return@OutlinedButton
            val target = address ?: return@OutlinedButton
            busy = true; status = "Looking up published stops…"; candidates = emptyList()
            scope.launch {
                try {
                    val output = withContext(Dispatchers.IO) {
                        val parts = start.split(",").map { it.trim().toDouble() }
                        require(parts.size == 2)
                        val p = BusPoint(parts[0],parts[1]); require(p.valid())
                        require(Geocoder.isPresent()) { "Address lookup unavailable on this device." }
                        val geo = Geocoder(context, Locale("en","PH"))
                        @Suppress("DEPRECATION")
                        fun lookup(query: String): BusPoint? = try {
                            geo.getFromLocationName(query, 1)?.firstOrNull()?.let { a ->
                                if (a.hasLatitude() && a.hasLongitude() && a.countryCode.equals("PH",true)) BusPoint(a.latitude,a.longitude).takeIf { it.valid() && it.lat in 14.55..14.80 && it.lon in 120.95..121.16 } else null
                            }
                        } catch (e: Exception) { null }
                        val campus = lookup(target) ?: error("Campus address lookup unavailable.")
                        busLookup.discover(org.osmdroid.util.GeoPoint(p.lat,p.lon),org.osmdroid.util.GeoPoint(campus.lat,campus.lon))
                    }
                    candidates = output.candidates
                    status = output.status()

                } catch (e: CancellationException) { throw e } catch (e: Exception) { status = "Stop discovery unavailable. Check internet and campus lookup." } finally { busy = false }
            }
        }) { Text(if (busy) "Looking up stops…" else "Find nearby bus stops") }
        if (origin == null || address == null) Text("Set your location and a campus on the map first.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodySmall)
        if (!busy && status.isNotEmpty() && candidates.isEmpty()) Text("No candidate found. This does not mean no bus service exists.")
        candidates.take(3).forEach { c ->
            HorizontalDivider()
            Text("Route ${c.route.number}: ${c.route.stops[c.from]} → ${c.route.stops[c.to]}")
            Text("Approximate straight-line access: ${c.access.toInt()} m • exit: ${c.exit.toInt()} m")
            Text(c.route.journey(c.from,c.to).joinToString(" → "))
            Text("Published fare ₱0; travel time unknown. Not a navigation recommendation.")
        }
    } }
}
