package app.ridecompanion.core

import kotlinx.coroutines.flow.StateFlow

/**
 * Interfaces the core uses to act on the outside world.
 * Each device (phone today, dedicated unit later) supplies its own implementations.
 */

/** Where the rider wants to go. [query] is passed to Google Maps as typed or spoken. */
data class Destination(
    val label: String,
    val query: String,
    val avoidTolls: Boolean = false,
    val avoidHighways: Boolean = false,
)

/**
 * What the navigation app is doing right now, as it reports it (Google Maps' ongoing navigation notification).
 * Plain text as the app wrote it, e.g. "170 m", "2nd Main Rd", "16 hr 55 min · 928 km · 3:17 am ETA".
 */
data class NavigationStatus(val nextStep: String, val road: String, val summary: String)

interface NavigationProvider {
    /** Non-null while turn-by-turn navigation is running. */
    val status: StateFlow<NavigationStatus?>

    /** Starts turn-by-turn navigation in two-wheeler mode. Returns false if no navigation app is available. */
    fun startNavigation(destination: Destination): Boolean

    /** Opens the navigation app's own search screen. */
    fun openSearch(): Boolean

    /** Brings the navigation app to the front without changing the route. */
    fun showMap(): Boolean
}

data class NowPlaying(
    val title: String,
    val artist: String,
    val source: String,
    val isPlaying: Boolean,
    val album: String = "",
    /** Track length, or 0 when the player does not report it. */
    val durationMs: Long = 0,
    /** Position reported by the player at [positionAtMs] (a monotonic clock reading). */
    val positionMs: Long = 0,
    val positionAtMs: Long = 0,
    val speed: Float = 1f,
) {
    /** Playback position as a fraction 0..1 at clock time [nowMs], or null when the player does not report it. */
    fun progressAt(nowMs: Long): Float? {
        if (durationMs <= 0) return null
        val elapsed = if (isPlaying) ((nowMs - positionAtMs) * speed).toLong() else 0L
        return ((positionMs + elapsed).toFloat() / durationMs).coerceIn(0f, 1f)
    }
}

/** A music app that can be controlled right now. [id] is opaque to the core. */
data class MediaSource(val id: String, val name: String, val selected: Boolean)

interface MediaControl {
    val nowPlaying: StateFlow<NowPlaying?>

    /** Players with a live session, at most three, for the source switch. */
    val sources: StateFlow<List<MediaSource>>
    fun playPause()
    fun next()
    fun previous()

    /** Pauses the current player and resumes the chosen one. */
    fun selectSource(id: String)
}

data class Caller(val name: String, val number: String?)

sealed interface CallState {
    data object Idle : CallState
    data class Ringing(val caller: Caller) : CallState
    data class Active(val caller: Caller, val muted: Boolean) : CallState
}

interface CallControl {
    val callState: StateFlow<CallState>
    fun answer(): Boolean
    fun decline(): Boolean
    fun call(number: String): Boolean
}

/** Spoken feedback through the helmet headset. */
interface Speaker {
    fun say(text: String)
}
