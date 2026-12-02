package com.onthego.qc.data.guidance

import com.onthego.qc.data.commute.distanceLabel
import com.onthego.qc.data.commute.outsideWalkingPath
import org.osmdroid.util.GeoPoint
import kotlin.math.cos
import kotlin.math.roundToInt

/** One location update. [speed] in m/s when the provider reports it. */
data class Fix(val point: GeoPoint, val accuracy: Double, val speed: Double?, val timeMs: Long)

enum class RerouteReason { OFF_PATH, WRONG_WAY, MISSED_STOP, WRONG_DIRECTION, LEFT_WAIT_POINT }

enum class AlertKind { INFO, PREPARE, ALIGHT_NOW, WRONG_WAY, MISSED_STOP, WRONG_DIRECTION, OFF_ROUTE, REROUTING }

data class GuideAlert(val kind: AlertKind, val message: String)

sealed interface GuideEvent {
    /** Text for the voice. [urgent] interrupts anything being spoken. */
    data class Say(val text: String, val urgent: Boolean = false) : GuideEvent
    data class StepChanged(val index: Int) : GuideEvent
    data class Reroute(val from: GeoPoint, val reason: RerouteReason) : GuideEvent
    data object Arrived : GuideEvent
}

/** What the UI and notification show. */
data class GuideSnapshot(
    val index: Int,
    val step: GuideStep?,
    val distanceToTarget: Double?,
    val nextStop: String?,
    val stopsRemaining: Int?,
    val alert: GuideAlert?,
    val onBoard: Boolean,
    val arrived: Boolean,
)

/**
 * Turn-by-turn state machine for walk / wait / ride steps. Feed it GPS fixes; it advances steps on
 * its own when the rider reaches a target, boards or alights, and reports when a new route is needed:
 *  - walking off the path or away from the target (wrong way),
 *  - passing the drop-off stop (missed stop) or riding away from it (wrong direction),
 *  - leaving the waiting point without boarding.
 * Manual confirm/back stay available. Thresholds are conservative to tolerate city GPS noise.
 */
class GuidanceEngine(steps: List<GuideStep>, private val destination: String) {
    var steps: List<GuideStep> = steps
        private set
    var index = 0
        private set
    private var alert: GuideAlert? = null
    private var lastFix: Fix? = null
    private val recent = ArrayDeque<Fix>()

    // Per-step state, reset on every step change.
    private var minDistance = Double.MAX_VALUE
    private var offPathCount = 0
    private var awayCount = 0
    private var wrongWayWarned = false
    private var announcedAtWaitPoint = false
    private var reachedWaitPoint = false
    private var fastCount = 0
    private var slowCount = 0
    private var prepared = false
    private var alightAnnounced = false
    private var maxAlong = 0.0
    private var pending: RerouteReason? = null
    private var pendingSince = 0L
    private var onBoard = false
    private val lastReroute = HashMap<RerouteReason, Long>()

    val arrived: Boolean get() = index >= steps.size

    fun start(): List<GuideEvent> = listOfNotNull(steps.firstOrNull()?.let { GuideEvent.Say(spoken(it)) })

    fun snapshot(): GuideSnapshot {
        val step = steps.getOrNull(index)
        val fix = lastFix
        val distance = if (step != null && fix != null) step.target?.let { fix.point.distanceToAsDouble(it) } else null
        val (next, remaining) = if (step?.kind == StepKind.RIDE && fix != null) stopProgress(step, fix.point) else (null to null)
        return GuideSnapshot(index, step, distance, next, remaining, alert, onBoard, arrived)
    }

    fun confirm(): List<GuideEvent> = advance(manual = true)

    /** Restores progress after the service was restarted by the system. */
    fun resumeAt(step: Int) {
        index = step.coerceIn(0, steps.size)
        resetStep()
    }

    fun back(): List<GuideEvent> {
        if (index == 0) return emptyList()
        index--
        resetStep()
        return listOf(GuideEvent.StepChanged(index), GuideEvent.Say(spoken(steps[index])))
    }

    fun repeat(): List<GuideEvent> = steps.getOrNull(index)?.let { listOf(GuideEvent.Say(spoken(it), urgent = true)) } ?: emptyList()

    /** Replaces the current walking step's path after an off-path reroute. */
    fun replaceCurrentWalk(points: List<GeoPoint>, metres: Double, seconds: Double): List<GuideEvent> {
        val step = steps.getOrNull(index) ?: return emptyList()
        if (step.kind != StepKind.WALK || points.size < 2) return emptyList()
        steps = steps.toMutableList().also { it[index] = step.copy(points = points, metres = metres, seconds = seconds, detail = distanceLabel(metres), schematic = false) }
        resetStep()
        alert = GuideAlert(AlertKind.INFO, "Walking path updated")
        return listOf(GuideEvent.StepChanged(index), GuideEvent.Say("Route updated. ${spoken(steps[index])}"))
    }

