package com.onthego.qc.presentation.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.ListAlt
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.onthego.qc.core.designsystem.Banner
import com.onthego.qc.core.designsystem.OtgCard
import com.onthego.qc.core.designsystem.Pill
import com.onthego.qc.core.designsystem.PrimaryButton
import com.onthego.qc.core.designsystem.SectionHeader
import com.onthego.qc.core.designsystem.Tone
import com.onthego.qc.core.theme.Space
import com.onthego.qc.data.commute.BusLookup
import com.onthego.qc.data.commute.fareLabel
import com.onthego.qc.domain.model.RailLine
import com.onthego.qc.domain.model.RailNetwork
import com.onthego.qc.domain.model.RoutingNetwork
import com.onthego.qc.presentation.commute.CommuteViewModel

@Composable
fun LabsTopBar(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = Space.xs, vertical = Space.sm), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        Text(title, style = MaterialTheme.typography.titleLarge)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

/** Reference tools and pilots from earlier phases. Not part of the main commute flow. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LabsScreen(vm: CommuteViewModel, onBack: () -> Unit, onOpenDirectory: () -> Unit) {
    val context = LocalContext.current
    val origin = vm.originPoint?.let { "${it.latitude}, ${it.longitude}" }
    val destination = vm.campus?.title
    val busLookup = remember(context) { BusLookup(context.applicationContext) }
    var network by remember(context) {
        mutableStateOf(runCatching { context.assets.open("routing_network.tsv").bufferedReader().use { RailNetwork.expand(RoutingNetwork.parse(it.readText())) } }.getOrNull())
    }
    val railReference = remember(context) { runCatching { context.assets.open("rail_reference.tsv").bufferedReader().use { RoutingNetwork.parse(it.readText()) } }.getOrNull() }
    var railLine by remember { mutableStateOf(RailLine.MRT3) }
    var railFrom by remember { mutableIntStateOf(0) }
    var railTo by remember { mutableIntStateOf(2) }
    var demo by remember { mutableStateOf(false) }
    var multimodalDemo by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var importStatus by remember { mutableStateOf("") }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                val content = context.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
                require(content.length <= 2_000_000)
                require(!content.contains("example.invalid"))
                RailNetwork.expand(RoutingNetwork.parse(content))
            }.onSuccess { network = it; searched = false; importStatus = "Imported for this session. A reviewer must validate all links." }
                .onFailure { importStatus = "Invalid network file. The previous network was kept." }
        }
    }
    val demoNetwork = remember(multimodalDemo) {
        RoutingNetwork.parse(context.assets.open(if (multimodalDemo) "multimodal_demo.tsv" else "demo_network.tsv").bufferedReader().use { it.readText() })
    }
    val journeys = remember(origin, destination, vm.ranking, network, demo, demoNetwork) {
        if (demo) demoNetwork.plan("14.630000, 121.040000", destination ?: "CIIT Interweave", vm.ranking)
        else network?.plan(origin, destination, vm.ranking).orEmpty()
    }

    Column(Modifier.fillMaxSize()) {
        LabsTopBar("Transit data & labs", onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Space.page, vertical = Space.lg).widthIn(max = 760.dp),
            verticalArrangement = Arrangement.spacedBy(Space.lg),
        ) {
            Banner("These tools use reference data and pilots under review. They're for checking data, not for planning a trip.", tone = Tone.Warning)

            OtgCard(Modifier.fillMaxWidth(), onClick = onOpenDirectory) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                    Icon(Icons.Default.ListAlt, null, tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f)) {
                        Text("Transport directory", style = MaterialTheme.typography.titleSmall)
                        Text("Rail, jeepney, UV Express and bus references with sources", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                }
            }

            OtgCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(Space.md)) {
                    SectionHeader("Rail fare calculator", subtitle = "Published regular single-journey fares")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                        RailLine.entries.forEach { line ->
                            FilterChip(selected = railLine == line, onClick = { railLine = line; railFrom = 0; railTo = 1 }, label = { Text(line.label) })
                        }
                    }
                    Text("From", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                        railLine.stations.forEachIndexed { i, name -> FilterChip(selected = railFrom == i, onClick = { railFrom = i }, label = { Text(name) }) }
                    }
                    Text("To", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                        railLine.stations.forEachIndexed { i, name -> FilterChip(selected = railTo == i, onClick = { railTo = i }, label = { Text(name) }) }
                    }
                    val fare = railLine.fare(railFrom, railTo)
                    if (fare == null) Text("Choose two different stations.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else {
                        Text(fareLabel(fare), style = MaterialTheme.typography.headlineSmall)
                        Text(railLine.stops(railFrom, railTo).joinToString(" → "), style = MaterialTheme.typography.bodyMedium)
                        Text("MRT-3 and LRT-2 have discount programs. Cubao transfers need a separate ticket and a walk between stations.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            BusReferencePanel()
            key(origin, destination) { BusGeographyPanel(origin, destination, busLookup) }

            OtgCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                    SectionHeader("Reviewed network", subtitle = "Offline graph used once links are validated")
                    val n = network
                    if (n == null) Text("Routing dataset could not be loaded.")
                    else {
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                            Pill("${n.nodes.size} points")
                            Pill("${n.edges.count { it.verified && it.available }} eligible links")
                            Pill("${railReference?.nodes?.size ?: 0} station refs")
                        }
                    }
                    val nearby = railReference?.nearby(origin).orEmpty().take(3)
                    if (nearby.isNotEmpty()) {
                        Text("Nearest station reference points (straight line)", style = MaterialTheme.typography.labelLarge)
                        nearby.forEach { (node, metres) -> Text("${node.label} • about ${metres.toInt()} m", style = MaterialTheme.typography.bodySmall) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Simulation mode (synthetic data)", Modifier.weight(1f))
                        Switch(checked = demo, onCheckedChange = { demo = it; searched = false })
                    }
                    if (demo) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Multimodal transfer test", Modifier.weight(1f))
                        Switch(checked = multimodalDemo, onCheckedChange = { multimodalDemo = it; searched = false })
                    }
                    OutlinedButton(onClick = { importer.launch(arrayOf("text/*", "application/octet-stream")) }) {
                        Icon(Icons.Default.FileUpload, null); Text("  Import reviewed network TSV")
                    }
                    if (importStatus.isNotEmpty()) Text(importStatus, style = MaterialTheme.typography.bodySmall)
                    PrimaryButton(if (demo) "Run simulation" else "Search reviewed network", onClick = { searched = true }, enabled = demo || (origin != null && destination != null))
                    if (searched && journeys.isEmpty()) {
                        Text("No verified connected route is available yet. This doesn't mean no public transport exists.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (searched) journeys.forEach { journey ->
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text(if (demo) "SIMULATION — NOT DIRECTIONS" else "Imported network estimate", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                        Text("${journey.minutes} min • ${journey.transfers} transfers • ${journey.legs.sumOf { it.metres }} m", style = MaterialTheme.typography.titleSmall)
                        journey.legs.forEach { Text("${it.mode}: ${it.service} — ${it.from} to ${it.to}", style = MaterialTheme.typography.bodySmall) }
                        Text(journey.fareCentavos?.let { fareLabel(it.toInt()) } ?: "Fare unavailable", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
