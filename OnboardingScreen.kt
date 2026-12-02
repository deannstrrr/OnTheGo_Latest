package com.onthego.qc.presentation.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Map
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.onthego.qc.core.designsystem.PrimaryButton
import com.onthego.qc.core.theme.Space
import com.onthego.qc.data.location.LOCATION_PERMISSIONS
import com.onthego.qc.presentation.commute.CommuteViewModel

@Composable
fun OnboardingScreen(vm: CommuteViewModel) {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        vm.onPermissionResult(result.values.any { it })
        vm.finishOnboarding()
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxSize().verticalScroll(rememberScrollState())
                .statusBarsPadding().navigationBarsPadding().padding(horizontal = Space.xxl, vertical = Space.xxl),
            verticalArrangement = Arrangement.spacedBy(Space.xl),
        ) {
            Spacer(Modifier.height(Space.xxxl))
            LogoMark(56.dp)
            Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                Text("Get to CIIT, your way.", style = MaterialTheme.typography.displaySmall)
                Text("OnTheGo compares walking, train and Q City Bus options from wherever you are to Interweave or Glitch Tower.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Feature(Icons.Default.Map, "Routes from where you are", "Allow location and pick a campus. That's it: no sign-up, no API keys.")
            Feature(Icons.Default.CompareArrows, "Time, fare and walking side by side", "Choose the fastest or the cheapest, with your own walking limit.")
            Feature(Icons.Default.Lock, "Private by design", "Your location is used only to calculate walking paths and is never stored with your identity.")
            Spacer(Modifier.height(Space.lg))
            PrimaryButton("Allow location & continue", onClick = { launcher.launch(LOCATION_PERMISSIONS) })
            TextButton(onClick = vm::finishOnboarding, modifier = Modifier.fillMaxWidth()) { Text("Not now") }
        }
    }
}

@Composable
private fun Feature(icon: ImageVector, title: String, body: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(Space.lg)) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
