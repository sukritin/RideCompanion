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

interface NavigationProvider {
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
    /** Playback position as a fraction 0..1, or null when the player does not report it. */
    val progress: Float?,
)

interface MediaControl {
    val nowPlaying: StateFlow<NowPlaying?>
    fun playPause()
    fun next()
    fun previous()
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
