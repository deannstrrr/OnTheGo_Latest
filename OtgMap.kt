package com.onthego.qc.core.designsystem

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.onthego.qc.core.theme.LocalDarkTheme
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.TilesOverlay

data class MapPath(val points: List<GeoPoint>, val color: Color, val dashed: Boolean = false)

enum class PinKind { USER, ORIGIN, DESTINATION, STOP }

data class MapPin(val point: GeoPoint, val kind: PinKind, val title: String? = null, val color: Color? = null, val radiusMetres: Double = 0.0)

/** Default framing over Kamuning, Quezon City; not a surveyed campus point. */
val KamuningFrame = GeoPoint(14.6357, 121.0395)

/**
 * osmdroid map with OnTheGo styling: rounded line caps, dashed schematic legs, custom pins,
 * auto-fit to content, inverted tiles in dark mode and lifecycle-aware pause/resume.
 * Place it outside scrolling containers: osmdroid consumes drag gestures.
 * Overlays are rebuilt only when the paths/pins actually change.
 */
@Composable
fun OtgMap(
    paths: List<MapPath>,
    pins: List<MapPin>,
    modifier: Modifier = Modifier,
    fitPaddingDp: Int = 48,
    interactive: Boolean = true,
    defaultZoom: Double = 15.5,
    followPoint: GeoPoint? = null,
    /** When non-null, the camera re-fits only when this key changes (overlays still update). */
    cameraKey: Any? = null,
) {
    val context = LocalContext.current
    val dark = LocalDarkTheme.current
    val density = LocalDensity.current.density
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val map = remember {
        Configuration.getInstance().userAgentValue = context.packageName
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(interactive)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = true
            minZoomLevel = 11.0
            maxZoomLevel = 19.0
            controller.setZoom(defaultZoom)
            controller.setCenter(KamuningFrame)
        }
    }
    DisposableEffect(lifecycle, map) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> map.onResume()
                Lifecycle.Event.ON_PAUSE -> map.onPause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) map.onResume()
        onDispose {
            lifecycle.removeObserver(observer)
            map.onPause()
            map.onDetach()
        }
    }
    val signature = remember(paths, pins, dark, followPoint) { listOf(paths, pins, dark, followPoint).hashCode() }
    val lastCamera = remember { arrayOfNulls<Any>(1) }
    AndroidView(
        factory = { map },
        modifier = modifier.clipToBounds(),
        update = { view ->
            if (view.tag == signature) return@AndroidView
            val firstRender = view.tag == null
            view.tag = signature
            view.overlayManager.tilesOverlay.setColorFilter(if (dark) TilesOverlay.INVERT_COLORS else null)
            view.overlays.clear()
            pins.filter { it.radiusMetres > 0 }.forEach { pin ->
                val tint = pin.color ?: Color(0xFF4285F4)
                view.overlays.add(Polygon(view).apply {
                    points = Polygon.pointsAsCircle(pin.point, pin.radiusMetres)
                    fillPaint.color = tint.copy(alpha = 0.16f).toArgb()
                    outlinePaint.color = tint.copy(alpha = 0.85f).toArgb()
                    outlinePaint.strokeWidth = 2f * density
                    infoWindow = null
                })
            }
            paths.filter { it.points.size >= 2 }.forEach { path ->
                // White casing under each line keeps routes legible on busy tiles.
                view.overlays.add(Polyline(view).apply {
                    setPoints(path.points)
                    outlinePaint.apply {
                        color = if (dark) android.graphics.Color.rgb(20, 24, 32) else android.graphics.Color.WHITE
                        strokeWidth = 9f * density
                        strokeCap = Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                        isAntiAlias = true
                    }
                    infoWindow = null
                })
                view.overlays.add(Polyline(view).apply {
                    setPoints(path.points)
                    outlinePaint.apply {
                        color = path.color.toArgb()
                        strokeWidth = 5.5f * density
                        strokeCap = Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                        isAntiAlias = true
                        pathEffect = if (path.dashed) DashPathEffect(floatArrayOf(10f * density, 8f * density), 0f) else null
                    }
                    infoWindow = null
                })
            }
            pins.forEach { pin ->
                view.overlays.add(Marker(view).apply {
                    position = pin.point
                    title = pin.title
                    icon = BitmapDrawable(context.resources, pinBitmap(context, pin, density))
                    setAnchor(Marker.ANCHOR_CENTER, if (pin.kind == PinKind.DESTINATION) Marker.ANCHOR_BOTTOM else Marker.ANCHOR_CENTER)
                    if (pin.title == null) infoWindow = null
                })
            }
            val all = paths.flatMap { it.points } + pins.map { it.point }
            val moveCamera = cameraKey == null || firstRender || lastCamera[0] != cameraKey
            lastCamera[0] = cameraKey
            if (moveCamera) when {
                followPoint != null -> view.controller.animateTo(followPoint)
                all.size >= 2 -> {
                    val box = BoundingBox.fromGeoPoints(all)
                    val padded = if (box.latitudeSpan < 0.002 && box.longitudeSpanWithDateLine < 0.002) box.increaseByScale(4f) else box
                    view.post { view.zoomToBoundingBox(padded, !firstRender, (fitPaddingDp * density).toInt()) }
                }
                all.size == 1 -> if (firstRender) view.controller.setCenter(all.first()) else view.controller.animateTo(all.first())
            }
            view.invalidate()
        },
    )
}

private fun pinBitmap(context: Context, pin: MapPin, density: Float): Bitmap {
    val ring = android.graphics.Color.WHITE
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    return when (pin.kind) {
        PinKind.USER, PinKind.ORIGIN -> {
            val size = (26 * density).toInt()
            Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { b ->
                val c = Canvas(b)
                val r = size / 2f
                paint.color = android.graphics.Color.argb(60, 20, 99, 214); c.drawCircle(r, r, r, paint)
                paint.color = ring; c.drawCircle(r, r, r * 0.6f, paint)
                paint.color = (pin.color ?: Color(0xFF1463D6)).toArgb(); c.drawCircle(r, r, r * 0.43f, paint)
            }
        }
        PinKind.STOP -> {
            val size = (16 * density).toInt()
            Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { b ->
                val c = Canvas(b)
                val r = size / 2f
                paint.color = (pin.color ?: Color(0xFF6D4AE0)).toArgb(); c.drawCircle(r, r, r, paint)
                paint.color = ring; c.drawCircle(r, r, r * 0.55f, paint)
            }
        }
        PinKind.DESTINATION -> {
            val w = (30 * density).toInt()
            val h = (40 * density).toInt()
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
                val c = Canvas(b)
                val r = w / 2f
                val path = android.graphics.Path().apply {
                    moveTo(r, h.toFloat())
                    lineTo(r - r * 0.62f, r * 1.55f)
                    lineTo(r + r * 0.62f, r * 1.55f)
                    close()
                }
                val fill = (pin.color ?: Color(0xFF0B1B33)).toArgb()
                paint.color = fill; c.drawPath(path, paint); c.drawCircle(r, r, r, paint)
                paint.color = ring; c.drawCircle(r, r, r * 0.42f, paint)
            }
        }
    }
}
