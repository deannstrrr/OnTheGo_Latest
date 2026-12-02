package com.onthego.qc.presentation.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.onthego.qc.BuildConfig
import com.onthego.qc.core.designsystem.ChoiceChips
import com.onthego.qc.core.designsystem.EmptyState
import com.onthego.qc.core.designsystem.ModeIcon
import com.onthego.qc.core.designsystem.OtgCard
import com.onthego.qc.core.designsystem.SectionHeader
import com.onthego.qc.core.designsystem.SegmentedControl
import com.onthego.qc.core.theme.Space
import com.onthego.qc.data.commute.TravelMode
import com.onthego.qc.data.commute.distanceLabel
import com.onthego.qc.data.commute.fareLabel
import com.onthego.qc.presentation.commute.CommuteViewModel
import com.onthego.qc.data.local.JourneyLibrary
import com.onthego.qc.data.local.JourneyRecord
import java.text.DateFormat
import java.util.Date

private fun JourneyRecord.travelMode(): TravelMode = runCatching { TravelMode.valueOf(mode) }.getOrDefault(TravelMode.WALK)

@Composable
fun TripsScreen(modifier: Modifier = Modifier, onPlan: () -> Unit) {
    val context = LocalContext.current
    val library = remember(context) { JourneyLibrary(context) }
    var kind by rememberSaveable { mutableStateOf("saved") }
    var records by remember(kind) { mutableStateOf(library.read(kind)) }
    var confirm by remember { mutableStateOf(false) }
    Column(modifier.fillMaxSize().statusBarsPadding()) {
        Column(Modifier.padding(horizontal = Space.page, vertical = Space.lg), verticalArrangement = Arrangement.spacedBy(Space.lg)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Trips", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                if (records.isNotEmpty()) TextButton(onClick = { confirm = true }) { Text("Clear all") }
            }
            SegmentedControl(listOf("saved" to "Saved", "history" to "Recent"), kind, { kind = it })
        }
        if (records.isEmpty()) {
            EmptyState(
                if (kind == "saved") Icons.Default.BookmarkBorder else Icons.Default.History,
                if (kind == "saved") "No saved routes" else "No recent trips",
                if (kind == "saved") "Save a route from its details to find it here." else "Trips you start with guidance appear here.",
                actionLabel = "Plan a trip",
                onAction = onPlan,
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = Space.page, end = Space.page, bottom = Space.xxl),
                verticalArrangement = Arrangement.spacedBy(Space.md),
            ) {
                itemsIndexed(records, key = { _, r -> "${r.time}-${r.mode}" }) { index, record ->
                    OtgCard(Modifier.fillMaxWidth().widthIn(max = 720.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                            ModeIcon(record.travelMode(), size = 44.dp)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(record.campus, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${minutesLabel(record.minutes)} • ${fareLabel(record.fare)} • ${distanceLabel(record.walking)} walk",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(record.time)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { records = records.filterIndexed { i, _ -> i != index }; library.write(kind, records) }) {
                                Icon(Icons.Default.DeleteOutline, "Remove", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                item {
                    Text(
                        if (kind == "saved") "Saved routes are estimates from when you searched. Search again before you travel." else "Trips you started, not proof of completed journeys.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(if (kind == "saved") "Clear saved routes?" else "Clear recent trips?") },
        text = { Text("This removes them from this device.") },
        confirmButton = { TextButton(onClick = { library.write(kind, emptyList()); records = emptyList(); confirm = false }) { Text("Clear") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
    )
}

@Composable
fun SettingsScreen(vm: CommuteViewModel, onOpenLabs: () -> Unit, onOpenPhotos: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = Space.page, vertical = Space.lg),
        verticalArrangement = Arrangement.spacedBy(Space.xl),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium)

        OtgCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.lg)) {
                SectionHeader("Route priority", subtitle = "Which option we suggest first")
                SegmentedControl(RankingOptions, vm.ranking, vm::updateRanking)
                SectionHeader("Maximum walking", subtitle = "Total walking per trip, including transfers")
                ChoiceChips(WalkingLimits, vm.walkingLimit, vm::updateWalkingLimit)
            }
        }

        OtgCard(Modifier.fillMaxWidth()) {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                Icon(if (vm.routingConfigured) Icons.Default.CloudDone else Icons.Default.CloudOff, null, tint = if (vm.routingConfigured) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error)
                Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    Text(if (vm.routingConfigured) "Route search is ready" else "Route search not set up", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (vm.routingConfigured) "Walking paths come from the OnTheGo routing service. No account or API key needed."
                        else "This build has no routing server configured. See backend/README.md.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        OtgCard(Modifier.fillMaxWidth()) {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                Icon(Icons.Default.Shield, null, tint = MaterialTheme.colorScheme.primary)
                Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    Text("Your privacy", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "When you search, your current coordinates and the campus are sent to the OnTheGo routing service and its provider, openrouteservice, to calculate walking paths. " +
                            "Results are cached on the server for up to 15 minutes. Saved routes and preferences stay on this phone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        GuidanceBackgroundCard()

        OtgCard(Modifier.fillMaxWidth(), onClick = onOpenPhotos) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                Icon(Icons.Default.PhotoLibrary, null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f)) {
                    Text("Reference photos", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (vm.photos.count == 0) "Street and jeepney sign photos from the team's Drive" else "${vm.photos.count} photos of signs, stops and entrances",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        OtgCard(Modifier.fillMaxWidth(), onClick = onOpenLabs) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                Icon(Icons.Default.Science, null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f)) {
                    Text("Transit data & labs", style = MaterialTheme.typography.titleSmall)
                    Text("Transport directory, rail fares, Q City Bus stops, simulations", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            Text("OnTheGo ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelLarge)
            Text("Map data © OpenStreetMap contributors. Walking paths by openrouteservice.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Estimates only. Always check signs, stations and crossings on the ground.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(Space.lg))
    }
}

/** Explains screen-off guidance and links to the battery setting that keeps it reliable. */
@Composable
private fun GuidanceBackgroundCard() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var unrestricted by remember { mutableStateOf(com.onthego.qc.guidance.GuidanceSession.batteryUnrestricted(context)) }
    OtgCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            Text("Guidance with the screen off", style = MaterialTheme.typography.titleSmall)
            Text(
                "Voice guidance, GPS and rerouting keep running while your phone is locked or you use other apps. " +
                    "They can't run when the phone is switched off." +
                    if (unrestricted) " Battery use is set to Unrestricted. Good." else " For reliable prompts, set OnTheGo's battery use to Unrestricted. Some phones pause apps to save power.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!unrestricted) TextButton(onClick = {
                runCatching { context.startActivity(com.onthego.qc.guidance.GuidanceSession.batterySettingsIntent(context)) }
                unrestricted = com.onthego.qc.guidance.GuidanceSession.batteryUnrestricted(context)
            }) { Text("Open battery settings") }
        }
    }
}
