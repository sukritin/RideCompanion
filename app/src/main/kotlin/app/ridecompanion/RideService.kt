package app.ridecompanion

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import app.ridecompanion.adapters.GoogleMapsNavigation
import app.ridecompanion.adapters.MediaSessionControl
import app.ridecompanion.adapters.TelecomCallControl
import app.ridecompanion.adapters.TtsSpeaker
import app.ridecompanion.core.RideController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

/**
 * One foreground service owns the ride: adapters, controller and the left panel over Google Maps.
 * Event-driven only (flows and system callbacks), no polling.
 */
class RideService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var media: MediaSessionControl
    private lateinit var calls: TelecomCallControl
    private lateinit var speaker: TtsSpeaker
    private lateinit var status: RideStatus
    private lateinit var panel: OverlayPanel

    override fun onCreate() {
        super.onCreate()
        startInForeground()

        val settings = RideSettings(this)
        media = MediaSessionControl(this)
        calls = TelecomCallControl(this)
        speaker = TtsSpeaker(this)
        status = RideStatus(this)
        val controller = RideController(GoogleMapsNavigation(this), media, calls, speaker)

        panel = OverlayPanel(this, controller, settings).also { it.show() }

        media.start()
        calls.start()
        status.start()

        media.nowPlaying.onEach(panel::renderNowPlaying).launchIn(scope)
        calls.callState.onEach(panel::renderCall).launchIn(scope)
        status.state.onEach(panel::renderStatus).launchIn(scope)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        scope.cancel()
        panel.hide()
        media.stop()
        calls.stop()
        status.stop()
        speaker.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startInForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel_ride), NotificationManager.IMPORTANCE_MIN),
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.ride_running))
            .setSmallIcon(R.drawable.ic_place)
            .setOngoing(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    companion object {
        private const val CHANNEL = "ride"
        private const val NOTIFICATION_ID = 1
    }
}
