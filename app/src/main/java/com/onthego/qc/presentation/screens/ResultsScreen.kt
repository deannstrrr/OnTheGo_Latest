package com.onthego.qc.presentation.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.SettingsSuggest
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.onthego.qc.core.designsystem.ChoiceChips
import com.onthego.qc.core.designsystem.EmptyState
import com.onthego.qc.core.designsystem.ModeIcon
import com.onthego.qc.core.designsystem.OtgCard
import com.onthego.qc.core.designsystem.RouteCardSkeleton
import com.onthego.qc.core.designsystem.SectionHeader
import com.onthego.qc.core.designsystem.SegmentedControl
import com.onthego.qc.core.designsystem.SkeletonBlock
import com.onthego.qc.core.designsystem.Tone
import com.onthego.qc.core.designsystem.style
import com.onthego.qc.core.theme.Space
import com.onthego.qc.data.commute.RouteOption
import com.onthego.qc.data.commute.TravelMode
import com.onthego.qc.data.commute.fareLabel
import com.onthego.qc.data.remote.RoutingProblem
import com.onthego.qc.domain.model.Ranking
import com.onthego.qc.presentation.commute.CommuteViewModel
import com.onthego.qc.presentation.commute.ModeResult
import com.onthego.qc.presentation.commute.SearchState
import com.onthego.qc.presentation.commute.userMessage

val WalkingLimits = listOf("1000" to "1 km", "2000" to "2 km", "4000" to "4 km", "unlimited" to "Any")
val RankingOptions = listOf(Ranking.FASTEST to "Fastest", Ranking.CHEAPEST to "Cheapest", Ranking.LEAST_WALKING to "Least walking")

@Composable
fun ResultsScreen(
    vm: CommuteViewModel,
    wide: Boolean,
    onBack: () -> Unit,
    onOpenRoute: (RouteOption) -> Unit,
    onStartNavigation: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val search = vm.search
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).navigationBarsPadding()) {
        ResultsTopBar(search, onBack)
        if (search == null) {
            EmptyState(Icons.Default.SearchOff, "No search yet", "Pick a campus on the map and tap Find routes.", actionLabel = "Back to map", onAction = onBack)
            return@Column
        }
        if (search.running) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
        val blocking = search.blockingProblem
        if (blocking != null) {
            BlockingProblem(blocking, onRetry = vm::findRoutes)
            return@Column
        }
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                ResultsList(vm, search, Modifier.widthIn(max = 520.dp).weight(1f).fillMaxHeight(), onOpenRoute = { vm.selectedId = it.id })
                val shown = vm.selected ?: vm.options.firstOrNull()
                Box(Modifier.weight(1.2f).fillMaxHeight().padding(Space.lg)) {
                    if (shown != null) {
                        OtgCard(Modifier.fillMaxSize(), contentPadding = PaddingValues(0.dp)) {
                            RouteDetailContent(vm, shown, onStartNavigation, showBack = false, onBack = {})
                        }
                    } else if (search.running) {
                        RouteCardSkeleton()
                    }
                }
            }
        } else {
            ResultsList(vm, search, Modifier.fillMaxSize(), onOpenRoute)
        }
    }
}

