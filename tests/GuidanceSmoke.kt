import com.onthego.qc.data.commute.NamedStop
import com.onthego.qc.data.commute.RouteLeg
import com.onthego.qc.data.commute.RouteOption
import com.onthego.qc.data.commute.TravelMode
import com.onthego.qc.data.guidance.*
import org.osmdroid.util.GeoPoint

// Simulated trip heading north along one avenue: walk 300 m, wait, ride 3 stops, walk to campus.
private val A = GeoPoint(14.6000, 121.0400)
private val B = GeoPoint(14.6027, 121.0400)   // boarding stop (~300 m north of A)
private val C = GeoPoint(14.6117, 121.0400)   // intermediate stop (~1 km)
private val D = GeoPoint(14.6207, 121.0400)   // drop-off (~1 km)
private val CAMPUS = GeoPoint(14.6207, 121.0425) // ~270 m east of D

private fun north(from: GeoPoint, metres: Double) = GeoPoint(from.latitude + metres / 111_195.0, from.longitude)
private fun east(from: GeoPoint, metres: Double) = GeoPoint(from.latitude, from.longitude + metres / (111_195.0 * Math.cos(Math.toRadians(from.latitude))))

private fun option() = RouteOption(
    "T", TravelMode.JEEPNEY, "Test jeep", 30, 1500, 570.0,
    listOf(
        RouteLeg(TravelMode.WALK, "Walk toward Stop B", "300 m", listOf(A, B), 300.0, 230.0),
        RouteLeg(TravelMode.JEEPNEY, "Look for Jeep X near Stop B; alight near Stop D", "", listOf(B, C, D), 2000.0, 900.0,
            schematic = true, waitSeconds = 300.0,
            stops = listOf(NamedStop("Stop B", B), NamedStop("Stop C", C), NamedStop("Stop D", D)), towards = "Terminal North"),
        RouteLeg(TravelMode.WALK, "Walk to CIIT Interweave", "270 m", listOf(D, CAMPUS), 270.0, 210.0),
    ),
    emptyList(), true, emptySet(),
)

