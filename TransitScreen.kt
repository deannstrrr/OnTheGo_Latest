package com.onthego.qc.presentation.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import com.onthego.qc.data.local.*
import kotlinx.coroutines.CancellationException
import com.onthego.qc.core.designsystem.Banner
import com.onthego.qc.core.designsystem.OtgCard
import com.onthego.qc.core.designsystem.Pill
import com.onthego.qc.core.designsystem.ReferencePhotoStrip
import com.onthego.qc.data.reference.ReferenceKeys
import com.onthego.qc.core.designsystem.Tone
import com.onthego.qc.core.theme.Space

@Composable
fun TransitScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val repository = remember(context) { TransitRepository(TransitDatabase.get(context)) }
    val routes by repository.routes.collectAsState(initial = emptyList())
    var error by remember { mutableStateOf<String?>(null) }
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(repository) {
        try { repository.seed(); ready = true }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = "Could not initialize transit database: ${e.message}" }
    }
    Column(modifier.fillMaxSize()) {
    LabsTopBar("Transport directory", onBack)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(Space.page), verticalArrangement = Arrangement.spacedBy(Space.md)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                Banner("Reference list for CIIT Interweave and Glitch Tower. Not live service information.", tone = Tone.Info)
                error?.let { Banner(it, tone = Tone.Error) }
                if (!ready && error == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        item {
            OtgCard(Modifier.fillMaxWidth()) { Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                Text("Good to know", style = MaterialTheme.typography.titleSmall)
                Text("Araneta Center-Cubao: MRT-3 and LRT-2 have separate stations, separate fares and a walking connection.", style = MaterialTheme.typography.bodySmall)
                Text("Jeepney, UV Express and bus corridors below are historical candidates. Confirm signboards, boarding points, fares and current service on the ground.", style = MaterialTheme.typography.bodySmall)
            } }
        }
        items(routes, key = { it.id }) { route ->
            val stopFlow = remember(route.id) { repository.stops(route.id) }
            val stops by stopFlow.collectAsState(initial = emptyList())
            OtgCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(route.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Pill(route.mode)
                    }
                    Text(route.status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (stops.isNotEmpty()) Text(stops.joinToString(" → ") { it.name }, style = MaterialTheme.typography.bodyMedium)
                    ReferencePhotoStrip(listOf(ReferenceKeys.route(route.id)), label = "Photos")
                    Text("Source reviewed ${route.reviewedDate} • ${route.source}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item { Text("Pending verified data", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = Space.sm)) }
        items(listOf("Verified traditional / modern jeepney services", "Verified bus services / EDSA Carousel", "Verified UV Express / other PUV services")) { mode ->
            OtgCard(Modifier.fillMaxWidth()) { Column { Text(mode, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold); Text("No validated records imported yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
        }
    }
    }
}
