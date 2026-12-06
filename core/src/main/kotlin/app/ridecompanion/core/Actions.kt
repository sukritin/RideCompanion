package app.ridecompanion.core

/** Everything the rider can ask for, whatever the input (touch, gesture, voice, a button added later). */
sealed interface RideAction {
    data object PlayPause : RideAction
    data object NextTrack : RideAction
    data object PreviousTrack : RideAction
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
        gesture == PanelGesture.SWIPE_LEFT -> RideAction.NextTrack
        gesture == PanelGesture.SWIPE_RIGHT -> RideAction.PreviousTrack
        else -> null // SWIPE_UP / SWIPE_DOWN change screens and LONG_PRESS opens voice; handled by the UI layer
    }
}
