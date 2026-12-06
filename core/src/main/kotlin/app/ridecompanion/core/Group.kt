package app.ridecompanion.core

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/*
 * Group riding (Phase 4): riders share a live location "beacon" through a group they join by code.
 * Everything here is plain Kotlin; the transport (Firebase today, LoRa later) sits behind [GroupLink].
 */

/** The rider as their group sees them. [phone] is null unless they chose to share it. */
data class RiderProfile(val name: String, val phone: String?)

/** One rider in a group. [id] is the transport's anonymous ID for that phone. */
data class Rider(val id: String, val name: String, val phone: String?)

/**
 * A rider's latest position. [timeMs] is the fix time (GPS-derived UTC), [movingAtMs] the last time they were moving,
 * so other phones can tell how long they have been stopped without keeping a history.
 */
data class Beacon(
    val lat: Double,
    val lng: Double,
    val speedKmh: Int,
    val headingDeg: Float?,
    val timeMs: Long,
    val movingAtMs: Long,
)

enum class GroupEventType { SOS, REGROUP }

/** Something one rider sends to everyone: help needed, or "regroup here". */
data class GroupEvent(
    val id: String,
    val type: GroupEventType,
    val fromId: String,
    val lat: Double,
    val lng: Double,
    val timeMs: Long,
)

/** Everything a phone knows about its group right now. */
data class GroupState(
    val code: String,
    val leadId: String,
    val myId: String,
    val expiresAtMs: Long,
    val riders: Map<String, Rider>,
    val beacons: Map<String, Beacon>,
    val events: List<GroupEvent>,
) {
    val isLead: Boolean get() = myId == leadId
    val others: List<Rider> get() = riders.values.filter { it.id != myId }
}

sealed interface JoinResult {
    data class Joined(val code: String) : JoinResult
    data object NoSuchGroup : JoinResult
    data object Expired : JoinResult
    data class Failed(val reason: String) : JoinResult
}

/** The transport between riders' phones. */
interface GroupLink {
    /** The group this phone is in, or null. */
    val state: kotlinx.coroutines.flow.StateFlow<GroupState?>

    /** Starts a new group led by this phone; returns its code, or null when offline / refused. */
    suspend fun create(me: RiderProfile): String?
    suspend fun join(code: String, me: RiderProfile): JoinResult

    /** Rejoins a group this phone was already in (after a restart). */
    fun resume(code: String)

    /** Updates this rider's name / number in the current group. */
    fun updateProfile(me: RiderProfile)
    fun sendBeacon(beacon: Beacon)
    fun sendEvent(type: GroupEventType, lat: Double, lng: Double)
    fun cancelEvent(id: String)

    /** Leaves the group (the lead's leaving ends it for everyone). */
    fun leave()
}

/** Group codes: 6 letters and digits, without look-alikes (0/O, 1/I/L), so they can be read out at a meetup. */
object GroupCode {
    const val LENGTH = 6
    private const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

    fun generate(random: Random = Random.Default): String =
        (1..LENGTH).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")

    /** What the rider typed, cleaned up: upper case, spaces and dashes dropped. */
    fun normalize(input: String): String = input.uppercase().filter { it.isLetterOrDigit() }

    fun isValid(code: String): Boolean = code.length == LENGTH && code.all { it in ALPHABET }
}

object Geo {
    private const val EARTH_M = 6_371_000.0

    fun distanceM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = rad(lat2 - lat1)
        val dLng = rad(lng2 - lng1)
        val a = sin(dLat / 2).let { it * it } + cos(rad(lat1)) * cos(rad(lat2)) * sin(dLng / 2).let { it * it }
        return 2 * EARTH_M * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    /** Compass bearing from the first point to the second, 0..360 (0 = north). */
    fun bearingDeg(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Float {
        val y = sin(rad(lng2 - lng1)) * cos(rad(lat2))
        val x = cos(rad(lat1)) * sin(rad(lat2)) - sin(rad(lat1)) * cos(rad(lat2)) * cos(rad(lng2 - lng1))
        return ((atan2(y, x) * 180 / PI + 360) % 360).toFloat()
    }

    /** Direction to turn an arrow so it points at a rider, relative to where I'm heading (0 = straight ahead). */
    fun relativeDeg(bearing: Float, myHeading: Float?): Float = ((bearing - (myHeading ?: 0f)) % 360 + 360) % 360

    /** "400 m", "1.2 km", "12 km". */
    fun formatDistance(meters: Double): String = when {
        meters < 1000 -> "${((meters / 50).roundToInt() * 50).coerceAtLeast(50)} m"
        meters < 10_000 -> String.format(java.util.Locale.ROOT, "%.1f km", meters / 1000)
        else -> "${(meters / 1000).roundToInt()} km"
    }

    private fun rad(deg: Double) = deg * PI / 180
}

/** How warm the phone says it is (Android's thermal status, collapsed). */
enum class Heat { NORMAL, WARM, HOT }

/**
 * When to send the next beacon. Agreed on 6 Dec 2026: every 100 m moved, no faster than every 5 s and at least every
 * 30 s; once a minute when stopped; slower when the phone runs hot or the battery is low. SOS and regroup never wait.
 */
object BeaconSchedule {
    const val MIN_INTERVAL_MS = 5_000L
    const val MAX_INTERVAL_MS = 30_000L
    const val STOPPED_INTERVAL_MS = 60_000L
    const val MOVE_M = 100.0
    const val MOVING_KMH = 5

