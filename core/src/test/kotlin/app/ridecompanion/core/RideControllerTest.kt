package app.ridecompanion.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Test

class RideControllerTest {

    private class FakeNav(private val available: Boolean = true) : NavigationProvider {
        val started = mutableListOf<Destination>()
        override fun startNavigation(destination: Destination) = available.also { if (it) started += destination }
        override fun openSearch() = available
        override fun showMap() = available
    }

    private class FakeMedia(playing: Boolean) : MediaControl {
        override val nowPlaying: StateFlow<NowPlaying?> =
            MutableStateFlow(NowPlaying("Song", "Artist", "YT Music", playing, null))
        var toggles = 0
        override fun playPause() { toggles++ }
        override fun next() {}
        override fun previous() {}
    }

    private class FakeCalls : CallControl {
        override val callState: StateFlow<CallState> = MutableStateFlow(CallState.Idle)
        val dialled = mutableListOf<String>()
        override fun answer() = true
        override fun decline() = true
        override fun call(number: String) = dialled.add(number)
    }

    private class FakeSpeaker : Speaker {
        val said = mutableListOf<String>()
        override fun say(text: String) { said += text }
    }

    @Test fun `play pause says Paused when music was playing`() {
        val speaker = FakeSpeaker()
        val media = FakeMedia(playing = true)
        RideController(FakeNav(), media, FakeCalls(), speaker).handle(RideAction.PlayPause)
        assertEquals(1, media.toggles)
        assertEquals(listOf("Paused"), speaker.said)
    }

    @Test fun `navigate starts Google Maps and confirms`() {
        val nav = FakeNav()
        val speaker = FakeSpeaker()
        val dest = Destination("Home", "Home")
        RideController(nav, FakeMedia(false), FakeCalls(), speaker).handle(RideAction.Navigate(dest))
        assertEquals(listOf(dest), nav.started)
        assertEquals(listOf("Starting navigation to Home"), speaker.said)
    }

    @Test fun `navigate reports when Maps is missing`() {
        val speaker = FakeSpeaker()
        RideController(FakeNav(available = false), FakeMedia(false), FakeCalls(), speaker)
            .handle(RideAction.Navigate(Destination("Home", "Home")))
        assertEquals(listOf("Google Maps is not available"), speaker.said)
    }

    @Test fun `calling a favourite dials its number`() {
        val calls = FakeCalls()
        RideController(FakeNav(), FakeMedia(false), calls, FakeSpeaker())
            .handle(RideAction.CallFavourite(Favourite("Rahul", "+910000000000")))
        assertEquals(listOf("+910000000000"), calls.dialled)
    }

    @Test fun `gentle safety asks once when typing at speed`() {
        assertEquals(TypingDecision.CONFIRM_ONCE, SafetyPolicy.typing(SafetyLevel.GENTLE, 40f))
        assertEquals(TypingDecision.ALLOW, SafetyPolicy.typing(SafetyLevel.GENTLE, 5f))
        assertEquals(TypingDecision.BLOCK, SafetyPolicy.typing(SafetyLevel.STRICT, 40f))
    }

    @Test fun `swipe down declines only while ringing`() {
        val ringing = CallState.Ringing(Caller("Rahul", null))
        assertEquals(RideAction.DeclineCall, GestureMap.actionFor(PanelGesture.SWIPE_DOWN, ringing))
        assertEquals(null, GestureMap.actionFor(PanelGesture.SWIPE_DOWN, CallState.Idle))
        assertEquals(RideAction.NextTrack, GestureMap.actionFor(PanelGesture.SWIPE_LEFT, CallState.Idle))
    }
}
