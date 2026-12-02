package com.onthego.qc.presentation.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GpsNotFixed
import androidx.compose.material.icons.filled.GpsOff
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.onthego.qc.core.designsystem.Banner
import com.onthego.qc.core.designsystem.EmptyState
import com.onthego.qc.core.designsystem.MapPath
import com.onthego.qc.core.designsystem.MapPin
import com.onthego.qc.core.designsystem.OtgMap
import com.onthego.qc.core.designsystem.Pill
import com.onthego.qc.core.designsystem.PinKind
import com.onthego.qc.core.designsystem.PrimaryButton
import com.onthego.qc.core.designsystem.ReferencePhotoStrip
import com.onthego.qc.core.designsystem.SecondaryButton
import com.onthego.qc.core.designsystem.Tone
import com.onthego.qc.core.theme.ModeColors
import com.onthego.qc.core.theme.Space
import com.onthego.qc.data.commute.TravelMode
import com.onthego.qc.data.commute.distanceLabel
import com.onthego.qc.data.guidance.AlertKind
import com.onthego.qc.data.guidance.GuideStep
import com.onthego.qc.data.guidance.StepKind
import com.onthego.qc.guidance.GpsState
import com.onthego.qc.guidance.GuidanceSession
import com.onthego.qc.guidance.GuidanceUiState
import kotlin.math.ceil

private fun colorFor(mode: TravelMode) = when (mode) {
    TravelMode.WALK -> ModeColors.Walk
    TravelMode.RAIL -> ModeColors.Rail
    else -> ModeColors.Bus
}

/**
 * Live view of the trip run by the background guidance service. Closing this screen or turning
 * the screen off does not stop guidance; only "End trip" (here or in the notification) does.
 */
@Composable
fun NavigationScreen(onClose: () -> Unit, onEnd: () -> Unit) {
    val state by GuidanceSession.state.collectAsState()
    val ui = state
    if (ui == null) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(Space.page), verticalArrangement = Arrangement.Center) {
            EmptyState(Icons.Default.Flag, "No active trip", "Start guidance from a route's details.", actionLabel = "Back", onAction = onClose)
        }
        return
    }
    if (ui.snapshot.arrived) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(Space.page), verticalArrangement = Arrangement.Center) {
            EmptyState(Icons.Default.Flag, "You've arrived", "Trip to ${ui.trip.campus.title} complete.", tone = Tone.Success, actionLabel = "Done", onAction = onEnd)
        }
        return
    }
    val step = ui.snapshot.step ?: return
    val index = ui.snapshot.index

    val paths = ui.steps.mapIndexed { i, s ->
        val base = colorFor(s.mode)
        MapPath(s.points, if (i == index) base else base.copy(alpha = if (i < index) 0.2f else 0.4f), dashed = s.schematic || s.kind != StepKind.WALK)
    }
    val pins = buildList {
        when (step.kind) {
            StepKind.WAIT -> step.wait?.let { add(MapPin(it.point, PinKind.STOP, "Wait here", colorFor(step.mode), it.radiusMetres)) }
            StepKind.RIDE -> {
                step.stops.drop(1).dropLast(1).forEach { stop -> stop.point?.let { add(MapPin(it, PinKind.STOP, stop.name, colorFor(step.mode))) } }
                step.target?.let { add(MapPin(it, PinKind.DESTINATION, "Get off: ${step.alightName}", colorFor(step.mode), 120.0)) }
            }
            StepKind.WALK -> step.target?.let { add(MapPin(it, if (index == ui.steps.lastIndex) PinKind.DESTINATION else PinKind.STOP, "Step end", ModeColors.Walk)) }
        }
        ui.position?.let { add(MapPin(it, PinKind.USER, "You")) }
    }

    Box(Modifier.fillMaxSize()) {
        OtgMap(paths, pins, Modifier.fillMaxSize(), fitPaddingDp = 64, cameraKey = index to ui.steps.size)
        Row(Modifier.statusBarsPadding().padding(Space.md).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            RoundButton(onClose) { Icon(Icons.Default.Close, "Hide guidance screen (guidance keeps running)") }
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                RoundButton({ GuidanceSession.repeat() }) { Icon(Icons.Default.Replay, "Repeat instruction") }
                RoundButton({ GuidanceSession.setVoice(!ui.voiceOn) }) {
                    Icon(if (ui.voiceOn) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff, if (ui.voiceOn) "Mute voice" else "Unmute voice")
                }
            }
        }

        Surface(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().widthIn(max = 640.dp)
                .shadow(16.dp, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(Space.page),
                verticalArrangement = Arrangement.spacedBy(Space.md),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Step ${index + 1} of ${ui.steps.size}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                    GpsPill(ui)
                }
                LinearProgressIndicator(progress = { (index + 1f) / ui.steps.size }, modifier = Modifier.fillMaxWidth())
                AlertBanner(ui)
                Text(step.instruction, style = MaterialTheme.typography.headlineSmall)
                StepDetails(step, ui)
                ReferencePhotoStrip(step.photoKeys, height = 96.dp)
                val remainingSeconds = ui.steps.drop(index).sumOf { it.seconds }
                Text(
                    "About ${ceil(remainingSeconds / 60).toInt()} min left (planned) • to ${ui.trip.campus.title}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (ui.gps == GpsState.NoPermission || ui.gps == GpsState.ProvidersOff) {
                    Banner(
                        if (ui.gps == GpsState.NoPermission) "Allow location for OnTheGo so guidance can follow you." else "Location is turned off. Turn it on so guidance can follow you.",
                        tone = Tone.Warning,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                    if (index > 0) SecondaryButton("Back", onClick = { GuidanceSession.back() })
                    PrimaryButton(
                        text = when {
                            step.kind == StepKind.WAIT -> "I'm on board"
                            step.kind == StepKind.RIDE -> "I got off"
                            index == ui.steps.lastIndex -> "I've arrived"
                            else -> "I'm here"
                        },
                        onClick = { GuidanceSession.confirm() },
                        icon = Icons.Default.Check,
                        modifier = Modifier.weight(1f),
                    )
                }
                BackgroundNote()
                TextButton(onClick = onEnd, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("End trip") }
            }
        }
    }
}

