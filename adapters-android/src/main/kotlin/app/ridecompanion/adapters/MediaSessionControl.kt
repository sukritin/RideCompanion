package app.ridecompanion.adapters

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import app.ridecompanion.core.MediaControl
import app.ridecompanion.core.NowPlaying
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Registered in the manifest only so the system grants access to other apps' media sessions. */
class RideNotificationListener : NotificationListenerService()

/**
 * Controls whichever music player is active (Spotify, YT Music, a local player...).
 * Requires the rider to grant Notification access to Ride Companion once.
 */
class MediaSessionControl(context: Context) : MediaControl {

    private val sessions = context.getSystemService(MediaSessionManager::class.java)
    private val listener = ComponentName(context, RideNotificationListener::class.java)
    private val packageManager = context.packageManager

    private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)
    override val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying

    private var controller: MediaController? = null

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        override fun onSessionDestroyed() = pickController(sessions.getActiveSessions(listener))
    }

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        pickController(list.orEmpty())
    }

    /** Call once Notification access is granted. Safe to call again. */
    fun start() {
        try {
            sessions.addOnActiveSessionsChangedListener(sessionsChanged, listener)
            pickController(sessions.getActiveSessions(listener))
        } catch (e: SecurityException) {
            _nowPlaying.value = null // Notification access not granted yet
        }
    }

    fun stop() {
        sessions.removeOnActiveSessionsChangedListener(sessionsChanged)
        controller?.unregisterCallback(callback)
        controller = null
    }

    private fun pickController(list: List<MediaController>) {
        val next = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.firstOrNull()
        if (next?.sessionToken == controller?.sessionToken) return
        controller?.unregisterCallback(callback)
        controller = next
        next?.registerCallback(callback)
        publish()
    }

    private fun publish() {
        val c = controller ?: run { _nowPlaying.value = null; return }
        val meta = c.metadata
        val state = c.playbackState
        val duration = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val progress = if (duration > 0 && state != null) (state.position.toFloat() / duration).coerceIn(0f, 1f) else null
        val source = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(c.packageName, 0)).toString()
        } catch (e: Exception) {
            c.packageName
        }
        _nowPlaying.value = NowPlaying(
            title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Nothing playing",
            artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: "",
            source = source,
            isPlaying = state?.state == PlaybackState.STATE_PLAYING,
            progress = progress,
        )
    }

    override fun playPause() {
        val c = controller ?: return
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause()
        else c.transportControls.play()
    }

    override fun next() { controller?.transportControls?.skipToNext() }

    override fun previous() { controller?.transportControls?.skipToPrevious() }
}