    /** Replaces everything from the current step with a freshly planned route. */
    fun replaceRemaining(newSteps: List<GuideStep>, summary: String): List<GuideEvent> {
        if (newSteps.isEmpty()) return emptyList()
        steps = steps.take(index) + newSteps
        resetStep()
        alert = GuideAlert(AlertKind.INFO, "New route: $summary")
        return listOf(GuideEvent.StepChanged(index), GuideEvent.Say("New route found. $summary. ${spoken(steps[index])}", urgent = true))
    }

    fun rerouteFailed(message: String): List<GuideEvent> {
        alert = GuideAlert(AlertKind.OFF_ROUTE, message)
        pending = null
        return listOf(GuideEvent.Say(message, urgent = true))
    }

    fun markRerouting(reason: RerouteReason) {
        alert = GuideAlert(AlertKind.REROUTING, when (reason) {
            RerouteReason.OFF_PATH, RerouteReason.WRONG_WAY -> "Updating your walking route…"
            else -> "Finding a new route from here…"
        })
    }

    fun onFix(fix: Fix): List<GuideEvent> {
        lastFix = fix
        if (fix.accuracy > 60) return emptyList()
        recent.addLast(fix)
        while (recent.size > 6) recent.removeFirst()
        val step = steps.getOrNull(index) ?: return emptyList()
        val speed = speedOf(fix)
        return when (step.kind) {
            StepKind.WALK -> walking(step, fix, speed)
            StepKind.WAIT -> waiting(step, fix, speed)
            StepKind.RIDE -> riding(step, fix, speed)
        }
    }

    // ---------------- steps ----------------

    private fun walking(step: GuideStep, fix: Fix, speed: Double): List<GuideEvent> {
        val target = step.target ?: return emptyList()
        val d = fix.point.distanceToAsDouble(target)
        if (d <= maxOf(20.0, minOf(fix.accuracy, 35.0))) return advance(manual = false)
        val events = mutableListOf<GuideEvent>()
        // Off the drawn path (real walking geometry only).
        if (!step.schematic && fix.accuracy <= 30 && step.points.size >= 2) {
            if (outsideWalkingPath(fix.point, step.points, fix.accuracy)) offPathCount++ else offPathCount = 0
            if (offPathCount >= 3) {
                offPathCount = 0
                reroute(fix, RerouteReason.OFF_PATH, 60_000)?.let { events += GuideEvent.Say("You're off the route. Finding a new path.", urgent = true); events += it }
                return events
            }
        }
        // Walking away from the target while moving.
        if (d < minDistance) minDistance = d
        val moving = speed >= 0.6
        if (moving && d > minDistance + 40) awayCount++ else if (d <= minDistance + 15) { awayCount = 0; if (wrongWayWarned) { wrongWayWarned = false; alert = null } }
        if (awayCount >= 3 && !wrongWayWarned && d > minDistance + 60) {
            wrongWayWarned = true
            alert = GuideAlert(AlertKind.WRONG_WAY, "You're heading away from ${placeName(step)}. Turn around.")
            events += GuideEvent.Say("You seem to be walking the wrong way. Turn around and head toward ${placeName(step)}.", urgent = true)
        }
        if (wrongWayWarned && d > minDistance + 150) {
            reroute(fix, RerouteReason.WRONG_WAY, 90_000)?.let { events += GuideEvent.Say("Finding a new path from where you are."); events += it }
        }
        return events
    }

    private fun waiting(step: GuideStep, fix: Fix, speed: Double): List<GuideEvent> {
        val wait = step.wait ?: return emptyList()
        val d = fix.point.distanceToAsDouble(wait.point)
        val events = mutableListOf<GuideEvent>()
        if (d <= wait.radiusMetres + minOf(fix.accuracy, 30.0)) {
            reachedWaitPoint = true
            if (!announcedAtWaitPoint) {
                announcedAtWaitPoint = true
                alert = GuideAlert(AlertKind.INFO, "You're at the waiting point")
                events += GuideEvent.Say("You're at the waiting point. Wait for ${wait.lookFor}. ${wait.positioning}")
            }
        }
        // Boarding: sustained vehicle speed near the waiting point.
        if (speed >= 4.0 && d <= 600) fastCount++ else fastCount = 0
        if (fastCount >= 2) {
            onBoard = true
            return events + advance(manual = false)
        }
        // Walked away from the waiting point without boarding.
        if (reachedWaitPoint && d > 350 && speed < 3.0) {
            reroute(fix, RerouteReason.LEFT_WAIT_POINT, 120_000)?.let {
                events += GuideEvent.Say("You've left the waiting point. Finding a new route from here.")
                events += it
            }
        }
        return events
    }

