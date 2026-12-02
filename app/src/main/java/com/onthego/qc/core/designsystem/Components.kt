package com.onthego.qc.core.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Train
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.onthego.qc.core.theme.Amber100
import com.onthego.qc.core.theme.Amber600
import com.onthego.qc.core.theme.LocalDarkTheme
import com.onthego.qc.core.theme.ModeColors
import com.onthego.qc.core.theme.Space
import com.onthego.qc.data.commute.TravelMode

// ---------- Transport mode styling ----------

data class ModeStyle(val icon: ImageVector, val color: Color, val container: Color, val label: String)

@Composable
fun TravelMode.style(): ModeStyle {
    val dark = LocalDarkTheme.current
    return when (this) {
        TravelMode.WALK -> ModeStyle(Icons.AutoMirrored.Filled.DirectionsWalk, ModeColors.Walk, if (dark) ModeColors.Walk.copy(alpha = 0.22f) else ModeColors.WalkContainer, "Walk")
        TravelMode.RAIL -> ModeStyle(Icons.Default.Train, ModeColors.Rail, if (dark) ModeColors.Rail.copy(alpha = 0.28f) else ModeColors.RailContainer, "Train")
        TravelMode.JEEPNEY, TravelMode.MODERN_PUV, TravelMode.UV_EXPRESS -> ModeStyle(Icons.Default.DirectionsBus, ModeColors.Bus, ModeColors.Bus.copy(alpha = 0.22f), label)
        TravelMode.BUS -> ModeStyle(Icons.Default.DirectionsBus, ModeColors.Bus, if (dark) ModeColors.Bus.copy(alpha = 0.25f) else ModeColors.BusContainer, "Bus")
    }
}

@Composable
fun ModeIcon(mode: TravelMode, modifier: Modifier = Modifier, size: Dp = 36.dp) {
    val s = mode.style()
    Box(
        modifier.size(size).clip(RoundedCornerShape(size * 0.32f)).background(s.container),
        contentAlignment = Alignment.Center,
    ) {
        Icon(s.icon, contentDescription = s.label, tint = s.color, modifier = Modifier.size(size * 0.58f))
    }
}

/** Walk › Train › Walk */
@Composable
fun ModeChain(modes: List<TravelMode>, modifier: Modifier = Modifier, size: Dp = 30.dp) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        modes.forEachIndexed { i, mode ->
            if (i > 0) Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(16.dp))
            ModeIcon(mode, size = size)
        }
    }
}

/** Proportional bar of legs by duration, coloured per mode. */
@Composable
fun LegBar(segments: List<Pair<TravelMode, Double>>, modifier: Modifier = Modifier, height: Dp = 6.dp) {
    val total = segments.sumOf { it.second }.takeIf { it > 0 } ?: return
    Row(modifier.fillMaxWidth().height(height).clip(CircleShape), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        segments.forEach { (mode, seconds) ->
            Box(Modifier.weight((seconds / total).toFloat().coerceAtLeast(0.04f)).height(height).background(mode.style().color))
        }
    }
}

// ---------- Surfaces ----------

@Composable
fun OtgCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    highlighted: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(Space.lg),
    content: @Composable () -> Unit,
) {
    val border = if (highlighted) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    val base = modifier.clip(MaterialTheme.shapes.large)
    Surface(
        modifier = if (onClick != null) base.clickable(role = Role.Button, onClick = onClick) else base,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = border,
    ) {
        Box(Modifier.padding(contentPadding)) { content() }
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, subtitle: String? = null, action: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        action?.invoke()
    }
}

enum class Tone { Neutral, Info, Success, Warning, Error }

@Composable
private fun Tone.colors(): Pair<Color, Color> {
    val cs = MaterialTheme.colorScheme
    val dark = LocalDarkTheme.current
    return when (this) {
        Tone.Neutral -> cs.surfaceVariant to cs.onSurfaceVariant
        Tone.Info -> cs.primaryContainer to cs.onPrimaryContainer
        Tone.Success -> (if (dark) ModeColors.Walk.copy(alpha = 0.2f) else ModeColors.WalkContainer) to (if (dark) cs.tertiary else ModeColors.Walk)
        Tone.Warning -> (if (dark) Amber600.copy(alpha = 0.25f) else Amber100) to (if (dark) Amber100 else Amber600)
        Tone.Error -> cs.errorContainer to cs.onErrorContainer
    }
}

