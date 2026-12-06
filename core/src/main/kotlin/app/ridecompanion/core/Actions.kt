package app.ridecompanion.core

/** Everything the rider can ask for, whatever the input (touch, gesture, voice, a button added later). */
sealed interface RideAction {
    data object PlayPause : RideAction
    data object NextTrack : RideAction
    data object PreviousTrack : RideAction
    data class SelectSource(val source: MediaSource) : RideAction
    data object AnswerCall : RideAction
    data object DeclineCall : RideAction
    data class CallFavourite(val favourite: Favourite) : RideAction
    data class Navigate(val destination: Destination) : RideAction
    data object OpenMapSearch : RideAction
    data object ShowMap : RideAction
}

data class Favourite(val name: String, val number: String)

/** Touch gestures the left panel recognises. Mapped to actions by [GestureMap]. */
enum class PanelGesture { SWIPE_LEFT, SWIPE_RIGHT, SWIPE_UP, SWIPE_DOWN, LONG_PRESS }

object GestureMap {
    fun actionFor(gesture: PanelGesture, callState: CallState): RideAction? = when {
        callState is CallState.Ringing && gesture == PanelGesture.SWIPE_DOWN -> RideAction.DeclineCall
        callState !is CallState.Idle -> null // no track changes by accident during a call
        // Left to right moves forward, like turning a page or a music player's next arrow.
        gesture == PanelGesture.SWIPE_RIGHT -> RideAction.NextTrack
        gesture == PanelGesture.SWIPE_LEFT -> RideAction.PreviousTrack
        else -> null // SWIPE_UP / SWIPE_DOWN change screens and LONG_PRESS opens voice; handled by the UI layer
    }
}

/**
 * Glove and bump filtering for the panel. The build plan's starting value was 80 ms, but ordinary finger taps
 * on the first phone test were often shorter than that and got dropped, so it is now a light filter. Tune on road tests.
 */
object TouchFilter {
    /** Presses shorter than this are rain drops or vibration, not a finger. */
    const val MIN_PRESS_MS = 20L

    fun isDeliberate(pressMs: Long): Boolean = pressMs >= MIN_PRESS_MS
}
