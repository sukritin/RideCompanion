package app.ridecompanion.adapters

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.KeyEvent
import app.ridecompanion.core.MediaControl
import app.ridecompanion.core.MediaSource
import app.ridecompanion.core.NowPlaying
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Controls whichever music player is active (Spotify, YT Music, a local player...).
 * Requires the rider to grant Notification access to Ride Companion once.
 */
class MediaSessionControl(
    private val context: Context,
    /** Called after a music app had to be opened on screen to start playing (see [playPause]). */
    private val onPlayerOpened: () -> Unit = {},
) : MediaControl {

    private val sessions = context.getSystemService(MediaSessionManager::class.java)
    private val listener = ComponentName(context, RideNotificationListener::class.java)
    private val packageManager = context.packageManager
    private val audio = context.getSystemService(AudioManager::class.java)
    private val prefs = context.getSharedPreferences("media", Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())

    private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)
    override val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying

    private val _sources = MutableStateFlow<List<MediaSource>>(emptyList())
    override val sources: StateFlow<List<MediaSource>> = _sources

    private var all: List<MediaController> = emptyList()
    private var controller: MediaController? = null

    /** Package the rider picked in the source switch; wins over "whatever is playing" while its session lives. */
    private var pinned: String? = null
    private val labels = HashMap<String, String>()

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        override fun onSessionDestroyed() = pickController(activeSessions())
    }

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        pickController(list.orEmpty())
    }

    /** Call once Notification access is granted. Safe to call again. */
    fun start() {
        try {
            sessions.removeOnActiveSessionsChangedListener(sessionsChanged)
            sessions.addOnActiveSessionsChangedListener(sessionsChanged, listener)
            pickController(sessions.getActiveSessions(listener))
        } catch (e: SecurityException) {
            _nowPlaying.value = null // Notification access not granted yet
        }
    }

    fun stop() {
        handler.removeCallbacks(playSomething)
        handler.removeCallbacks(playLoaded)
        sessions.removeOnActiveSessionsChangedListener(sessionsChanged)
        controller?.unregisterCallback(callback)
        controller = null
        all = emptyList()
    }

    private fun activeSessions(): List<MediaController> =
        try { sessions.getActiveSessions(listener) } catch (e: SecurityException) { emptyList() }

    private fun pickController(sessions: List<MediaController>) {
        // The phone's own call service keeps a media session too; it is not a music player.
        val list = sessions.filter { it.packageName !in NOT_PLAYERS }
        all = list
        val current = list.firstOrNull { it.sessionToken == controller?.sessionToken }
        // Stay with the current player unless it is silent and another one is playing.
        val next = list.firstOrNull { it.packageName == pinned }
            ?: current?.takeIf { it.isPlaying() }
            ?: list.firstOrNull { it.isPlaying() }
            ?: current
            ?: list.firstOrNull()
        next?.let { prefs.edit().putString(LAST_PLAYER, it.packageName).apply() }
        if (next?.sessionToken != controller?.sessionToken) {
            controller?.unregisterCallback(callback)
            controller = next
            next?.registerCallback(callback)
        }
        publish()
    }

    private fun publish() {
        val c = controller
        _sources.value = all.distinctBy { it.packageName }.take(MAX_SOURCES).map {
            MediaSource(id = it.packageName, name = label(it.packageName), selected = it.packageName == c?.packageName)
        }
        if (c == null) { _nowPlaying.value = null; return }
        val meta = c.metadata
        val state = c.playbackState
        _nowPlaying.value = NowPlaying(
            title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Nothing playing",
            artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty(),
            source = label(c.packageName),
            isPlaying = c.isPlaying(),
            album = meta?.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty(),
            durationMs = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L,
            positionMs = state?.position ?: 0L,
            positionAtMs = state?.lastPositionUpdateTime ?: 0L, // SystemClock.elapsedRealtime() base
            speed = state?.playbackSpeed?.takeIf { it > 0f } ?: 1f,
        )
    }

    private fun label(packageName: String): String = labels.getOrPut(packageName) {
        try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
        } catch (e: Exception) {
            packageName
        }
    }

    private fun MediaController.isPlaying() = playbackState?.state == PlaybackState.STATE_PLAYING

    override fun playPause() {
        val c = controller
        if (c != null && c.isPlaying()) {
            c.transportControls.pause()
            return
        }
        // A session exists: resume it. None (nothing played since boot): a media key wakes the last player used.
        if (c != null) c.transportControls.play() else mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
        handler.removeCallbacks(playSomething)
        handler.postDelayed(playSomething, START_TIMEOUT_MS)
    }

    /**
     * Still silent after play: the player had nothing queued (it was closed, or the phone restarted). Ask it to
     * "play something", as Google Assistant does. Players only accept that request on screen, so the app opens;
     * [onPlayerOpened] lets the ride put Google Maps back in front.
     */
    private val playSomething = Runnable {
        val state = controller?.playbackState?.state
        if (state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING ||
            state == PlaybackState.STATE_CONNECTING
        ) return@Runnable
        val player = playerToWake() ?: return@Runnable
        val intent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
            .setPackage(player)
            .putExtra(SearchManager.QUERY, "")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
            onPlayerOpened()
            // YouTube Music loads a mix but leaves it paused; press play once the session is up.
            followUps = FOLLOW_UP_TRIES
            handler.postDelayed(playLoaded, FOLLOW_UP_MS)
        } catch (e: ActivityNotFoundException) {
            // The player cannot take the request; nothing more to try.
        }
    }

    private var followUps = 0

    private val playLoaded = object : Runnable {
        override fun run() {
            val c = controller
            if (c != null && c.isPlaying()) return
            if (c != null && c.metadata != null) {
                c.transportControls.play()
                return
            }
            if (--followUps > 0) handler.postDelayed(this, FOLLOW_UP_MS)
        }
    }

    private fun playerToWake(): String? =
        (listOfNotNull(controller?.packageName, prefs.getString(LAST_PLAYER, null)) + KNOWN_PLAYERS)
            .distinct()
            .firstOrNull { pkg ->
                packageManager.queryIntentActivities(Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).setPackage(pkg), 0)
                    .isNotEmpty()
            }

    override fun next() { controller?.transportControls?.skipToNext() }

    override fun previous() { controller?.transportControls?.skipToPrevious() }

    override fun selectSource(id: String) {
        val target = all.firstOrNull { it.packageName == id } ?: return
        if (target.packageName != controller?.packageName) controller?.transportControls?.pause()
        pinned = id
        pickController(all)
        target.transportControls.play()
    }

    private fun mediaKey(code: Int) {
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    private companion object {
        const val MAX_SOURCES = 3
        val NOT_PLAYERS = setOf("com.android.server.telecom", "android", "com.android.systemui")
        const val LAST_PLAYER = "last_player"
        const val START_TIMEOUT_MS = 2500L
        const val FOLLOW_UP_MS = 1500L
        const val FOLLOW_UP_TRIES = 6

        /** Tried in order when no player has been seen yet. */
        val KNOWN_PLAYERS = listOf(
            "com.google.android.apps.youtube.music",
            "com.spotify.music",
            "com.jio.media.jiobeats", // JioSaavn
            "com.bsbportal.music", // Wynk
            "com.gaana",
        )
    }
}