@Composable
private fun ResultsTopBar(search: SearchState?, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).statusBarsPadding().padding(horizontal = Space.xs, vertical = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        Column(Modifier.weight(1f)) {
            Text(search?.campus?.let { "To ${it.title}" } ?: "Routes", style = MaterialTheme.typography.titleMedium)
            Text("From your location • estimates, not live", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun ResultsList(vm: CommuteViewModel, search: SearchState, modifier: Modifier, onOpenRoute: (RouteOption) -> Unit) {
    val options = vm.options
    val eligible = options.filter { it.withinLimit && !it.transitAlternative }
    val alternatives = options.filter { it.transitAlternative }
    val over = options.filterNot { it.withinLimit }
    LazyColumn(
        modifier,
        contentPadding = PaddingValues(horizontal = Space.lg, vertical = Space.lg),
        verticalArrangement = Arrangement.spacedBy(Space.md),
    ) {
        item(key = "prefs") {
            Column(verticalArrangement = Arrangement.spacedBy(Space.md)) {
                SegmentedControl(RankingOptions, vm.ranking, vm::updateRanking)
                Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    Text("Max walk", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(Space.md))
                    ChoiceChips(WalkingLimits, vm.walkingLimit, vm::updateWalkingLimit)
                }
            }
        }
        item(key = "compare") { ComparisonCard(search, options) }
        if (eligible.isNotEmpty()) item(key = "h-routes") { SectionHeader("Suggested routes", Modifier.padding(top = Space.sm)) }
        items(eligible, key = { it.id }) { option ->
            RouteCard(option, onClick = { onOpenRoute(option) }, modifier = Modifier.animateItem(), selected = vm.selectedId == option.id)
        }
        if (search.running && eligible.size < 2) {
            items(2 - eligible.size, key = { "skeleton-$it" }) { RouteCardSkeleton() }
        }
        if (alternatives.isNotEmpty()) {
            item(key = "h-alternatives") {
                SectionHeader("Public vehicle alternatives", Modifier.padding(top = Space.sm), subtitle = "One ride with less walking and a longer travel time")
            }
            items(alternatives, key = { it.id }) { option ->
                RouteCard(option, onClick = { onOpenRoute(option) }, modifier = Modifier.animateItem(), selected = vm.selectedId == option.id)
            }
        }
        if (!search.running && eligible.isEmpty() && alternatives.isEmpty()) {
            item(key = "empty") {
                EmptyState(
                    Icons.Default.SearchOff,
                    if (over.isEmpty()) "No routes found" else "Nothing within your walking limit",
                    if (over.isEmpty()) "We couldn't build an estimate for this trip. Try again from a different spot."
                    else "Raise the maximum walk above to see these options as suggestions.",
                )
            }
        }
        if (over.isNotEmpty()) {
            item(key = "h-over") { SectionHeader("Over your walking limit", Modifier.padding(top = Space.sm), subtitle = "Shown for reference") }
            items(over, key = { it.id }) { option -> RouteCard(option, onClick = { onOpenRoute(option) }, modifier = Modifier.animateItem(), selected = vm.selectedId == option.id) }
        }
        item(key = "foot") {
            Text(
                "Times are estimates from walking paths plus typical waits. They don't include live traffic, train delays or bus arrivals.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Space.sm, bottom = Space.xxl),
            )
        }
    }
}

/** Side-by-side view of every mode: time bar, fare, and why a mode is missing. */
@Composable
private fun ComparisonCard(search: SearchState, options: List<RouteOption>) {
    val byMode = options.groupBy { it.mode }.mapValues { (_, ranked) -> ranked.first() }
    val longest = options.maxOfOrNull { it.minutes }?.coerceAtLeast(1) ?: 1
    OtgCard(Modifier.fillMaxWidth().animateContentSize()) {
        Column(verticalArrangement = Arrangement.spacedBy(Space.lg)) {
            SectionHeader("Compare ways to get there")
            TravelMode.entries.forEach { mode ->
                ComparisonRow(mode, search.of(mode), byMode[mode], longest)
            }
        }
    }
}

@Composable
private fun ComparisonRow(mode: TravelMode, result: ModeResult<*>, option: RouteOption?, longest: Int) {
    val style = mode.style()
    val fraction by animateFloatAsState(if (option != null) option.minutes / longest.toFloat() else 0f, label = "bar")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        ModeIcon(mode, size = 36.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(option?.title ?: when (mode) { TravelMode.WALK -> "Walk"; TravelMode.RAIL -> "Train"; TravelMode.BUS -> "Q City Bus"; else -> mode.label }, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (option != null) Text("${option.minutes} min • ${fareLabel(option.fareCentavos)}", style = MaterialTheme.typography.labelLarge)
            }
            when {
                option != null -> Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)) {
                    Box(Modifier.fillMaxWidth(fraction.coerceIn(0.05f, 1f)).height(8.dp).clip(CircleShape).background(style.color))
                }
                result is ModeResult.Loading -> SkeletonBlock(Modifier.fillMaxWidth().height(8.dp))
                result is ModeResult.Unavailable -> Text(result.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> Text("No practical reviewed route for this trip.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun BlockingProblem(problem: RoutingProblem, onRetry: () -> Unit) {
    val (icon, title, tone) = when (problem) {
        RoutingProblem.Offline -> Triple(Icons.Default.CloudOff, "You're offline", Tone.Neutral)
        is RoutingProblem.RateLimited -> Triple(Icons.Default.HourglassTop, "Taking a short break", Tone.Warning)
        is RoutingProblem.ServiceBusy -> Triple(Icons.Default.HourglassTop, "OnTheGo is busy", Tone.Warning)
        RoutingProblem.NotConfigured -> Triple(Icons.Default.SettingsSuggest, "Route search unavailable", Tone.Error)
        else -> Triple(Icons.Default.CloudOff, "Something went wrong", Tone.Error)
    }
    EmptyState(
        icon, title, problem.userMessage(),
        tone = tone,
        actionLabel = if (problem is RoutingProblem.NotConfigured) null else "Try again",
        onAction = onRetry,
    )
}
