package app.ridecompanion.core

/**
 * Turns [RideAction]s into adapter calls and spoken confirmations.
 * Holds no Android types, so it runs unchanged on any device.
 */
class RideController(
    private val navigation: NavigationProvider,
    private val media: MediaControl,
    private val calls: CallControl,
    private val speaker: Speaker,
) {
    fun handle(action: RideAction) {
        when (action) {
            RideAction.PlayPause -> {
                val wasPlaying = media.nowPlaying.value?.isPlaying == true
                media.playPause()
                speaker.say(if (wasPlaying) "Paused" else "Playing")
            }
            RideAction.NextTrack -> { media.next(); speaker.say("Next track") }
            RideAction.PreviousTrack -> { media.previous(); speaker.say("Previous track") }
            is RideAction.SelectSource -> { media.selectSource(action.source.id); speaker.say(action.source.name) }
            RideAction.AnswerCall -> calls.answer()
            RideAction.DeclineCall -> if (calls.decline()) speaker.say("Call declined")
            is RideAction.CallFavourite -> {
                speaker.say("Calling ${action.favourite.name}")
                calls.call(action.favourite.number)
            }
            is RideAction.Navigate -> {
                if (navigation.startNavigation(action.destination)) {
                    speaker.say("Starting navigation to ${action.destination.label}")
                } else {
                    speaker.say("Google Maps is not available")
                }
            }
            RideAction.OpenMapSearch -> navigation.openSearch()
            RideAction.ShowMap -> navigation.showMap()
        }
    }
}
