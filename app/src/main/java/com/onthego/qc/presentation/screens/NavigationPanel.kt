package com.onthego.qc.presentation.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GpsNotFixed
import androidx.compose.material.icons.filled.GpsOff
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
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
import com.onthego.qc.data.commute.NavigationLeg
import com.onthego.qc.data.commute.distanceLabel
import com.onthego.qc.data.commute.outsideWalkingPath
import org.osmdroid.util.GeoPoint
import kotlin.math.ceil

private enum class GpsStatus { Waiting, Cached, Live, NoPermission, ProvidersOff, Unavailable, Expired }

/** Leg-by-leg guidance with foreground GPS and walking path recovery. */
@Composable
fun NavigationScreen(legs: List<NavigationLeg>, destination: String, rerouteWalking: suspend (NavigationLeg, GeoPoint) -> NavigationLeg?, onEnd: () -> Unit) {
    val context = LocalContextCompat()
    var index by remember(legs) { mutableIntStateOf(0) }
    var fix by remember(legs) { mutableStateOf<Location?>(null) }
    var status by remember { mutableStateOf(GpsStatus.Waiting) }
    var retry by remember { mutableIntStateOf(0) }
    val plannedLeg = legs.getOrNull(index)
    var replacement by remember(legs, index) { mutableStateOf<NavigationLeg?>(null) }
    var rerouteStatus by remember(legs, index) { mutableStateOf<String?>(null) }
    var lastAttempt by remember(legs, index) { mutableStateOf<Long?>(null) }
    var deviation by remember(legs, index) { mutableStateOf<GeoPoint?>(null) }
    var offPathFixes by remember(legs, index) { mutableIntStateOf(0) }
    val leg = replacement ?: plannedLeg
    val guidedLegs = if (replacement == null) legs else legs.mapIndexed { i, original ->
        if (i == index) leg ?: original else original
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { retry++ }

    DisposableEffect(legs, index, retry) {
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        fun age(location: Location): Long = (android.os.SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000L
        fun accept(location: Location, cached: Boolean) {
            if (age(location) !in 0..30_000L) return
            val old = fix
            if (old != null && age(old) < 10_000L && old.hasAccuracy() && location.hasAccuracy() && location.accuracy > old.accuracy * 2) return
            fix = location
            status = if (cached) GpsStatus.Cached else GpsStatus.Live
        }
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) { accept(location, false) }
            override fun onProviderEnabled(provider: String) { retry++ }
            override fun onProviderDisabled(provider: String) { retry++ }
            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        }
        val fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        fix = null
        if (leg != null && (fine || coarse)) {
            val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .filter { (it != LocationManager.GPS_PROVIDER || fine) && runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
            status = if (providers.isEmpty()) GpsStatus.ProvidersOff else GpsStatus.Waiting
            var registered = 0
            for (provider in providers) {
                runCatching { manager.getLastKnownLocation(provider) }.getOrNull()?.let { accept(it, true) }
                if (runCatching { manager.requestLocationUpdates(provider, 3000L, 0f, listener, Looper.getMainLooper()) }.isSuccess) registered++
            }
            if (providers.isNotEmpty() && registered == 0) status = GpsStatus.Unavailable
        } else if (leg != null) status = GpsStatus.NoPermission
        onDispose { runCatching { manager.removeUpdates(listener) } }
    }
    LaunchedEffect(fix) {
        val current = fix ?: return@LaunchedEffect
        kotlinx.coroutines.delay(30_000L)
        if (fix === current) { fix = null; status = GpsStatus.Expired }
    }

    LaunchedEffect(legs, index, deviation) {
        val start = deviation ?: return@LaunchedEffect
        val current = leg ?: return@LaunchedEffect
        lastAttempt = android.os.SystemClock.elapsedRealtime()
        rerouteStatus = "Updating walking path…"
        val updated = rerouteWalking(current, start)
        if (updated != null) replacement = updated
        rerouteStatus = if (updated == null) "Couldn't update the walking path. Follow the map or try again from a safe location." else "Walking path updated"
        deviation = null
    }

    LaunchedEffect(fix, leg) {
        val current = fix ?: return@LaunchedEffect
        if (leg?.walking != true || status != GpsStatus.Live || !current.hasAccuracy() || current.accuracy > 30) return@LaunchedEffect
        if (deviation != null || lastAttempt?.let { android.os.SystemClock.elapsedRealtime() - it < 60_000 } == true) return@LaunchedEffect
        val point = GeoPoint(current.latitude, current.longitude)
        if (outsideWalkingPath(point, leg.points, current.accuracy.toDouble())) {
            offPathFixes++
            if (offPathFixes >= 3) {
                offPathFixes = 0
                deviation = point
            }
        } else offPathFixes = 0
    }

    if (leg == null) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(Space.page), verticalArrangement = Arrangement.Center) {
            EmptyState(Icons.Default.Flag, "You've arrived", "Trip to $destination complete.", tone = Tone.Success, actionLabel = "Done", onAction = onEnd)
        }
        return
    }

    val location = fix
    val userPoint = location?.let { GeoPoint(it.latitude, it.longitude) }
    val paths = guidedLegs.mapIndexed { i, l ->
        val base = if (l.walking) ModeColors.Walk else ModeColors.Rail
        MapPath(l.points, if (i == index) base else base.copy(alpha = 0.35f), dashed = !l.walking)
    }
    val pins = buildList {
        leg.points.lastOrNull()?.let { add(MapPin(it, if (index == legs.lastIndex) PinKind.DESTINATION else PinKind.STOP, "Step end", if (leg.walking) ModeColors.Walk else ModeColors.Rail)) }
        userPoint?.let { add(MapPin(it, PinKind.USER, "You")) }
    }
    val distance = userPoint?.let { point -> leg.points.lastOrNull()?.let(point::distanceToAsDouble) }
    val near = location != null && location.hasAccuracy() && location.accuracy <= 30 && distance != null && distance <= 40 && status == GpsStatus.Live

    Box(Modifier.fillMaxSize()) {
        OtgMap(paths, pins, Modifier.fillMaxSize(), fitPaddingDp = 64, cameraKey = index to replacement)
        Surface(
            onClick = onEnd,
            modifier = Modifier.statusBarsPadding().padding(Space.md).size(44.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 4.dp,
        ) { Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.Close, "End navigation") } }

        Surface(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().widthIn(max = 640.dp)
                .shadow(16.dp, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(Modifier.navigationBarsPadding().padding(Space.page), verticalArrangement = Arrangement.spacedBy(Space.md)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Step ${index + 1} of ${legs.size}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                    GpsPill(status, location)
                }
                LinearProgressIndicator(progress = { (index + 1f) / legs.size }, modifier = Modifier.fillMaxWidth())
                Text(leg.instruction, style = MaterialTheme.typography.headlineSmall)
                ReferencePhotoStrip(leg.photoKeys, height = 96.dp)
                val remainingSeconds = guidedLegs.drop(index).sumOf { it.seconds }
                val remainingMetres = guidedLegs.drop(index).sumOf { it.metres }
                Text(
                    "${ceil(remainingSeconds / 60).toInt()} min • ${distanceLabel(remainingMetres)} left (planned)" +
                        (distance?.let { " • ${distanceLabel(it)} to step end" } ?: ""),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                rerouteStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                if (near) Banner("You're near the end of this step. Confirm when you're there.", tone = Tone.Success)
                if (status == GpsStatus.NoPermission || status == GpsStatus.ProvidersOff || status == GpsStatus.Unavailable) {
                    Banner(
                        when (status) {
                            GpsStatus.NoPermission -> "Allow location to see yourself on the map."
                            GpsStatus.ProvidersOff -> "Location is turned off on this phone."
                            else -> "Location updates aren't available right now."
                        },
                        tone = Tone.Warning,
                        actionLabel = if (status == GpsStatus.NoPermission) "Allow" else "Retry",
                        onAction = {
                            if (status == GpsStatus.NoPermission) permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                            else retry++
                        },
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                    if (index > 0) SecondaryButton("Back", onClick = { index-- })
                    PrimaryButton(
                        text = if (index == legs.lastIndex) "I've arrived" else "Step done",
                        onClick = { index++ },
                        icon = Icons.Default.Check,
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    "Walking paths can update when GPS detects a deviation. Confirm stops, entrances and crossings along the way.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = onEnd, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("End trip") }
            }
        }
    }
}

@Composable
private fun GpsPill(status: GpsStatus, location: Location?) {
    when (status) {
        GpsStatus.Live -> Pill("GPS ±${location?.accuracy?.toInt() ?: "?"} m", tone = Tone.Success, icon = Icons.Default.GpsFixed)
        GpsStatus.Cached -> Pill("Recent fix", tone = Tone.Info, icon = Icons.Default.GpsNotFixed)
        GpsStatus.Waiting, GpsStatus.Expired -> Pill("Finding GPS…", tone = Tone.Neutral, icon = Icons.Default.GpsNotFixed)
        else -> Pill("GPS off", tone = Tone.Warning, icon = Icons.Default.GpsOff)
    }
}

@Composable
private fun LocalContextCompat(): Context = androidx.compose.ui.platform.LocalContext.current