@Composable
private fun StepDetails(step: GuideStep, ui: GuidanceUiState) {
    val box = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceVariant).padding(Space.md)
    when (step.kind) {
        StepKind.WALK -> Text(
            listOfNotNull(ui.snapshot.distanceToTarget?.let { "${distanceLabel(it)} to go" }, step.detail.takeIf { it.isNotBlank() }).joinToString(" • "),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        StepKind.WAIT -> step.wait?.let { wait ->
            Column(box, verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                Text("Look for ${wait.lookFor}", style = MaterialTheme.typography.titleSmall)
                Text("Vehicles should be ${wait.direction}.", style = MaterialTheme.typography.bodyMedium)
                Text(wait.positioning, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val distance = ui.position?.distanceToAsDouble(wait.point)
                Text(
                    (distance?.let { if (it <= wait.radiusMetres) "You're at the waiting point. " else "${distanceLabel(it)} from the waiting point. " } ?: "") +
                        "Usual wait about ${wait.waitMinutes} min. Guidance notices when you board.",
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        StepKind.RIDE -> Column(box, verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            val remaining = ui.snapshot.stopsRemaining
            Text(
                when {
                    remaining == null -> "Get off at ${step.alightName}"
                    remaining <= 1 -> "Next stop: ${step.alightName}. Get ready to get off."
                    else -> "$remaining stops to ${step.alightName}"
                },
                style = MaterialTheme.typography.titleSmall,
            )
            ui.snapshot.nextStop?.takeIf { it != step.alightName }?.let { Text("Next stop: $it", style = MaterialTheme.typography.bodyMedium) }
            step.towards?.let { Text("Toward $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            ui.snapshot.distanceToTarget?.let { Text("${distanceLabel(it)} to your stop", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (step.stops.size > 2) {
                Text(step.stops.joinToString(" → ") { it.name }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun AlertBanner(ui: GuidanceUiState) {
    if (ui.rerouting) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Text(ui.snapshot.alert?.message ?: "Finding a new route…", style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    val alert = ui.snapshot.alert ?: return
    val tone = when (alert.kind) {
        AlertKind.MISSED_STOP, AlertKind.WRONG_DIRECTION, AlertKind.WRONG_WAY, AlertKind.OFF_ROUTE -> Tone.Error
        AlertKind.ALIGHT_NOW -> Tone.Success
        AlertKind.PREPARE -> Tone.Warning
        else -> Tone.Info
    }
    Banner(alert.message, tone = tone)
}

/** Explains background operation and offers the battery setting that keeps it reliable. */
@Composable
private fun BackgroundNote() {
    val context = LocalContext.current
    var unrestricted by remember { mutableStateOf(GuidanceSession.batteryUnrestricted(context)) }
    if (unrestricted) {
        Text(
            "Guidance keeps running and speaking with your screen off or another app open. Controls are in the notification.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        Banner(
            "Guidance keeps running with the screen off. Some phones still pause apps to save battery; set OnTheGo's battery use to \"Unrestricted\" for reliable voice prompts.",
            tone = Tone.Info,
            actionLabel = "Battery settings",
            onAction = {
                runCatching { context.startActivity(GuidanceSession.batterySettingsIntent(context)) }
                unrestricted = GuidanceSession.batteryUnrestricted(context)
            },
        )
    }
}

@Composable
private fun RoundButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    Surface(onClick = onClick, modifier = Modifier.size(44.dp), shape = CircleShape, color = MaterialTheme.colorScheme.surface, shadowElevation = 4.dp) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}

@Composable
private fun GpsPill(ui: GuidanceUiState) {
    when (ui.gps) {
        GpsState.Live -> Pill("GPS ±${ui.accuracyMetres?.toInt() ?: "?"} m", tone = Tone.Success, icon = Icons.Default.GpsFixed)
        GpsState.Waiting -> Pill("Finding GPS…", tone = Tone.Neutral, icon = Icons.Default.GpsNotFixed)
        GpsState.Lost -> Pill("GPS lost", tone = Tone.Warning, icon = Icons.Default.GpsNotFixed)
        else -> Pill("GPS off", tone = Tone.Warning, icon = Icons.Default.GpsOff)
    }
}
