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
import android.speech.tts.TextToSpeech
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import com.onthego.qc.data.location.readCurrentLocation
import com.onthego.qc.data.location.LocationFix
import kotlinx.coroutines.delay
import org.osmdroid.util.GeoPoint
import com.onthego.qc.core.designsystem.MapPin
import com.onthego.qc.core.designsystem.PinKind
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
    var guideFix by remember(option.id) { mutableStateOf<LocationFix.Found?>(null) }
    var tracking by remember(option.id) { mutableStateOf(false) }
    var guiding by remember(option.id) { mutableStateOf(false) }
    var voiceEnabled by remember(option.id) { mutableStateOf(true) }
    var voiceReady by remember { mutableStateOf(false) }
    var narrator by remember { mutableStateOf<TextToSpeech?>(null) }
    var replay by remember(option.id) { mutableStateOf(0) }
    var completed by remember(option.id) { mutableStateOf(false) }
    var proximityMessage by remember(option.id, manualStep) { mutableStateOf("") }
    var nearSamples by remember(option.id, manualStep) { mutableStateOf(0) }
    DisposableEffect(context) {
        val engine = TextToSpeech(context.applicationContext) { status ->
            voiceReady = status == TextToSpeech.SUCCESS
        }
        narrator = engine
        onDispose { engine.stop(); engine.shutdown(); narrator = null; voiceReady = false }
    }
    LaunchedEffect(option.id, guiding, voiceEnabled, voiceReady, manualStep, replay, completed, proximityMessage) {
        val engine = narrator
        if (!guiding || !voiceEnabled) engine?.stop()
        else if (voiceReady && engine != null) {
            val step = option.legs.getOrNull(manualStep)
            val message = if (completed) "Journey guide complete. Confirm you have arrived at $campusName."
                else if (proximityMessage.isNotEmpty()) proximityMessage
                else if (step != null) "Step ${manualStep + 1} of ${option.legs.size}. ${step.title}. ${step.detail}."
                else ""
            if (message.isNotBlank()) engine.speak(message, TextToSpeech.QUEUE_FLUSH, null, "guide-${manualStep}-${replay}")
        }
    }
    LaunchedEffect(option.id, tracking) {
        if (tracking) {
            while (true) {
                guideFix = readCurrentLocation(context) as? LocationFix.Found
                delay(5000)
            }
        }
    }
    LaunchedEffect(option.id, guiding, tracking, manualStep, completed) {
        if (!guiding || !tracking || completed) return@LaunchedEffect
        nearSamples = 0
        while (true) {
            delay(5000)
            val fix = guideFix
            val step = option.legs.getOrNull(manualStep) ?: break
            val target = step.points.lastOrNull() ?: break
            if (fix == null || (fix.accuracyMetres?.toDouble() ?: Double.POSITIVE_INFINITY) > 35.0) {
                nearSamples = 0
                continue
            }
            val distance = fix.point.distanceToAsDouble(target)
            if (step.mode != TravelMode.WALK) {
                if (distance <= 200 && proximityMessage.isEmpty()) {
                    proximityMessage = "Approaching your estimated alighting area. Check your surroundings and prepare to get off safely. Confirm before advancing."
                }
                continue
            }
            nearSamples = if (distance <= 40) nearSamples + 1 else 0
            if (nearSamples >= 2 && proximityMessage.isEmpty()) {
                proximityMessage = if (manualStep == option.legs.lastIndex)
                    "You are near your destination. Confirm arrival and tap Finish."
                else "You are near the next boarding area. Confirm the correct vehicle and tap Next step when ready."
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        val mapHeight = (maxHeight * 0.4f).coerceIn(200.dp, 420.dp)
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().height(mapHeight)) {
                OtgMap(option.mapPaths(), option.mapPins(campusName) + listOfNotNull(guideFix?.let { MapPin(it.point, PinKind.USER, "Current location") }), Modifier.fillMaxSize(), cameraKey = option.id)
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
                if (option.legs.any { it.mode == TravelMode.BUS }) {
                    Banner("Bus stops are approximate. Confirm the designated loading area and tap Step done after boarding or alighting.", tone = Tone.Info, title = "Bus guidance")
                }
                if (option.legs.isNotEmpty() && (option.experimental || guiding)) {
                    Banner("Follow these steps manually. Confirm the service, direction and designated loading area before boarding. Vehicle paths and arrival times are estimates.", tone = Tone.Warning, title = "Manual commute guide")
                    val step = option.legs[manualStep.coerceIn(0, option.legs.lastIndex)]
                    Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                        Text("Step ${manualStep + 1} of ${option.legs.size}", style = MaterialTheme.typography.labelLarge)
                        Text(step.title, style = MaterialTheme.typography.titleMedium)
                        Text(step.detail, style = MaterialTheme.typography.bodyMedium)
                        if (guiding) {
                            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                                androidx.compose.material3.OutlinedButton(onClick = { voiceEnabled = !voiceEnabled }) { Text(if (voiceEnabled) "Mute voice" else "Enable voice") }
                                androidx.compose.material3.OutlinedButton(onClick = { replay++ }, enabled = voiceEnabled && voiceReady) { Text("Repeat") }
                            }
                            if (!voiceReady) Text("Voice engine unavailable or loading. Written guidance remains available.")
                            if (completed) Text("Journey guide complete.")
                            if (proximityMessage.isNotEmpty()) Text(proximityMessage, style = MaterialTheme.typography.bodyMedium)
                        }
                        androidx.compose.material3.OutlinedButton(onClick = { tracking = !tracking; if (!tracking) guideFix = null }) { Text(if (tracking) "Stop GPS updates" else "Show my GPS location") }
                        if (tracking) {
                            val fix = guideFix
                            val target = step.points.lastOrNull()
                            val metres = if (fix != null && target != null) fix.point.distanceToAsDouble(target) else null
                            Text(if (metres == null) "Waiting for a fresh location…" else "Straight-line distance to step end: ${distanceLabel(metres)}", style = MaterialTheme.typography.bodySmall)
                            if (metres != null && metres <= 100 && (fix?.accuracyMetres ?: Int.MAX_VALUE) <= 50) {
                                Text("Near the step endpoint. Confirm your surroundings before advancing.", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                            androidx.compose.material3.OutlinedButton(onClick = { completed = false; manualStep-- }, enabled = manualStep > 0, modifier = Modifier.weight(1f)) { Text("Previous") }
                            androidx.compose.material3.Button(onClick = { if (manualStep < option.legs.lastIndex) manualStep++ else completed = true }, enabled = !completed && (guiding || manualStep < option.legs.lastIndex), modifier = Modifier.weight(1f)) { Text(if (manualStep == option.legs.lastIndex) "Finish" else "Next step") }
                        }
                    }
                }
                if (option.navigable) {
                    androidx.compose.material3.OutlinedButton(onClick = { vm.startNavigation(option); onStartNavigation() }) { Text("Open map navigation") }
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
                    text = if (guiding) "Stop voice guide" else "Start voice guide",
                    onClick = { if (guiding) { guiding = false; tracking = false; proximityMessage = ""; guideFix = null } else { manualStep = 0; proximityMessage = ""; completed = false; guiding = true; tracking = true } },
                    enabled = option.legs.isNotEmpty(),
                    icon = Icons.Default.Navigation,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
