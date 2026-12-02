package com.onthego.qc.presentation.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.onthego.qc.core.designsystem.Banner
import com.onthego.qc.core.designsystem.ChoiceChips
import com.onthego.qc.core.designsystem.EmptyState
import com.onthego.qc.core.designsystem.PhotoCountBadge
import com.onthego.qc.core.designsystem.PhotoViewer
import com.onthego.qc.core.designsystem.ReferencePhoto
import com.onthego.qc.core.designsystem.Tone
import com.onthego.qc.core.theme.Space
import com.onthego.qc.data.reference.ReferenceImage
import com.onthego.qc.data.reference.ReferenceKeys
import com.onthego.qc.presentation.commute.CommuteViewModel
import com.onthego.qc.presentation.commute.PhotosStatus
import java.text.DateFormat
import java.util.Date

/** Every synced photo, grouped by category and place. Shows folders the app doesn't attach to a route step too. */
@Composable
fun ReferencePhotosScreen(vm: CommuteViewModel, onBack: () -> Unit) {
    val library = vm.photos
    var category by remember { mutableStateOf("all") }
    var viewer by remember { mutableStateOf<Pair<List<ReferenceImage>, Int>?>(null) }
    val places = library.byPlace.keys
        .filter { category == "all" || it.startsWith("$category/") }
        .sortedWith(compareBy<String>({ ReferenceKeys.categories.indexOf(it.substringBefore('/')) }, { ReferenceKeys.displayName(it) }))

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        LabsTopBar("Reference photos", onBack)
        if (vm.photosStatus == PhotosStatus.Loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 150.dp),
            contentPadding = PaddingValues(Space.page),
            horizontalArrangement = Arrangement.spacedBy(Space.sm),
            verticalArrangement = Arrangement.spacedBy(Space.sm),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(Space.md)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (library.count == 0) "No photos yet"
                            else "${library.count} photos • updated ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(library.fetchedAt))}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { vm.refreshPhotos(force = true) }) { Icon(Icons.Default.Refresh, "Check for new photos") }
                    }
                    (vm.photosStatus as? PhotosStatus.Unavailable)?.let { Banner(it.message, tone = Tone.Warning) }
                    if (library.count > 0) {
                        Row(Modifier.fillMaxWidth()) {
                            ChoiceChips(
                                listOf("all" to "All") + ReferenceKeys.categories.filter { c -> library.byPlace.keys.any { it.startsWith("$c/") } }
                                    .map { it to ReferenceKeys.categoryLabel(it) },
                                category, { category = it },
                            )
                        }
                    }
                }
            }
            if (library.count == 0) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    EmptyState(
                        Icons.Default.PhotoLibrary,
                        "No reference photos synced",
                        "Photos of street signs and jeepney signboards appear here after the team's Google Drive folder is synced.",
                    )
                }
            }
            places.forEach { place ->
                val images = library.byPlace[place].orEmpty()
                item(key = "h-$place", span = { GridItemSpan(maxLineSpan) }) {
                    Row(Modifier.padding(top = Space.md), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                        Column(Modifier.weight(1f)) {
                            Text(ReferenceKeys.displayName(place), style = MaterialTheme.typography.titleSmall)
                            Text(ReferenceKeys.categoryLabel(place.substringBefore('/')), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        PhotoCountBadge(images.size)
                    }
                }
                items(images, key = { it.id }) { image ->
                    ReferencePhoto(
                        image,
                        Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(MaterialTheme.shapes.medium)
                            .clickable(role = Role.Image) { viewer = images to images.indexOf(image) },
                    )
                }
            }
        }
    }
    viewer?.let { (images, start) ->
        PhotoViewer(images, start, onClose = { viewer = null }, subtitle = { ReferenceKeys.displayName(it.placeKey) })
    }
}
