package app.ridecompanion

import android.content.Context
import android.location.Location
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import app.ridecompanion.core.Beacon
import app.ridecompanion.core.BeaconSchedule
import app.ridecompanion.core.Geo
import app.ridecompanion.core.GroupAlert
import app.ridecompanion.core.GroupEvent
import app.ridecompanion.core.GroupEventType
import app.ridecompanion.core.GroupLink
import app.ridecompanion.core.GroupState
import app.ridecompanion.core.GroupWatch
import app.ridecompanion.core.Heat
import app.ridecompanion.core.Rider
import app.ridecompanion.core.RiderView
import app.ridecompanion.core.Speaker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.roundToInt

/** What the panel shows for the group: the code, the other riders (nearest first), whether I have a fix, my SOS. */
data class GroupPanelState(
    val code: String,
    val riders: List<RiderView>,
    val hasFix: Boolean,
    val mySos: GroupEvent?,
)

/** Something that opens the panel by itself. */
sealed interface GroupPrompt {
    val rider: Rider
    val lat: Double
    val lng: Double
    val distanceM: Double?
    val arrowDeg: Float?
    val spoken: String

    data class Stopped(
        override val rider: Rider, override val lat: Double, override val lng: Double, override val distanceM: Double?,
        override val arrowDeg: Float?, override val spoken: String, val minutes: Int,
    ) : GroupPrompt

    data class Behind(
        override val rider: Rider, override val lat: Double, override val lng: Double, override val distanceM: Double?,
        override val arrowDeg: Float?, override val spoken: String,
    ) : GroupPrompt

    data class Regroup(
        override val rider: Rider, override val lat: Double, override val lng: Double, override val distanceM: Double?,
        override val arrowDeg: Float?, override val spoken: String, val ahead: Boolean, val event: GroupEvent,
    ) : GroupPrompt

    data class Sos(
        override val rider: Rider, override val lat: Double, override val lng: Double, override val distanceM: Double?,
        override val arrowDeg: Float?, override val spoken: String, val event: GroupEvent,
    ) : GroupPrompt
}

/**
 * The group side of a ride, run by [RideService]: sends this phone's beacon on the agreed schedule, works out where
 * everyone is, raises alerts (spoken through the helmet) and hands the panel what to show.
 */
