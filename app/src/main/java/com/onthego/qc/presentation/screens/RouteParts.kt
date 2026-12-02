package com.onthego.qc.presentation.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.onthego.qc.core.designsystem.LegBar
import com.onthego.qc.core.designsystem.MapPath
import com.onthego.qc.core.designsystem.MapPin
import com.onthego.qc.core.designsystem.ModeChain
import com.onthego.qc.core.designsystem.ModeIcon
import com.onthego.qc.core.designsystem.OtgCard
import com.onthego.qc.core.designsystem.PinKind
import com.onthego.qc.core.designsystem.ReferencePhotoStrip
import com.onthego.qc.core.designsystem.Pill
import com.onthego.qc.core.designsystem.Tone
import com.onthego.qc.core.designsystem.style
import com.onthego.qc.core.theme.Space
import com.onthego.qc.data.commute.RouteBadge
import com.onthego.qc.data.commute.RouteOption
import com.onthego.qc.data.commute.distanceLabel
import com.onthego.qc.data.commute.fareLabel
import java.text.DateFormat
import java.util.Date
import kotlin.math.ceil

fun minutesLabel(minutes: Int): String = if (minutes < 60) "$minutes min" else "${minutes / 60} h ${minutes % 60} min"

fun arrivalLabel(minutes: Int): String =
    DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(System.currentTimeMillis() + minutes * 60_000L))

@Composable
fun RouteBadges(option: RouteOption, modifier: Modifier = Modifier) {
    val badges = option.badges
    if (badges.isEmpty()) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (RouteBadge.BEST in badges) Pill("Best match", tone = Tone.Info, icon = Icons.Default.Star)
        if (RouteBadge.FASTEST in badges) Pill("Fastest", tone = Tone.Success, icon = Icons.Default.Bolt)
        if (RouteBadge.CHEAPEST in badges) Pill("Cheapest", tone = Tone.Success, icon = Icons.Default.Savings)
        if (RouteBadge.EXPERIMENTAL in badges) Pill("Experimental", tone = Tone.Warning)
        if (RouteBadge.OVER_LIMIT in badges) Pill("Over walking limit", tone = Tone.Neutral)
    }
}

@Composable
fun RouteCard(option: RouteOption, onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean = false) {
    OtgCard(
        modifier = modifier.fillMaxWidth().semantics(mergeDescendants = true) {
            contentDescription = "${option.title}, ${option.minutes} minutes, ${fareLabel(option.fareCentavos)}, ${distanceLabel(option.walkingMetres)} walking"
        },
        onClick = onClick,
        highlighted = selected || RouteBadge.BEST in option.badges,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Space.md)) {
            RouteBadges(option)
            Row(verticalAlignment = Alignment.CenterVertically) {
                ModeChain(option.legs.map { it.mode }, Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End) {
                    Text(minutesLabel(option.minutes), style = MaterialTheme.typography.headlineSmall)
                    Text("Arrive ~${arrivalLabel(option.minutes)}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            LegBar(option.legs.map { it.mode to it.seconds })
            Row(horizontalArrangement = Arrangement.spacedBy(Space.lg)) {
                Text(option.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text(fareLabel(option.fareCentavos), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                Text("${distanceLabel(option.walkingMetres)} walk", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Vertical step list: coloured dot + connector per leg, ending at the campus. */
@Composable
fun LegTimeline(option: RouteOption, campusName: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        option.legs.forEach { leg ->
            val style = leg.mode.style()
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                Column(Modifier.width(40.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                    ModeIcon(leg.mode, size = 32.dp)
                    Box(Modifier.width(4.dp).weight(1f).padding(vertical = 4.dp).clip(CircleShape).background(style.color.copy(alpha = 0.5f)))
                }
                Spacer(Modifier.width(Space.md))
                Column(Modifier.weight(1f).padding(bottom = Space.xl, top = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(leg.title, style = MaterialTheme.typography.titleSmall)
                    Text(
                        "${ceil(leg.seconds / 60).toInt()} min • ${leg.detail}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ReferencePhotoStrip(leg.photoKeys, Modifier.padding(top = Space.sm))
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(40.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondary), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Flag, null, tint = MaterialTheme.colorScheme.onSecondary, modifier = Modifier.size(18.dp))
                }
            }
            Spacer(Modifier.width(Space.md))
            Text("Arrive at $campusName", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        }
    }
}

fun RouteOption.mapPaths(): List<MapPath> = legs.map { MapPath(it.points, colorFor(it.mode), dashed = it.schematic) }

fun RouteOption.mapPins(campusName: String): List<MapPin> = buildList {
    legs.firstOrNull()?.points?.firstOrNull()?.let { add(MapPin(it, PinKind.ORIGIN, "Start")) }
    legs.zipWithNext().forEach { (a, b) ->
        val at = b.points.firstOrNull() ?: a.points.lastOrNull()
        if (at != null) add(MapPin(at, PinKind.STOP, b.title.substringBefore(":"), colorFor(if (b.mode == com.onthego.qc.data.commute.TravelMode.WALK) a.mode else b.mode)))
    }
    val roadModes = setOf(com.onthego.qc.data.commute.TravelMode.JEEPNEY, com.onthego.qc.data.commute.TravelMode.MODERN_PUV, com.onthego.qc.data.commute.TravelMode.UV_EXPRESS)
    legs.filter { it.mode in roadModes }.forEach { leg ->
        leg.points.firstOrNull()?.let { add(MapPin(it, PinKind.STOP, "Approximate boarding zone (100 m radius)", colorFor(leg.mode), 100.0)) }
        leg.points.lastOrNull()?.let { add(MapPin(it, PinKind.STOP, "Approximate alighting zone (100 m radius)", colorFor(leg.mode), 100.0)) }
    }
    legs.lastOrNull()?.points?.lastOrNull()?.let { add(MapPin(it, PinKind.DESTINATION, campusName)) }
}

private fun colorFor(mode: com.onthego.qc.data.commute.TravelMode) = when (mode) {
    com.onthego.qc.data.commute.TravelMode.WALK -> com.onthego.qc.core.theme.ModeColors.Walk
    com.onthego.qc.data.commute.TravelMode.RAIL -> com.onthego.qc.core.theme.ModeColors.Rail
    com.onthego.qc.data.commute.TravelMode.JEEPNEY, com.onthego.qc.data.commute.TravelMode.MODERN_PUV, com.onthego.qc.data.commute.TravelMode.UV_EXPRESS,
    com.onthego.qc.data.commute.TravelMode.BUS -> com.onthego.qc.core.theme.ModeColors.Bus
}
