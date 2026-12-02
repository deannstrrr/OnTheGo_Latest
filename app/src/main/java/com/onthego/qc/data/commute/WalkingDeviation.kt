package com.onthego.qc.data.commute

import org.osmdroid.util.GeoPoint
import kotlin.math.cos
import kotlin.math.hypot

/** Compares a GPS fix with path segments in a local metre projection. */
internal fun outsideWalkingPath(fix: GeoPoint, path: List<GeoPoint>, accuracyMetres: Double): Boolean {
    if (path.size < 2) return false
    val threshold = maxOf(45.0, 2 * accuracyMetres)
    val longitudeScale = 111_195 * cos(Math.toRadians(fix.latitude))
    return path.zipWithNext().none { (start, end) ->
        val x = (start.longitude - fix.longitude) * longitudeScale
        val y = (start.latitude - fix.latitude) * 111_195
        val dx = (end.longitude - start.longitude) * longitudeScale
        val dy = (end.latitude - start.latitude) * 111_195
        val squaredLength = dx * dx + dy * dy
        val along = if (squaredLength == 0.0) 0.0 else (-(x * dx + y * dy) / squaredLength).coerceIn(0.0, 1.0)
        hypot(x + along * dx, y + along * dy) <= threshold
    }
}
