package com.onthego.qc.guidance

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.onthego.qc.MainActivity
import com.onthego.qc.R
import com.onthego.qc.data.commute.distanceLabel
import com.onthego.qc.data.guidance.Fix
import com.onthego.qc.data.guidance.GuideEvent
import com.onthego.qc.data.guidance.GuidanceEngine
import com.onthego.qc.data.guidance.RerouteReason
import com.onthego.qc.data.guidance.StepKind
import com.onthego.qc.data.guidance.buildGuideSteps
import com.onthego.qc.presentation.commute.CommutePlanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.osmdroid.util.GeoPoint

/**
 * Foreground service that runs a guided trip: GPS, the guidance engine, spoken prompts, rerouting
 * and a lock-screen notification. It keeps working with the screen off, the phone locked or
 * another app open. (Nothing can run while the phone is powered off.)
 */
class GuidanceService : Service(), LocationListener, GuidanceController {
    companion object {
        const val ACTION_START = "com.onthego.qc.guidance.START"
        const val ACTION_CONFIRM = "com.onthego.qc.guidance.CONFIRM"
        const val ACTION_REPEAT = "com.onthego.qc.guidance.REPEAT"
        const val ACTION_END = "com.onthego.qc.guidance.END"
        const val EXTRA_OPEN_GUIDANCE = "open_guidance"
        private const val CHANNEL = "guidance"
        private const val NOTIFICATION_ID = 7301
        /**
         * Full re-plans are limited to protect the routing quota: each uses up to 12 walking-path
         * requests; with the first search that stays under the backend's 120 per device per hour.
         */
        private const val REPLAN_INTERVAL_MS = 90_000L
        private const val MAX_REPLANS = 4
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var store: GuidanceStore
    private lateinit var voice: VoiceGuide
    private val planner by lazy { CommutePlanner(application as Application) }
    private var engine: GuidanceEngine? = null
    private var trip: GuidanceTrip? = null
    private var gps = GpsState.Waiting
    private var position: Location? = null
    private var rerouting = false
    private var lastReplan = 0L
    private var replans = 0
    private var wakeLock: PowerManager.WakeLock? = null
    private var listening = false
    private var watchdogStarted = false
    private var shownNotification = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        store = GuidanceStore(this)
        voice = VoiceGuide(this)
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Trip guidance", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Current step while OnTheGo guides your trip"
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            })
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CONFIRM -> { confirm(); return START_STICKY }
            ACTION_REPEAT -> { repeat(); return START_STICKY }
            ACTION_END -> { end(); return START_NOT_STICKY }
        }
        // ACTION_START from the app, or a null intent when Android restarts a sticky service.
        val fresh = GuidanceSession.pendingStart
        GuidanceSession.pendingStart = null
        val restored = if (fresh == null) store.load() else null
        val steps = fresh?.first ?: restored?.steps
        val nextTrip = fresh?.second ?: restored?.trip
        if (steps.isNullOrEmpty() || nextTrip == null) {
            if (engine == null) { stopSelf(); return START_NOT_STICKY }
            return START_STICKY
        }
        trip = nextTrip
        engine = GuidanceEngine(steps, nextTrip.campus.title).also { e -> restored?.let { e.resumeAt(it.index) } }
        voice.enabled = restored?.voiceOn ?: voice.enabled
        replans = 0
        startInForeground()
        GuidanceSession.controller = this
        acquireWakeLock()
        startLocation()
        startWatchdog()
        handle(if (restored != null) listOf(GuideEvent.Say("Resuming guidance.")) + engine!!.repeat() else engine!!.start())
        return START_STICKY
    }

    private fun startInForeground() {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), type)
    }

    // ---------------- location ----------------

    @SuppressLint("MissingPermission")
    private fun startLocation() {
        val manager = getSystemService(LOCATION_SERVICE) as LocationManager
        if (listening) runCatching { manager.removeUpdates(this) }
        listening = false
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) { gps = GpsState.NoPermission; publish(); return }
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { (it != LocationManager.GPS_PROVIDER || fine) && runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
        if (providers.isEmpty()) { gps = GpsState.ProvidersOff; publish(); return }
        for (provider in providers) {
            val interval = if (provider == LocationManager.GPS_PROVIDER) 2_000L else 5_000L
            if (runCatching { manager.requestLocationUpdates(provider, interval, 0f, this, Looper.getMainLooper()) }.isSuccess) listening = true
        }
        gps = if (listening) GpsState.Waiting else GpsState.Lost
        publish()
    }

    override fun onLocationChanged(location: Location) {
        val ageMs = (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000L
        if (ageMs !in 0..30_000L) return
        // Prefer GPS; ignore a much less accurate network fix that arrives right after a good one.
        val previous = position
        if (previous != null && location.provider != previous.provider && previous.hasAccuracy() && location.hasAccuracy() &&
            location.accuracy > previous.accuracy * 2 && (location.time - previous.time) < 10_000) return
        position = location
        gps = GpsState.Live
        val e = engine ?: return
        val fix = Fix(
            GeoPoint(location.latitude, location.longitude),
            if (location.hasAccuracy()) location.accuracy.toDouble() else 50.0,
            if (location.hasSpeed()) location.speed.toDouble() else null,
            SystemClock.elapsedRealtime(),
        )
        handle(e.onFix(fix))
    }

    override fun onProviderEnabled(provider: String) { startLocation() }
    override fun onProviderDisabled(provider: String) { startLocation() }
    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

    /** Marks GPS as lost when no fix arrives for 30 s (tunnels, underground stations). */
    private fun startWatchdog() {
        if (watchdogStarted) return
        watchdogStarted = true
        scope.launch {
            while (true) {
                delay(10_000)
                val last = position ?: continue
                val age = (SystemClock.elapsedRealtimeNanos() - last.elapsedRealtimeNanos) / 1_000_000L
                if (age > 30_000 && gps == GpsState.Live) { gps = GpsState.Lost; publish() }
            }
        }
    }

    // ---------------- events ----------------

    private fun handle(events: List<GuideEvent>) {
        for (event in events) when (event) {
            is GuideEvent.Say -> voice.say(event.text, event.urgent)
            is GuideEvent.StepChanged -> save()
            is GuideEvent.Reroute -> reroute(event.from, event.reason)
            GuideEvent.Arrived -> scope.launch {
                save(); publish()
                delay(20_000)
                end()
            }
        }
        publish()
    }

    private fun reroute(from: GeoPoint, reason: RerouteReason) {
        val e = engine ?: return
        val t = trip ?: return
        if (rerouting) return
        rerouting = true
        publish()
        scope.launch {
            try {
                val step = e.steps.getOrNull(e.index)
                // Off the walking path: a new walking path to the same target is enough (1 request).
                if ((reason == RerouteReason.OFF_PATH || reason == RerouteReason.WRONG_WAY) && step?.kind == StepKind.WALK) {
                    val target = step.target
                    val path = target?.let { planner.walk(from, it) }
                    if (path != null) { handle(e.replaceCurrentWalk(path.points, path.metres, path.seconds)); return@launch }
                }
                val now = SystemClock.elapsedRealtime()
                if (replans >= MAX_REPLANS || (lastReplan != 0L && now - lastReplan < REPLAN_INTERVAL_MS)) {
                    handle(e.rerouteFailed("I can't plan a new route again just yet. Follow the map, or head toward ${t.campus.title}."))
                    return@launch
                }
                lastReplan = now
                replans++
                val option = planner.bestGuidedRoute(from, t.campus, t.end, t.ranking, t.maxWalkingMetres)
                if (option == null) {
                    handle(e.rerouteFailed("I couldn't find a new route from here. Check the map, or head toward ${t.campus.title}."))
                } else {
                    trip = t.copy(title = option.title)
                    handle(e.replaceRemaining(buildGuideSteps(option, t.campus.title), "${option.title}, about ${option.minutes} minutes"))
                }
            } finally {
                rerouting = false
                save()
                publish()
            }
        }
    }

    // ---------------- controller ----------------

    override fun confirm() { engine?.let { handle(it.confirm()) } }
    override fun back() { engine?.let { handle(it.back()) } }
    override fun repeat() { engine?.let { handle(it.repeat()) } }
    override fun setVoice(on: Boolean) {
        voice.enabled = on
        if (!on) voice.stop()
        save(); publish()
    }

    override fun end() {
        store.clear()
        GuidanceSession.publish(null)
        if (GuidanceSession.controller === this) GuidanceSession.controller = null
        engine = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (listening) runCatching { (getSystemService(LOCATION_SERVICE) as LocationManager).removeUpdates(this) }
        voice.shutdown()
        wakeLock?.takeIf { it.isHeld }?.release()
        scope.cancel()
        if (GuidanceSession.controller === this) GuidanceSession.controller = null
        super.onDestroy()
    }

    // ---------------- state, notification ----------------

    private fun save() {
        val e = engine ?: return
        val t = trip ?: return
        if (e.arrived) store.clear() else store.save(e.steps, e.index, t, voice.enabled)
    }

    private fun publish() {
        val e = engine ?: return
        val t = trip ?: return
        val fix = position
        GuidanceSession.publish(
            GuidanceUiState(
                t, e.steps, e.snapshot(), gps,
                fix?.let { GeoPoint(it.latitude, it.longitude) }, fix?.takeIf { it.hasAccuracy() }?.accuracy,
                voice.enabled, rerouting,
            )
        )
        // Only re-post the notification when what it says changes (fixes arrive every 2 s).
        val snapshot = e.snapshot()
        val key = "${snapshot.index}|${snapshot.alert?.message}|${snapshot.stopsRemaining}|${snapshot.distanceToTarget?.div(50)?.toInt()}|$gps|${snapshot.arrived}"
        if (key != shownNotification) {
            shownNotification = key
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID, notification())
        }
    }

    private fun notification(): android.app.Notification {
        val e = engine
        val snapshot = e?.snapshot()
        val step = snapshot?.step
        val title = when {
            snapshot?.arrived == true -> "You've arrived"
            step != null -> step.instruction
            else -> "Starting guidance…"
        }
        val text = listOfNotNull(
            snapshot?.alert?.message,
            when (step?.kind) {
                StepKind.RIDE -> snapshot.stopsRemaining?.let { "$it ${if (it == 1) "stop" else "stops"} to ${step.alightName}" }
                StepKind.WAIT -> step.wait?.direction
                else -> snapshot?.distanceToTarget?.let { "${distanceLabel(it)} to go" }
            },
            if (gps == GpsState.Lost) "GPS signal lost" else null,
        ).distinct().joinToString(" • ")
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).putExtra(EXTRA_OPEN_GUIDANCE, true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        fun action(name: String, code: Int) = PendingIntent.getService(this, code, Intent(this, GuidanceService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(text.ifBlank { trip?.campus?.title ?: "OnTheGo" })
            .setStyle(NotificationCompat.BigTextStyle().bigText(text.ifBlank { trip?.campus?.title ?: "OnTheGo" }))
            .setSubText(e?.let { if (it.arrived) null else "Step ${it.index + 1} of ${it.steps.size}" })
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, "Repeat", action(ACTION_REPEAT, 1))
            .addAction(0, "Step done", action(ACTION_CONFIRM, 2))
            .addAction(0, "End trip", action(ACTION_END, 3))
            .build()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        // Keeps the CPU awake between GPS fixes so prompts are spoken on time with the screen off.
        // Released when the trip ends; capped at 4 hours as a safety net.
        wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OnTheGo:guidance")
            .apply { acquire(4 * 60 * 60 * 1000L) }
    }
}