@Composable
fun Pill(text: String, modifier: Modifier = Modifier, tone: Tone = Tone.Neutral, icon: ImageVector? = null) {
    val (bg, fg) = tone.colors()
    Row(
        modifier.clip(CircleShape).background(bg).padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = fg, modifier = Modifier.size(12.dp))
        Text(text, style = MaterialTheme.typography.labelSmall, color = fg, maxLines = 1)
    }
}

/** Inline status message with optional action. */
@Composable
fun Banner(
    message: String,
    modifier: Modifier = Modifier,
    tone: Tone = Tone.Info,
    title: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val (bg, fg) = tone.colors()
    val icon = when (tone) {
        Tone.Error -> Icons.Default.ErrorOutline
        Tone.Warning -> Icons.Default.WarningAmber
        Tone.Success -> Icons.Default.CheckCircle
        else -> Icons.Default.Info
    }
    Row(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(bg).padding(Space.md),
        horizontalArrangement = Arrangement.spacedBy(Space.md),
    ) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(20.dp).padding(top = 1.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (title != null) Text(title, style = MaterialTheme.typography.titleSmall, color = fg)
            Text(message, style = MaterialTheme.typography.bodySmall, color = fg)
            if (actionLabel != null && onAction != null) {
                TextButton(onClick = onAction, contentPadding = PaddingValues(0.dp), modifier = Modifier.heightIn(min = 32.dp)) {
                    Text(actionLabel, color = fg, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    tone: Tone = Tone.Neutral,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val (bg, fg) = tone.colors()
    Column(modifier.fillMaxWidth().padding(vertical = Space.xxxl, horizontal = Space.xxl), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = fg, modifier = Modifier.size(30.dp))
        }
        Spacer(Modifier.height(Space.lg))
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(Space.xs))
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(Space.lg))
            OutlinedButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

// ---------- Inputs ----------

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: ImageVector? = null,
) {
    Button(
        onClick = onClick,
        enabled = enabled && !loading,
        modifier = modifier.fillMaxWidth().height(54.dp),
        shape = MaterialTheme.shapes.medium,
        colors = ButtonDefaults.buttonColors(),
    ) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
            Spacer(Modifier.width(Space.sm))
        } else if (icon != null) {
            Icon(icon, null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(Space.sm))
        }
        Text(text, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null) {
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = modifier.height(54.dp), shape = MaterialTheme.shapes.medium) {
        if (icon != null) {
            Icon(icon, null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(Space.sm))
        }
        Text(text, style = MaterialTheme.typography.titleSmall)
    }
}

/** Compact segmented control (no experimental APIs). */
@Composable
fun <T> SegmentedControl(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceVariant).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            val bg by animateColorAsState(if (isSelected) MaterialTheme.colorScheme.surface else Color.Transparent, label = "seg")
            Box(
                Modifier.weight(1f).heightIn(min = 40.dp).clip(RoundedCornerShape(13.dp)).background(bg)
                    .semantics { this.selected = isSelected }
                    .clickable(role = Role.Tab) { onSelect(value) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun <T> ChoiceChips(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            Surface(
                onClick = { onSelect(value) },
                shape = CircleShape,
                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                contentColor = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                border = if (isSelected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.semantics { this.selected = isSelected },
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
            }
        }
    }
}

// ---------- Data display ----------

@Composable
fun RowScope.Stat(label: String, value: String, modifier: Modifier = Modifier, valueColor: Color = MaterialTheme.colorScheme.onSurface) {
    Column(modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = "$label $value" }) {
        Text(value, style = MaterialTheme.typography.titleLarge, color = valueColor, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ---------- Loading ----------

@Composable
fun shimmerAlpha(): Float {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val alpha by transition.animateFloat(0.45f, 1f, infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "alpha")
    return alpha
}

@Composable
fun SkeletonBlock(modifier: Modifier = Modifier, alpha: Float = shimmerAlpha()) {
    Box(modifier.alpha(alpha).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant))
}

@Composable
fun RouteCardSkeleton(modifier: Modifier = Modifier) {
    val alpha = shimmerAlpha()
    OtgCard(modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(Space.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SkeletonBlock(Modifier.size(30.dp), alpha)
                Spacer(Modifier.width(Space.sm))
                SkeletonBlock(Modifier.size(30.dp), alpha)
                Spacer(Modifier.weight(1f))
                SkeletonBlock(Modifier.width(64.dp).height(26.dp), alpha)
            }
            SkeletonBlock(Modifier.fillMaxWidth(0.6f).height(14.dp), alpha)
            SkeletonBlock(Modifier.fillMaxWidth().height(6.dp), alpha)
        }
    }
}
