package com.onthego.qc.presentation.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.onthego.qc.core.designsystem.MapPin
import com.onthego.qc.core.designsystem.OtgMap
import com.onthego.qc.core.designsystem.PinKind
import com.onthego.qc.core.designsystem.PrimaryButton
import com.onthego.qc.core.theme.Space
import com.onthego.qc.data.campus.Campus
import com.onthego.qc.data.location.LOCATION_PERMISSIONS
import com.onthego.qc.presentation.commute.CampusState
import com.onthego.qc.presentation.commute.CommuteViewModel
import com.onthego.qc.presentation.commute.LocationState

@Composable
fun HomeScreen(vm: CommuteViewModel, wide: Boolean, onFindRoutes: () -> Unit, modifier: Modifier = Modifier) {
    val pins = buildList {
        vm.originPoint?.let { add(MapPin(it, PinKind.USER, "You are here")) }
        vm.campusPoint?.let { add(MapPin(it, PinKind.DESTINATION, vm.campus?.title)) }
    }
    if (wide) {
        Row(modifier.fillMaxSize()) {
            Surface(Modifier.width(420.dp).fillMaxHeight(), color = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                Column(
                    Modifier.verticalScroll(rememberScrollState()).statusBarsPadding().padding(Space.xxl),
                    verticalArrangement = Arrangement.spacedBy(Space.xl),
                ) {
                    Brand()
                    PlannerPanel(vm, onFindRoutes)
                }
            }
            Box(Modifier.weight(1f).fillMaxHeight()) {
                OtgMap(emptyList(), pins, Modifier.fillMaxSize())
                RecenterButton(vm, Modifier.align(Alignment.BottomEnd).padding(Space.xl))
            }
        }
    } else {
        Box(modifier.fillMaxSize()) {
            OtgMap(emptyList(), pins, Modifier.fillMaxSize(), fitPaddingDp = 72)
            Surface(
                Modifier.statusBarsPadding().padding(Space.lg).align(Alignment.TopStart),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 6.dp,
            ) {
                Row(Modifier.padding(horizontal = Space.lg, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    LogoMark(22.dp)
                    Spacer(Modifier.width(Space.sm))
                    Text("OnTheGo", style = MaterialTheme.typography.titleMedium)
                }
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                RecenterButton(vm, Modifier.align(Alignment.End).padding(end = Space.lg, bottom = Space.md))
                Surface(
                    Modifier.fillMaxWidth().widthIn(max = 640.dp).shadow(16.dp, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)),
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = MaterialTheme.colorScheme.surface,
                ) {
                    Column(Modifier.padding(start = Space.page, end = Space.page, top = Space.sm, bottom = Space.xl)) {
                        Box(Modifier.align(Alignment.CenterHorizontally).padding(bottom = Space.md).size(width = 36.dp, height = 4.dp).clip(CircleShape).background(MaterialTheme.colorScheme.outlineVariant))
                        PlannerPanel(vm, onFindRoutes)
                    }
                }
            }
        }
    }
}

@Composable
private fun Brand() {
    Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LogoMark(30.dp)
            Spacer(Modifier.width(Space.md))
            Text("OnTheGo", style = MaterialTheme.typography.headlineSmall)
        }
        Text("Commute options to CIIT, compared.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun LogoMark(size: androidx.compose.ui.unit.Dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
        Icon(Icons.Default.Directions, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(size * 0.62f))
    }
}

@Composable
private fun PlannerPanel(vm: CommuteViewModel, onFindRoutes: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.lg)) {
        Text("Where to?", style = MaterialTheme.typography.titleLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(Space.md)) {
            Campus.entries.forEach { campus ->
                CampusTile(
                    campus = campus,
                    selected = vm.campus == campus,
                    state = if (vm.campus == campus) vm.campusState else CampusState.None,
                    onClick = { vm.selectCampus(campus) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        LocationRow(vm)
        PrimaryButton(
            text = "Find routes",
            onClick = { vm.findRoutes(); onFindRoutes() },
            enabled = vm.canSearch,
            icon = Icons.Default.Directions,
        )
    }
}

@Composable
private fun CampusTile(campus: Campus, selected: Boolean, state: CampusState, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 104.dp).semantics { this.selected = selected },
        shape = MaterialTheme.shapes.large,
        color = if (selected) cs.primaryContainer else cs.surface,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) cs.primary else cs.outlineVariant),
    ) {
        Column(Modifier.padding(Space.md), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(if (selected) cs.primary else cs.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.School, null, tint = if (selected) cs.onPrimary else cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.weight(1f))
                when (state) {
                    CampusState.Resolving -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    CampusState.Failed -> Icon(Icons.Default.WarningAmber, "Location not found", tint = cs.error, modifier = Modifier.size(18.dp))
                    else -> Unit
                }
            }
            Text(campus.shortName, style = MaterialTheme.typography.titleSmall, color = if (selected) cs.onPrimaryContainer else cs.onSurface)
            Text(
                if (state == CampusState.Failed) "Couldn't place on map. Tap to retry." else campus.address,
                style = MaterialTheme.typography.bodySmall,
                color = if (state == CampusState.Failed) cs.error else cs.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun LocationRow(vm: CommuteViewModel) {
    val context = LocalContext.current
    var askedOnce by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        askedOnce = true
        vm.onPermissionResult(result.values.any { it })
    }
    val cs = MaterialTheme.colorScheme
    val state = vm.location
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(cs.surfaceVariant).padding(horizontal = Space.md, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.md),
    ) {
        when (state) {
            LocationState.Locating -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            is LocationState.Ready -> Icon(Icons.Default.MyLocation, null, tint = cs.primary, modifier = Modifier.size(20.dp))
            else -> Icon(Icons.Default.LocationOff, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                when (state) {
                    LocationState.NeedsPermission -> "Location access needed"
                    LocationState.Locating -> "Finding your location…"
                    is LocationState.Ready -> "From your current location"
                    is LocationState.Problem -> "Location unavailable"
                },
                style = MaterialTheme.typography.titleSmall,
            )
            val detail = when (state) {
                LocationState.NeedsPermission -> if (askedOnce) "Permission was denied. You can allow it in Settings." else "Used to find routes from where you are."
                LocationState.Locating -> null
                is LocationState.Ready -> state.accuracyMetres?.let { "Accurate to about $it m" } ?: "Accuracy unknown"
                is LocationState.Problem -> state.message
            }
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
        when (state) {
            LocationState.NeedsPermission -> FilledTonalButton(onClick = {
                if (askedOnce) {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                } else launcher.launch(LOCATION_PERMISSIONS)
            }) { Text(if (askedOnce) "Settings" else "Allow") }
            is LocationState.Ready, is LocationState.Problem -> IconButton(onClick = vm::locate) { Icon(Icons.Default.Refresh, "Update location") }
            LocationState.Locating -> Unit
        }
    }
}

@Composable
private fun RecenterButton(vm: CommuteViewModel, modifier: Modifier = Modifier) {
    SmallFloatingActionButton(
        onClick = vm::locate,
        modifier = modifier.semantics { role = Role.Button },
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.primary,
    ) {
        Icon(Icons.Default.MyLocation, contentDescription = "Locate me")
    }
}
