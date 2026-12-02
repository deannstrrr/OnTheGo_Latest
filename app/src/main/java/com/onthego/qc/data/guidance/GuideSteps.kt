package com.onthego.qc.data.guidance

import com.onthego.qc.data.commute.NamedStop
import com.onthego.qc.data.commute.RouteLeg
import com.onthego.qc.data.commute.RouteOption
import com.onthego.qc.data.commute.TravelMode
import com.onthego.qc.data.commute.distanceLabel
import org.osmdroid.util.GeoPoint
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

enum class StepKind { WALK, WAIT, RIDE }

/** Where and how to wait for a vehicle. */
data class WaitInfo(
    val point: GeoPoint,
    /** How precisely the point is known: ~80 m for stations, ~100 m for geocoded bus/jeep stops. */
    val radiusMetres: Double,
    /** What to look for: platform sign, signboard, route number. */
    val lookFor: String,
    /** Which way vehicles should be heading, e.g. "heading south-east toward Cubao". */
    val direction: String,
    /** Which side of the road / which platform to use. */
    val positioning: String,
    val waitMinutes: Int,
)

/** One guided step. Ride legs become a WAIT step followed by a RIDE step. */
data class GuideStep(
    val kind: StepKind,
    val mode: TravelMode,
    val instruction: String,
    val detail: String,
    val points: List<GeoPoint>,
    val metres: Double,
    val seconds: Double,
    val photoKeys: List<String> = emptyList(),
    val wait: WaitInfo? = null,
    val stops: List<NamedStop> = emptyList(),
    val towards: String? = null,
    /** True for straight stop-to-stop lines (rail tracks, transfer walkways, schematic roads). */
    val schematic: Boolean = false,
) {
    val target: GeoPoint? get() = if (kind == StepKind.WAIT) wait?.point else stops.lastOrNull()?.point ?: points.lastOrNull()
    val alightName: String? get() = stops.lastOrNull()?.name
}

private val roadModes = setOf(TravelMode.BUS, TravelMode.JEEPNEY, TravelMode.MODERN_PUV, TravelMode.UV_EXPRESS)

/** Compass bearing in degrees (0 = north) from [a] to [b]. */
fun bearing(a: GeoPoint, b: GeoPoint): Double {
    val lat1 = Math.toRadians(a.latitude)
    val lat2 = Math.toRadians(b.latitude)
    val dLon = Math.toRadians(b.longitude - a.longitude)
    val y = sin(dLon) * cos(lat2)
    val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
    return (Math.toDegrees(atan2(y, x)) + 360) % 360
}

fun compassWord(degrees: Double): String =
    listOf("north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west")[((degrees / 45).roundToInt()) % 8]

private fun vehicleName(leg: RouteLeg): String {
    val service = leg.title.substringBefore(':').substringBefore(';').removePrefix("Look for ").substringBefore(" near ").trim()
    return service.ifBlank { leg.mode.label }
}

/** Converts a route option into guided steps with explicit waiting points. */
fun buildGuideSteps(option: RouteOption, campusName: String): List<GuideStep> = option.legs.flatMap { leg ->
    if (leg.mode == TravelMode.WALK) {
        listOf(GuideStep(StepKind.WALK, TravelMode.WALK, leg.title, leg.detail, leg.points, leg.metres, leg.seconds, leg.photoKeys, schematic = leg.schematic))
    } else {
        val board = leg.stops.firstOrNull()?.point ?: leg.points.firstOrNull()
        val boardName = leg.stops.firstOrNull()?.name
        val alightName = leg.stops.lastOrNull()?.name ?: "your stop"
        // Direction from the boarding point to the next known point along the ride.
        val nextPoint = (leg.stops.drop(1).mapNotNull { it.point } + leg.points.drop(1)).firstOrNull { board != null && it.distanceToAsDouble(board) > 30 }
        val nextName = leg.stops.drop(1).firstOrNull()?.name
        val heading = if (board != null && nextPoint != null) compassWord(bearing(board, nextPoint)) else null
        val towards = leg.towards ?: nextName
        val name = vehicleName(leg)
        val wait = board?.let {
            WaitInfo(
                point = it,
                radiusMetres = if (leg.mode == TravelMode.RAIL) 80.0 else 100.0,
                lookFor = if (leg.mode == TravelMode.RAIL) "$name trains toward ${towards ?: "your destination"}"
                    else "$name" + (towards?.let { t -> " with a signboard showing $t" } ?: ""),
                direction = listOfNotNull(heading?.let { h -> "heading $h" }, nextName?.let { n -> "next stop $n" }).joinToString(", ").ifBlank { "toward ${towards ?: alightName}" },
                positioning = if (leg.mode == TravelMode.RAIL) "Use the platform signed \"${towards ?: alightName}\"."
                    else "Stand on the side of the road where traffic moves ${heading ?: "toward $alightName"}. Vehicles keep right, so that's the curb on your right when you face ${heading ?: "that way"}.",
                waitMinutes = (leg.waitSeconds / 60).roundToInt().coerceAtLeast(1),
            )
        }
        val rideSeconds = (leg.seconds - leg.waitSeconds).coerceAtLeast(60.0)
        val stopCount = (leg.stops.size - 1).coerceAtLeast(0)
        listOfNotNull(
            wait?.let { w ->
                GuideStep(
                    StepKind.WAIT, leg.mode,
                    if (leg.mode == TravelMode.RAIL) "Wait at ${boardName ?: "the station"} for ${w.lookFor}" else "Wait at ${boardName ?: "the stop"} for ${w.lookFor}",
                    "About ${w.waitMinutes} min wait • ${w.direction}",
                    listOf(w.point), 0.0, leg.waitSeconds, leg.photoKeys.take(1), wait = w, stops = leg.stops.take(1), towards = towards,
                )
            },
            GuideStep(
                StepKind.RIDE, leg.mode,
                "Ride $name and get off at $alightName",
                (if (stopCount > 0) "$stopCount ${if (stopCount == 1) "stop" else "stops"} • " else "") + distanceLabel(leg.metres) + " • about ${(rideSeconds / 60).roundToInt()} min",
                leg.points, leg.metres, rideSeconds, leg.photoKeys, stops = leg.stops, towards = towards, schematic = leg.schematic,
            ),
        )
    }
}.let { steps ->
    // Name the final destination in the last walking step.
    if (steps.lastOrNull()?.kind == StepKind.WALK && campusName.isNotBlank() && !steps.last().instruction.contains(campusName))
        steps.dropLast(1) + steps.last().copy(instruction = "Walk to $campusName")
    else steps
}

/** True for road vehicles where riders ask the driver to stop (no fixed platform). */
fun GuideStep.isRoadVehicle() = mode in roadModes