    fun intervalFloorMs(heat: Heat, lowBattery: Boolean): Long = when {
        heat == Heat.HOT -> 60_000L
        heat == Heat.WARM || lowBattery -> 30_000L
        else -> MIN_INTERVAL_MS
    }

    fun shouldSend(last: Beacon?, next: Beacon, heat: Heat = Heat.NORMAL, lowBattery: Boolean = false): Boolean {
        if (last == null) return true
        val elapsed = next.timeMs - last.timeMs
        if (elapsed < intervalFloorMs(heat, lowBattery)) return false
        if (next.speedKmh < MOVING_KMH) return elapsed >= STOPPED_INTERVAL_MS
        if (elapsed >= MAX_INTERVAL_MS) return true
        return Geo.distanceM(last.lat, last.lng, next.lat, next.lng) >= MOVE_M
    }
}

/** What the panel shows for one other rider. */
data class RiderView(
    val rider: Rider,
    val distanceM: Double?,
    /** Arrow angle relative to my heading, or null without a position. */
    val arrowDeg: Float?,
    val ahead: Boolean,
    val speedKmh: Int?,
    val stoppedMs: Long,
    val seenAgoMs: Long?,
    val isLead: Boolean,
    val alert: Boolean,
)

sealed interface GroupAlert {
    val riderId: String
    data class FellBehind(override val riderId: String, val distanceM: Double) : GroupAlert
    data class Stopped(override val riderId: String, val stoppedMs: Long, val distanceM: Double) : GroupAlert
}

/**
 * Works out distances, arrows and alerts from the beacons. Stateful only to raise each alert once per episode:
 * an alert fires when its condition starts and can fire again once the condition has cleared.
 */
class GroupWatch(
    private val behindM: Double = 2_000.0,
    private val behindClearM: Double = 1_500.0,
    private val stoppedMs: Long = 120_000L,
    /** A stopped rider this close to me is just stopped with me (fuel, chai), not left behind. */
    private val stoppedNearM: Double = 500.0,
) {
    private val raised = mutableSetOf<String>()

    fun views(state: GroupState, nowMs: Long): List<RiderView> {
        val me = state.beacons[state.myId]
        val lead = state.beacons[state.leadId]
        return state.others.map { rider ->
            val b = state.beacons[rider.id]
            val distance = if (me != null && b != null) Geo.distanceM(me.lat, me.lng, b.lat, b.lng) else null
            val arrow = if (me != null && b != null) {
                Geo.relativeDeg(Geo.bearingDeg(me.lat, me.lng, b.lat, b.lng), me.headingDeg)
            } else null
            // Ahead means closer to the lead than I am (the lead is ahead of everyone). The lead, or anyone without
            // the lead's position, goes by direction: within 90 degrees of where I'm heading is ahead.
            val ahead = when {
                b == null || me == null -> false
                rider.id == state.leadId -> true
                !state.isLead && lead != null ->
                    Geo.distanceM(b.lat, b.lng, lead.lat, lead.lng) < Geo.distanceM(me.lat, me.lng, lead.lat, lead.lng)
                else -> arrow != null && (arrow < 90f || arrow > 270f)
            }
            RiderView(
                rider = rider,
                distanceM = distance,
                arrowDeg = arrow,
                ahead = ahead,
                speedKmh = b?.speedKmh,
                stoppedMs = b?.let { stoppedFor(it, nowMs) } ?: 0L,
                seenAgoMs = b?.let { (nowMs - it.timeMs).coerceAtLeast(0) },
                isLead = rider.id == state.leadId,
                alert = isAlerting(rider.id),
            )
        }.sortedBy { it.distanceM ?: Double.MAX_VALUE }
    }

    /** New alerts since the last call. */
    fun newAlerts(state: GroupState, nowMs: Long): List<GroupAlert> {
        val lead = state.beacons[state.leadId]
        val me = state.beacons[state.myId]
        val fresh = mutableListOf<GroupAlert>()
        for (rider in state.others) {
            val b = state.beacons[rider.id] ?: continue
            val fromLead = lead?.let { Geo.distanceM(b.lat, b.lng, it.lat, it.lng) }
            val fromMe = me?.let { Geo.distanceM(b.lat, b.lng, it.lat, it.lng) }
            val stopped = stoppedFor(b, nowMs)

            val behindKey = "behind:${rider.id}"
            when {
                rider.id == state.leadId || fromLead == null -> raised.remove(behindKey)
                fromLead >= behindM && behindKey !in raised -> { raised += behindKey; fresh += GroupAlert.FellBehind(rider.id, fromMe ?: fromLead) }
                fromLead < behindClearM -> raised.remove(behindKey)
            }

            val stoppedKey = "stopped:${rider.id}"
            val away = fromMe == null || fromMe >= stoppedNearM
            when {
                stopped >= stoppedMs && away && stoppedKey !in raised -> { raised += stoppedKey; fresh += GroupAlert.Stopped(rider.id, stopped, fromMe ?: 0.0) }
                stopped < stoppedMs || !away -> raised.remove(stoppedKey)
            }
        }
        // Riders who left the group take their alerts with them.
        raised.retainAll { key -> state.riders.containsKey(key.substringAfter(':')) }
        return fresh
    }

    fun isAlerting(riderId: String) = raised.any { it.endsWith(":$riderId") }

    private fun stoppedFor(b: Beacon, nowMs: Long): Long =
        if (b.speedKmh >= BeaconSchedule.MOVING_KMH) 0L else (nowMs - b.movingAtMs).coerceAtLeast(0)
}