    private fun riding(step: GuideStep, fix: Fix, speed: Double): List<GuideEvent> {
        val target = step.target ?: return emptyList()
        val d = fix.point.distanceToAsDouble(target)
        val events = mutableListOf<GuideEvent>()
        val path = ridePath(step)
        val along = if (path.size >= 2) project(fix.point, path) else 0.0
        val total = if (path.size >= 2) project(target, path) else 0.0
        if (speed >= 3.0) onBoard = true
        val rail = !step.isRoadVehicle()
        val prepareAt = if (rail) 1300.0 else 600.0
        val (nextStop, remaining) = stopProgress(step, fix.point)

        // Pending reroute after a missed stop / wrong direction: wait until the rider is off the vehicle.
        pending?.let { reason ->
            if (speed < 1.5) slowCount++ else slowCount = 0
            if (slowCount >= 2 || fix.timeMs - pendingSince > 180_000) {
                pending = null
                reroute(fix, reason, 0)?.let { events += it }
            }
            return events
        }

        if (d < minDistance) minDistance = d
        if (along > maxAlong) maxAlong = along

        if (!prepared && (d <= prepareAt || remaining == 1)) {
            prepared = true
            alert = GuideAlert(AlertKind.PREPARE, "Next stop: ${step.alightName}. Get ready to get off.")
            events += GuideEvent.Say(if (rail) "Next station is ${step.alightName}. Get ready to get off." else "Your stop, ${step.alightName}, is coming up. Get ready and tell the driver you're getting off.")
        }
        if (!alightAnnounced && d <= (if (rail) 300.0 else 180.0)) {
            alightAnnounced = true
            alert = GuideAlert(AlertKind.ALIGHT_NOW, "Get off at ${step.alightName} now")
            events += GuideEvent.Say("Get off now at ${step.alightName}.", urgent = true)
        }
        // Off the vehicle near the stop.
        if (d <= 250 && speed < 1.5) slowCount++ else if (d > 250) slowCount = 0
        if (slowCount >= 2 && (onBoard || d <= 120)) return events + advance(manual = false)

        // Missed the stop: got close, now moving away fast; or projected past it.
        val passedClose = minDistance <= 600 && d > minDistance + 400
        val passedAlong = total > 0 && along > total + 400 && d > 400
        if (speed >= 3.0 && (passedClose || passedAlong)) {
            pending = RerouteReason.MISSED_STOP
            pendingSince = fix.timeMs
            slowCount = 0
            alert = GuideAlert(AlertKind.MISSED_STOP, "You passed ${step.alightName}. Get off at the next stop.")
            events += GuideEvent.Say("You've passed ${step.alightName}. Get off at the next stop and I'll find a new route from there.", urgent = true)
            return events
        }
        // Riding away from the drop-off without ever getting close: progress along the ride falls,
        // or (boarded in the opposite direction at the first stop) the drop-off keeps getting farther.
        if (onBoard && speed >= 3.0 && d > minDistance + 400 && (maxAlong - along > 400 || along <= 1.0)) {
            pending = RerouteReason.WRONG_DIRECTION
            pendingSince = fix.timeMs
            slowCount = 0
            alert = GuideAlert(AlertKind.WRONG_DIRECTION, "This ride is heading away from ${step.alightName}.")
            events += GuideEvent.Say("This vehicle seems to be going the wrong way. Get off at the next stop and I'll find a new route.", urgent = true)
        }
        if (nextStop != null && remaining != null && remaining > 1 && alert?.kind !in setOf(AlertKind.PREPARE, AlertKind.ALIGHT_NOW)) {
            alert = GuideAlert(AlertKind.INFO, "$remaining stops to ${step.alightName} • next: $nextStop")
        }
        return events
    }

    // ---------------- helpers ----------------

