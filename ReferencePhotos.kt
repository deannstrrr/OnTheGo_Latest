package com.onthego.qc.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.onthego.qc.core.theme.Space
import com.onthego.qc.data.reference.ReferenceImage
import com.onthego.qc.data.reference.ReferenceLibrary
import com.onthego.qc.data.remote.RoutingConfig

/** Synced photos + download token, provided once at the app root. */
data class PhotoSource(val library: ReferenceLibrary, val token: String?) {
    fun forKeys(keys: List<String>): List<ReferenceImage> = if (token == null) emptyList() else library.forKeys(keys)
}

val LocalPhotoSource = compositionLocalOf { PhotoSource(ReferenceLibrary.Empty, null) }

@Composable
fun ReferencePhoto(image: ReferenceImage, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop) {
    val context = LocalContext.current
    val token = LocalPhotoSource.current.token
    val request = remember(image.storagePath, token) {
        ImageRequest.Builder(context)
            .data(image.url)
            .apply { if (token != null) addHeader("Authorization", "Bearer $token") }
            .addHeader("apikey", RoutingConfig.publishableKey)
            // Cache by file path, not URL+token, so photos stay available offline and across token renewals.
            .memoryCacheKey(image.storagePath)
            .diskCacheKey(image.storagePath)
            .crossfade(true)
            .build()
    }
    SubcomposeAsyncImage(
        model = request,
        contentDescription = image.caption.ifBlank { "Reference photo" },
        contentScale = contentScale,
        modifier = modifier,
        loading = { SkeletonBlock(Modifier.fillMaxSize()) },
        error = {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.BrokenImage, "Photo unavailable", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
    )
}

/** Horizontal row of thumbnails for the given place keys; renders nothing when there are no photos. */
@Composable
fun ReferencePhotoStrip(keys: List<String>, modifier: Modifier = Modifier, label: String? = "Look for", height: Dp = 84.dp) {
    val images = LocalPhotoSource.current.forKeys(keys)
    if (images.isEmpty()) return
    var open by remember { mutableStateOf<Int?>(null) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (label != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Default.PhotoCamera, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            itemsIndexed(images, key = { _, img -> img.id }) { index, image ->
                ReferencePhoto(
                    image,
                    Modifier.height(height).width(height * 4 / 3).clip(MaterialTheme.shapes.small)
                        .clickable(role = Role.Image, onClickLabel = "View photo") { open = index },
                )
            }
        }
    }
    open?.let { start -> PhotoViewer(images, start, onClose = { open = null }) }
}

/** Full-screen viewer with caption and previous/next. */
@Composable
fun PhotoViewer(images: List<ReferenceImage>, startIndex: Int, onClose: () -> Unit, subtitle: (ReferenceImage) -> String? = { null }) {
    var index by remember { mutableIntStateOf(startIndex.coerceIn(0, images.lastIndex)) }
    val image = images[index]
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            ReferencePhoto(image, Modifier.fillMaxWidth().aspectRatio(image.aspectRatio).align(Alignment.Center), contentScale = ContentScale.Fit)
            IconButton(onClick = onClose, modifier = Modifier.statusBarsPadding().padding(Space.sm).align(Alignment.TopEnd)) {
                Icon(Icons.Default.Close, "Close", tint = Color.White)
            }
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.6f))
                    .navigationBarsPadding().padding(Space.lg),
                verticalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                subtitle(image)?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.7f)) }
                if (image.caption.isNotBlank()) Text(image.caption, style = MaterialTheme.typography.bodyLarge, color = Color.White, maxLines = 4, overflow = TextOverflow.Ellipsis)
                if (images.size > 1) Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { index = (index - 1 + images.size) % images.size }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous photo", tint = Color.White) }
                    Text("${index + 1} / ${images.size}", color = Color.White, style = MaterialTheme.typography.labelLarge)
                    IconButton(onClick = { index = (index + 1) % images.size }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next photo", tint = Color.White) }
                }
            }
        }
    }
}

@Composable
fun PhotoCountBadge(count: Int, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(Icons.Default.PhotoCamera, null, modifier = Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("$count", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
