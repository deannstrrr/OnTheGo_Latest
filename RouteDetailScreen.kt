package com.onthego.qc.presentation.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.onthego.qc.data.guidance.StepKind
import com.onthego.qc.data.guidance.buildGuideSteps
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.onthego.qc.core.designsystem.Banner
import com.onthego.qc.core.designsystem.EmptyState
import com.onthego.qc.core.designsystem.ModeChain
import com.onthego.qc.core.designsystem.OtgMap
import com.onthego.qc.core.designsystem.PrimaryButton
import com.onthego.qc.core.designsystem.Stat
import com.onthego.qc.core.designsystem.Tone
import com.onthego.qc.core.theme.Space
import com.onthego.qc.data.commute.RouteOption
import com.onthego.qc.data.commute.TravelMode
import com.onthego.qc.data.commute.distanceLabel
import com.onthego.qc.data.commute.fareLabel
import com.onthego.qc.presentation.commute.CommuteViewModel

@Composable
fun RouteDetailScreen(vm: CommuteViewModel, onBack: () -> Unit, onStartNavigation: () -> Unit) {
    val option = vm.selected
    if (option == null) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            EmptyState(Icons.Default.Navigation, "Route no longer available", "Run the search again to refresh your options.", actionLabel = "Back to results", onAction = onBack)
        }
        return
    }
    RouteDetailContent(vm, option, onStartNavigation, showBack = true, onBack = onBack)
}

/** Map on top (outside the scroll area), details below, actions pinned at the bottom. */
@Composable
fun RouteDetailContent(
    vm: CommuteViewModel,
    option: RouteOption,
    onStartNavigation: () -> Unit,
    showBack: Boolean,
    onBack: () -> Unit,
) {
    val campusName = vm.search?.campus?.title.orEmpty()
    var saved by remember(option.id) { mutableStateOf(false) }
    var notesOpen by remember(option.id) { mutableStateOf(false) }
    var manualStep by remember(option.id) { mutableStateOf(0) }
    val context = LocalContext.current
    // Android 13+: the trip notification (lock screen controls) needs permission. Guidance starts either way.
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.startNavigation(option); onStartNavigation()
    }
    fun startGuidance() {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else { vm.startNavigation(option); onStartNavigation() }
    }
    val guideSteps = remember(option.id) { buildGuideSteps(option, campusName) }
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        val mapHeight = (maxHeight * 0.4f).coerceIn(200.dp, 420.dp)
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().height(mapHeight)) {
                OtgMap(option.mapPaths(), option.mapPins(campusName), Modifier.fillMaxSize(), cameraKey = option.id)
                if (showBack) {
                    Surface(
                        onClick = onBack,
                        modifier = Modifier.statusBarsPadding().padding(Space.md).size(44.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface,
                        shadowElevation = 4.dp,
                    ) {
                        Box(contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    }
                }
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Space.page, vertical = Space.xl),
                verticalArrangement = Arrangement.spacedBy(Space.xl),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                    RouteBadges(option)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(option.title, style = MaterialTheme.typography.headlineSmall)
                            Text("Arrive around ${arrivalLabel(option.minutes)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        ModeChain(option.legs.map { it.mode }, size = 28.dp)
                    }
                }
                Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceVariant).padding(Space.lg)) {
                    Stat("Travel time", minutesLabel(option.minutes))
                    Stat("Fare", fareLabel(option.fareCentavos))
                    Stat("Walking", distanceLabel(option.walkingMetres))
                }
                if (option.navigable) {
                    Banner(
                        "Voice guidance keeps running with your screen off. It tells you where to wait, counts down your stops, and finds a new route if you miss your drop-off or go the wrong way.",
                        tone = Tone.Info, title = "Hands-free guidance",
                    )
                }
                if (option.legs.any { it.mode == TravelMode.BUS }) {
                    Banner("Bus stops are approximate (about 100 m). Use the designated loading area; guidance detects boarding from your speed, or tap Step done.", tone = Tone.Info, title = "Bus guidance")
                }
                // Waiting points: where to stand for each ride.
                guideSteps.filter { it.kind == StepKind.WAIT }.forEach { step ->
                    val wait = step.wait ?: return@forEach
                    Column(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceVariant).padding(Space.lg),
                        verticalArrangement = Arrangement.spacedBy(Space.xs),
                    ) {
                        Text("Where to wait: ${step.stops.firstOrNull()?.name ?: "boarding point"}", style = MaterialTheme.typography.titleSmall)
                        Text("Look for ${wait.lookFor}", style = MaterialTheme.typography.bodyMedium)
                        Text("Vehicles ${wait.direction}. ${wait.positioning}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Point accurate to about ${wait.radiusMetres.toInt()} m • usual wait about ${wait.waitMinutes} min", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (!option.navigable && option.legs.isNotEmpty()) {
                    Banner("Follow these steps manually. Confirm the service, direction and designated loading area before boarding. Vehicle paths and arrival times are estimates.", tone = Tone.Warning, title = "Manual commute guide")
                    val step = option.legs[manualStep.coerceIn(0, option.legs.lastIndex)]
                    Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                        Text("Step ${manualStep + 1} of ${option.legs.size}", style = MaterialTheme.typography.labelLarge)
                        Text(step.title, style = MaterialTheme.typography.titleMedium)
                        Text(step.detail, style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                            androidx.compose.material3.OutlinedButton(onClick = { manualStep-- }, enabled = manualStep > 0, modifier = Modifier.weight(1f)) { Text("Previous") }
                            androidx.compose.material3.Button(onClick = { manualStep++ }, enabled = manualStep < option.legs.lastIndex, modifier = Modifier.weight(1f)) { Text("Next step") }
                        }
                    }
                }
                LegTimeline(option, campusName)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column {
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                            .padding(vertical = Space.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Good to know", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        androidx.compose.material3.IconButton(onClick = { notesOpen = !notesOpen }) {
                            Icon(if (notesOpen) Icons.Default.ExpandLess else Icons.Default.ExpandMore, if (notesOpen) "Hide notes" else "Show notes")
                        }
                    }
                    if (notesOpen) {
                        Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                            option.notes.forEach { note ->
                                Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                                    Text("•", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Text("Map data © OpenStreetMap contributors", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Space.page, vertical = Space.md),
                horizontalArrangement = Arrangement.spacedBy(Space.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val canSave = option.navigable
                if (saved) {
                    FilledIconButton(onClick = {}, modifier = Modifier.size(54.dp), colors = IconButtonDefaults.filledIconButtonColors()) {
                        Icon(Icons.Default.Bookmark, "Saved")
                    }
                } else {
                    OutlinedIconButton(onClick = { saved = vm.saveSelected(option) }, enabled = canSave, modifier = Modifier.size(54.dp)) {
                        Icon(Icons.Default.BookmarkBorder, "Save route")
                    }
                }
                PrimaryButton(
                    text = if (option.navigable) "Start guidance" else "Manual guide only",
                    onClick = ::startGuidance,
                    enabled = option.navigable,
                    icon = Icons.Default.Navigation,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