    private fun advance(manual: Boolean): List<GuideEvent> {
        if (index >= steps.size) return emptyList()
        val finished = steps[index]
        index++
        val wasOnBoard = onBoard
        resetStep()
        if (index >= steps.size) {
            alert = GuideAlert(AlertKind.INFO, "You've arrived at $destination")
            return listOf(GuideEvent.StepChanged(index), GuideEvent.Say("You've arrived at $destination."), GuideEvent.Arrived)
        }
        val next = steps[index]
        onBoard = next.kind == StepKind.RIDE && (wasOnBoard || !manual)
        val lead = when {
            manual -> ""
            finished.kind == StepKind.WAIT -> "You're on board. "
            finished.kind == StepKind.RIDE -> "You've arrived at ${finished.alightName}. "
            else -> ""
        }
        return listOf(GuideEvent.StepChanged(index), GuideEvent.Say(lead + spoken(next)))
    }

    private fun resetStep() {
        minDistance = Double.MAX_VALUE; offPathCount = 0; awayCount = 0; wrongWayWarned = false
        announcedAtWaitPoint = false; reachedWaitPoint = false; fastCount = 0; slowCount = 0
        prepared = false; alightAnnounced = false; maxAlong = 0.0; pending = null; onBoard = false
        alert = null
    }

    private fun reroute(fix: Fix, reason: RerouteReason, minIntervalMs: Long): GuideEvent.Reroute? {
        val last = lastReroute[reason]
        if (last != null && fix.timeMs - last < minIntervalMs) return null
        lastReroute[reason] = fix.timeMs
        markRerouting(reason)
        return GuideEvent.Reroute(fix.point, reason)
    }

    private fun speedOf(fix: Fix): Double {
        fix.speed?.takeIf { it >= 0 }?.let { return it }
        val previous = recent.toList().dropLast(1).lastOrNull() ?: return 0.0
        val seconds = (fix.timeMs - previous.timeMs) / 1000.0
        return if (seconds <= 0) 0.0 else fix.point.distanceToAsDouble(previous.point) / seconds
    }

    private fun placeName(step: GuideStep) = step.instruction.removePrefix("Walk to ").removePrefix("Walk toward ").substringBefore(" (")

    private fun ridePath(step: GuideStep): List<GeoPoint> {
        val known = step.stops.mapNotNull { it.point }
        return if (known.size >= 2) known else step.points
    }

    /** Next stop name and stops left to the drop-off, from the rider's position along the ride. */
    private fun stopProgress(step: GuideStep, at: GeoPoint): Pair<String?, Int?> {
        val path = ridePath(step)
        if (path.size < 2 || step.stops.size < 2) return null to null
        val along = project(at, path)
        val positions = step.stops.mapIndexed { i, stop -> i to stop.point?.let { project(it, path) } }
        val ahead = positions.filter { (_, pos) -> pos == null || pos > along + 50 }.map { it.first }
        // Stops without coordinates keep their order relative to known neighbours.
        val firstAhead = ahead.firstOrNull { i -> positions[i].second != null } ?: return step.stops.last().name to 1
        val passedKnown = positions.count { (_, pos) -> pos != null && pos <= along + 50 }
        val idx = if (passedKnown == 0) 1 else firstAhead
        val remaining = (step.stops.lastIndex - idx + 1).coerceAtLeast(1)
        return step.stops[idx.coerceAtMost(step.stops.lastIndex)].name to remaining
    }

    private fun spoken(step: GuideStep): String = when (step.kind) {
        StepKind.WALK -> "${step.instruction}, ${step.detail.substringBefore(" •")}."
        StepKind.WAIT -> step.wait?.let { "${step.instruction}. Vehicles should be ${it.direction}. ${it.positioning}" } ?: step.instruction
        StepKind.RIDE -> "${step.instruction}. ${step.detail.substringBefore(" •")}. I'll tell you when to get off."
    }
}

/** Distance in metres along [path] of the closest point to [p] (local planar projection). */
internal fun project(p: GeoPoint, path: List<GeoPoint>): Double {
    val k = 111_195.0
    val lonScale = k * cos(Math.toRadians(p.latitude))
    var best = Double.MAX_VALUE
    var bestAlong = 0.0
    var walked = 0.0
    for ((a, b) in path.zipWithNext()) {
        val ax = (a.longitude - p.longitude) * lonScale
        val ay = (a.latitude - p.latitude) * k
        val dx = (b.longitude - a.longitude) * lonScale
        val dy = (b.latitude - a.latitude) * k
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
        val ex = ax + t * dx
        val ey = ay + t * dy
        val dist = ex * ex + ey * ey
        val segment = kotlin.math.sqrt(len2)
        if (dist < best) { best = dist; bestAlong = walked + t * segment }
        walked += segment
    }
    // Past the end of the path: keep counting, so "passed the stop" is measurable.
    return if (bestAlong >= walked - 1) walked + kotlin.math.sqrt(best) else bestAlong
}

