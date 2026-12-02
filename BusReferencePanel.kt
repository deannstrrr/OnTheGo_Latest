package com.onthego.qc.presentation.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import com.onthego.qc.core.designsystem.OtgCard
import com.onthego.qc.core.designsystem.SectionHeader
import com.onthego.qc.core.theme.Space
import com.onthego.qc.domain.model.BusReferences

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BusReferencePanel() {
    var expanded by remember { mutableStateOf(false) }
    var index by remember { mutableStateOf(0) }
    var from by remember { mutableStateOf(0) }
    var to by remember { mutableStateOf(1) }
    val route = BusReferences.routes[index]
    val uri = LocalUriHandler.current
    OtgCard(Modifier.fillMaxWidth()) { Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
        SectionHeader("Q City Bus stops", subtitle = "Published outbound stop lists") {
            TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Hide" else "Explore") }
        }
        if (expanded) {
            Text("Outbound reference only. Check stop locations, service hours and direction before you travel.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                BusReferences.routes.forEachIndexed { i, r ->
                    FilterChip(selected = index == i, onClick = { index = i; from = 0; to = 1 }, label = { Text("Route ${r.number}: ${r.stops.first()} – ${r.stops.last()}") })
                }
            }
            Text("Board at", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) { route.stops.forEachIndexed { i, stop -> FilterChip(selected = from == i, onClick = { from = i }, label = { Text(stop) }) } }
            Text("Get off at", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) { route.stops.forEachIndexed { i, stop -> FilterChip(selected = to == i, onClick = { to = i }, label = { Text(stop) }) } }
            val path = route.journey(from, to)
            if (path.isEmpty()) Text("Pick a later stop in the outbound direction.", color = MaterialTheme.colorScheme.onSurfaceVariant) else {
                Text(path.joinToString(" → "), style = MaterialTheme.typography.bodyMedium)
                Text("Free under the program. Travel time and current boarding availability unknown.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row {
                TextButton(onClick = { runCatching { uri.openUri(route.source) } }) { Text("Stop source") }
                TextButton(onClick = { runCatching { uri.openUri(BusReferences.advisory) } }) { Text("Service advisory") }
            }
        }
    } }
}
