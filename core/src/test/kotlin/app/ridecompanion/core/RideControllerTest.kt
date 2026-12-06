package app.ridecompanion.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RideControllerTest {

    private class FakeNav(private val available: Boolean = true) : NavigationProvider {
        override val status: StateFlow<NavigationStatus?> = MutableStateFlow(null)
        val started = mutableListOf<Destination>()
        override fun startNavigation(destination: Destination) = available.also { if (it) started += destination }
        override fun openSearch() = available
        override fun showMap() = available
    }

    private class FakeMedia(playing: Boolean) : MediaControl {
        override val nowPlaying: StateFlow<NowPlaying?> =
            MutableStateFlow(NowPlaying("Song", "Artist", "YT Music", playing))
        override val sources: StateFlow<List<MediaSource>> = MutableStateFlow(emptyList())
        var toggles = 0
        val selected = mutableListOf<String>()
        override fun selectSource(id: String) { selected += id }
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
    }

    @Test fun `swipe right is next track, swipe left is previous`() {
        assertEquals(RideAction.NextTrack, GestureMap.actionFor(PanelGesture.SWIPE_RIGHT, CallState.Idle))
        assertEquals(RideAction.PreviousTrack, GestureMap.actionFor(PanelGesture.SWIPE_LEFT, CallState.Idle))
    }

    @Test fun `swipes do not change track during a call`() {
        val active = CallState.Active(Caller("Rahul", null), muted = false)
        assertNull(GestureMap.actionFor(PanelGesture.SWIPE_LEFT, active))
        assertNull(GestureMap.actionFor(PanelGesture.SWIPE_RIGHT, CallState.Ringing(Caller("Rahul", null))))
    }

    @Test fun `selecting a source switches player and says its name`() {
        val media = FakeMedia(playing = true)
        val speaker = FakeSpeaker()
        RideController(FakeNav(), media, FakeCalls(), speaker)
            .handle(RideAction.SelectSource(MediaSource("com.spotify.music", "Spotify", selected = false)))
        assertEquals(listOf("com.spotify.music"), media.selected)
        assertEquals(listOf("Spotify"), speaker.said)
    }

    @Test fun `progress advances only while playing`() {
        val playing = NowPlaying("Song", "Artist", "YT Music", isPlaying = true, durationMs = 200_000, positionMs = 50_000, positionAtMs = 1_000)
        assertEquals(0.25f, playing.progressAt(1_000)!!, 0.001f)
        assertEquals(0.5f, playing.progressAt(51_000)!!, 0.001f)
        assertEquals(1f, playing.progressAt(900_000)!!, 0.001f)
        assertEquals(0.25f, playing.copy(isPlaying = false).progressAt(51_000)!!, 0.001f)
        assertNull(playing.copy(durationMs = 0).progressAt(51_000))
    }

    @Test fun `very short presses are ignored`() {
        assertFalse(TouchFilter.isDeliberate(5))
        assertTrue(TouchFilter.isDeliberate(60))
    }
}