fun main() {
    var checks = 0
    fun check(condition: Boolean, label: String) { require(condition) { "FAILED: $label" }; checks++ }
    var t = 0L
    fun fix(p: GeoPoint, speed: Double, acc: Double = 8.0) = Fix(p, acc, speed, run { t += 5_000; t })

    // ---- Step building: explicit waiting point with direction and side of road.
    val steps = buildGuideSteps(option(), "CIIT Interweave")
    check(steps.map { it.kind } == listOf(StepKind.WALK, StepKind.WAIT, StepKind.RIDE, StepKind.WALK), "walk/wait/ride/walk")
    val wait = steps[1].wait!!
    check(wait.direction.contains("heading north") && wait.direction.contains("Stop C"), "direction: ${wait.direction}")
    check(wait.positioning.contains("keep right"), "side of road hint")
    check(wait.lookFor.contains("Terminal North") && wait.radiusMetres == 100.0, "signboard + zone")
    check(steps[2].alightName == "Stop D" && steps[2].target == D, "ride target is drop-off")
    check(compassWord(bearing(A, east(A, 100.0))) == "east" && compassWord(bearing(A, north(A, 100.0))) == "north", "compass")

    // ---- Happy path: auto advance through every step, boarding and alighting detected from GPS.
    var engine = GuidanceEngine(steps, "CIIT Interweave")
    check(engine.start().single() is GuideEvent.Say, "first instruction spoken")
    var p = A
    repeat(4) { p = north(p, 60.0); engine.onFix(fix(p, 1.3)) }
    var events = engine.onFix(fix(B, 1.2))
    check(engine.index == 1 && events.any { it is GuideEvent.StepChanged }, "arrived at waiting point → WAIT")
    events = engine.onFix(fix(B, 0.0))
    check(events.any { it is GuideEvent.Say && it.text.contains("waiting point") }, "announced at waiting point")
    engine.onFix(fix(north(B, 40.0), 8.0))
    events = engine.onFix(fix(north(B, 80.0), 8.0))
    check(engine.index == 2 && events.any { it is GuideEvent.Say && it.text.startsWith("You're on board") }, "boarding detected")
    p = north(B, 80.0)
    val spoken = mutableListOf<String>()
    while (p.distanceToAsDouble(D) > 150) {
        p = north(p, 100.0)
        engine.onFix(fix(p, 9.0)).filterIsInstance<GuideEvent.Say>().forEach { spoken += it.text }
        val snap = engine.snapshot()
        if (p.distanceToAsDouble(C) > 200 && p.latitude < C.latitude) check(snap.nextStop == "Stop C" && snap.stopsRemaining == 2, "stop countdown before C: ${snap.nextStop} ${snap.stopsRemaining}")
    }
    check(spoken.any { it.contains("coming up") }, "prepare-to-alight prompt")
    check(spoken.any { it.startsWith("Get off now") }, "alight-now prompt")
    engine.onFix(fix(D, 0.5))
    events = engine.onFix(fix(D, 0.3))
    check(engine.index == 3 && events.any { it is GuideEvent.Say && it.text.contains("arrived at Stop D") }, "alighting detected")
    events = engine.onFix(fix(CAMPUS, 1.0))
    check(engine.arrived && events.contains(GuideEvent.Arrived), "arrived at campus")

    // ---- Wrong way while walking → warning, then reroute.
    engine = GuidanceEngine(steps, "CIIT Interweave"); t = 0
    p = north(A, 60.0)
    engine.onFix(fix(p, 1.3))
    val wrong = mutableListOf<GuideEvent>()
    repeat(6) { p = north(p, -45.0); wrong += engine.onFix(fix(p, 1.4)) }
    check(wrong.any { it is GuideEvent.Say && it.text.contains("wrong way") }, "wrong-way warning")
    repeat(4) { p = north(p, -45.0); wrong += engine.onFix(fix(p, 1.4)) }
    check(wrong.any { it is GuideEvent.Reroute && it.reason == RerouteReason.WRONG_WAY }, "wrong-way reroute")
    check(engine.snapshot().alert?.kind == AlertKind.REROUTING, "rerouting alert")

    // ---- Off the walking path → reroute; then path replaced.
    engine = GuidanceEngine(steps, "CIIT Interweave"); t = 0
    val off = (1..3).flatMap { engine.onFix(fix(east(north(A, 100.0), 120.0), 1.2)) }
    check(off.any { it is GuideEvent.Reroute && it.reason == RerouteReason.OFF_PATH }, "off-path reroute")
    val replaced = engine.replaceCurrentWalk(listOf(east(north(A, 100.0), 120.0), B), 260.0, 200.0)
    check(replaced.any { it is GuideEvent.StepChanged } && engine.steps[0].metres == 260.0, "walking path replaced")

    // ---- Missed the drop-off → alert, then reroute once the rider is off the vehicle.
    engine = GuidanceEngine(steps, "CIIT Interweave"); t = 0
    engine.confirm(); engine.confirm() // at RIDE
    check(engine.index == 2, "manual confirm reaches ride")
    p = C
    val missed = mutableListOf<GuideEvent>()
    while (p.latitude < D.latitude + 0.0075) { p = north(p, 150.0); missed += engine.onFix(fix(p, 10.0)) }
    check(missed.any { it is GuideEvent.Say && it.text.contains("passed Stop D") }, "missed-stop warning")
    check(engine.snapshot().alert?.kind == AlertKind.MISSED_STOP, "missed-stop alert")
    check(missed.none { it is GuideEvent.Reroute }, "no reroute while still riding")
    engine.onFix(fix(p, 0.5))
    val after = engine.onFix(fix(p, 0.4))
    check(after.any { it is GuideEvent.Reroute && it.reason == RerouteReason.MISSED_STOP }, "reroute after alighting")
    val fresh = buildGuideSteps(option(), "CIIT Interweave").takeLast(1)
    check(engine.replaceRemaining(fresh, "Walk, 6 min").any { it is GuideEvent.Say && it.text.contains("New route") }, "route replaced")
    check(engine.index == 2 && engine.steps.size == 3, "remaining steps replaced")

    // ---- Boarded the wrong direction.
    engine = GuidanceEngine(steps, "CIIT Interweave"); t = 0
    engine.confirm()
    engine.onFix(fix(north(B, -30.0), 8.0)); engine.onFix(fix(north(B, -80.0), 8.0)) // boards, heading south
    check(engine.index == 2, "boarding detected (any direction)")
    p = north(B, -80.0)
    val opposite = mutableListOf<GuideEvent>()
    repeat(6) { p = north(p, -120.0); opposite += engine.onFix(fix(p, 9.0)) }
    check(opposite.any { it is GuideEvent.Say && it.text.contains("wrong way") }, "wrong-direction warning")
    opposite += engine.onFix(fix(p, 0.5)); opposite += engine.onFix(fix(p, 0.5))
    check(opposite.any { it is GuideEvent.Reroute && it.reason == RerouteReason.WRONG_DIRECTION }, "wrong-direction reroute")

    // ---- Left the waiting point without boarding.
    engine = GuidanceEngine(steps, "CIIT Interweave"); t = 0
    engine.confirm()
    engine.onFix(fix(B, 0.0))
    p = B
    val left = mutableListOf<GuideEvent>()
    repeat(8) { p = east(p, 55.0); left += engine.onFix(fix(p, 1.3)) }
    check(left.any { it is GuideEvent.Reroute && it.reason == RerouteReason.LEFT_WAIT_POINT }, "left waiting point")

    // ---- Poor GPS is ignored for decisions.
    engine = GuidanceEngine(steps, "CIIT Interweave"); t = 0
    check(engine.onFix(fix(B, 1.0, acc = 120.0)).isEmpty() && engine.index == 0, "inaccurate fix ignored")

    println("$checks guidance checks passed")
}