class GroupRide(
    private val context: Context,
    private val link: GroupLink,
    private val speaker: Speaker,
) {
    private val watch = GroupWatch()
    private val handler = Handler(Looper.getMainLooper())
    private val power = context.getSystemService(PowerManager::class.java)

    private val _panel = MutableStateFlow<GroupPanelState?>(null)
    val panel: StateFlow<GroupPanelState?> = _panel

    private val _prompt = MutableStateFlow<GroupPrompt?>(null)
    val prompt: StateFlow<GroupPrompt?> = _prompt

    private var state: GroupState? = null
    private var me: Beacon? = null
    private var lastSent: Beacon? = null
    private var movingAt = 0L
    private var battery: Int? = null
    private var lastRefresh = 0L
    /** SOS / regroup already raised on this phone, kept across ride restarts so they don't pop up again. */
    private val seenPrefs = context.getSharedPreferences("group_seen", Context.MODE_PRIVATE)
    private val seenEvents: MutableSet<String> = seenPrefs.getStringSet(SEEN, emptySet()).orEmpty().toMutableSet()
    private var sosRepeats = 0

    /** An SOS is said again until the rider acts on it. */
    private val repeatSos = object : Runnable {
        override fun run() {
            val sos = _prompt.value as? GroupPrompt.Sos ?: return
            if (sosRepeats++ >= SOS_REPEATS) return
            speaker.say(sos.spoken)
            handler.postDelayed(this, SOS_REPEAT_MS)
        }
    }

    fun onBattery(percent: Int?) { battery = percent }

    fun onState(s: GroupState?) {
        state = s
        if (s == null) {
            _panel.value = null
            dismiss()
            lastSent = null
            return
        }
        // The rider who sent an SOS cancelled it.
        (_prompt.value as? GroupPrompt.Sos)?.let { sos -> if (s.events.none { it.id == sos.event.id }) dismiss() }
        val local = withMe(s)
        val now = System.currentTimeMillis()
        // Forget events that are gone (cancelled, group ended) so the list stays small.
        val live = s.events.mapTo(mutableSetOf()) { it.id }
        var changed = seenEvents.retainAll(live)
        for (e in s.events) {
            if (e.fromId == s.myId || !seenEvents.add(e.id)) continue
            changed = true
            if (now - e.timeMs > EVENT_FRESH_MS) continue
            val from = s.riders[e.fromId] ?: continue
            raise(eventPrompt(local, e, from))
        }
        if (changed) seenPrefs.edit().putStringSet(SEEN, seenEvents.toSet()).apply()
        for (alert in watch.newAlerts(local, now)) {
            val rider = s.riders[alert.riderId] ?: continue
            raise(alertPrompt(local, alert, rider))
        }
        refreshPanel(local)
        // A fresh join: send where we are straight away.
        if (lastSent == null) me?.let { send(it) }
    }

    fun onFix(location: Location) {
        val speed = if (location.hasSpeed()) (location.speed * 3.6f).roundToInt() else 0
        val time = location.time.takeIf { it > 0 } ?: System.currentTimeMillis()
        if (speed >= BeaconSchedule.MOVING_KMH || movingAt == 0L) movingAt = time
        val heading = if (location.hasBearing() && speed >= BeaconSchedule.MOVING_KMH) location.bearing else me?.headingDeg
        val beacon = Beacon(location.latitude, location.longitude, speed, heading, time, movingAt)
        me = beacon
        val s = state ?: return
        val low = (battery ?: 100) < LOW_BATTERY
        if (BeaconSchedule.shouldSend(lastSent, beacon, heat(), low)) send(beacon)
        // The arrows follow my own movement; no need to redraw every second.
        val t = SystemClock.uptimeMillis()
        if (t - lastRefresh >= REFRESH_MS) refreshPanel(withMe(s))
    }

    private fun send(beacon: Beacon) {
        link.sendBeacon(beacon)
        lastSent = beacon
    }

    /** SOS: everyone in the group, straight away. Returns false without a position. */
    fun sendSos(): Boolean {
        val here = me ?: lastSent ?: return false
        link.sendEvent(GroupEventType.SOS, here.lat, here.lng)
        speaker.say(context.getString(R.string.say_sos_sent))
        return true
    }

    fun cancelSos() {
        val sos = _panel.value?.mySos ?: return
        link.cancelEvent(sos.id)
        speaker.say(context.getString(R.string.say_sos_cancelled))
    }

    fun sendRegroup(): Boolean {
        val here = me ?: lastSent ?: return false
        link.sendEvent(GroupEventType.REGROUP, here.lat, here.lng)
        speaker.say(context.getString(R.string.regroup_sent))
        return true
    }

    fun dismiss() {
        handler.removeCallbacks(repeatSos)
        _prompt.value = null
    }

    fun stop() {
        handler.removeCallbacks(repeatSos)
    }

    private fun raise(p: GroupPrompt) {
        speaker.say(p.spoken)
        // An open SOS is never replaced by a lesser alert (that one is still spoken).
        if (_prompt.value is GroupPrompt.Sos && p !is GroupPrompt.Sos) return
        handler.removeCallbacks(repeatSos)
        _prompt.value = p
        if (p is GroupPrompt.Sos) {
            sosRepeats = 0
            handler.postDelayed(repeatSos, SOS_REPEAT_MS)
        }
    }

    private fun refreshPanel(s: GroupState) {
        lastRefresh = SystemClock.uptimeMillis()
        _panel.value = GroupPanelState(
            code = s.code,
            riders = watch.views(s, System.currentTimeMillis()),
            hasFix = me != null,
            mySos = s.events.lastOrNull { it.fromId == s.myId && it.type == GroupEventType.SOS },
        )
    }

    /** The group as stored, with my own latest fix instead of the last one sent (up to 30 s old). */
    private fun withMe(s: GroupState): GroupState {
        val mine = me ?: return s
        return s.copy(beacons = s.beacons + (s.myId to mine))
    }

    private fun eventPrompt(s: GroupState, e: GroupEvent, from: Rider): GroupPrompt {
        val mine = s.beacons[s.myId]
        val distance = mine?.let { Geo.distanceM(it.lat, it.lng, e.lat, e.lng) }
        val arrow = mine?.let { Geo.relativeDeg(Geo.bearingDeg(it.lat, it.lng, e.lat, e.lng), it.headingDeg) }
        val far = distance?.let(::spokenDistance) ?: ""
        return when (e.type) {
            GroupEventType.SOS -> GroupPrompt.Sos(from, e.lat, e.lng, distance, arrow, context.getString(R.string.say_sos, from.name, far), e)
            GroupEventType.REGROUP -> {
                // Ahead when it's roughly in front of me (within 90 degrees of my heading).
                val ahead = arrow == null || arrow < 90f || arrow > 270f
                val said = context.getString(if (ahead) R.string.say_regroup else R.string.say_regroup_behind, from.name, far)
                GroupPrompt.Regroup(from, e.lat, e.lng, distance, arrow, said, ahead, e)
            }
        }
    }

    private fun alertPrompt(s: GroupState, alert: GroupAlert, rider: Rider): GroupPrompt {
        val b = s.beacons.getValue(rider.id)
        val view = watch.views(s, System.currentTimeMillis()).firstOrNull { it.rider.id == rider.id }
        val distance = view?.distanceM
        val far = distance?.let(::spokenDistance) ?: ""
        return when (alert) {
            is GroupAlert.Stopped -> GroupPrompt.Stopped(
                rider, b.lat, b.lng, distance, view?.arrowDeg, context.getString(R.string.say_stopped, rider.name, far),
                minutes = (alert.stoppedMs / 60_000).toInt().coerceAtLeast(1),
            )
            is GroupAlert.FellBehind -> GroupPrompt.Behind(
                rider, b.lat, b.lng, distance, view?.arrowDeg, context.getString(R.string.say_behind, rider.name, far),
            )
        }
    }

    private fun spokenDistance(m: Double): String = when {
        m < 1000 -> context.getString(R.string.say_m, ((m / 100).roundToInt() * 100).coerceAtLeast(100))
        m < 1500 -> context.getString(R.string.say_one_km)
        else -> context.getString(R.string.say_km, (m / 1000).roundToInt())
    }

    private fun heat(): Heat {
        if (Build.VERSION.SDK_INT < 29) return Heat.NORMAL
        return when (power.currentThermalStatus) {
            in PowerManager.THERMAL_STATUS_SEVERE..Int.MAX_VALUE -> Heat.HOT
            PowerManager.THERMAL_STATUS_MODERATE -> Heat.WARM
            else -> Heat.NORMAL
        }
    }

    private companion object {
        const val SEEN = "seen_events"
        const val LOW_BATTERY = 20
        const val REFRESH_MS = 2_000L
        const val SOS_REPEAT_MS = 20_000L
        const val SOS_REPEATS = 8
        /** Events older than this are history (joined late, or a restart): not raised again. */
        const val EVENT_FRESH_MS = 30 * 60_000L
    }
}
