package app.ridecompanion

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import androidx.core.app.ServiceCompat
import app.ridecompanion.adapters.GoogleMapsNavigation
import app.ridecompanion.adapters.MediaSessionControl
import app.ridecompanion.adapters.TelecomCallControl
import app.ridecompanion.adapters.TtsSpeaker
import app.ridecompanion.core.CallState
import app.ridecompanion.core.RideController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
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
    private lateinit var controller: RideController
    private lateinit var settings: RideSettings
    private lateinit var group: GroupRide
    private var panelFeed: Job? = null
    /** One of Ride Companion's own screens is open: keep the panel off it. */
    private var stepAside = false
    private lateinit var navigation: GoogleMapsNavigation
    private var lastCallState: CallState = CallState.Idle
    private val handler = Handler(Looper.getMainLooper())
    private val showMap = Runnable { navigation.showMap() }
    private val checkConnected = Runnable {
        if (calls.callState.value !is CallState.Active) speaker.say(getString(R.string.call_failed))
    }

    /** Puts Google Maps back in front once another app's screen (call, music player) has had time to appear. */
    private fun bringMapsBack(delayMs: Long) {
        handler.removeCallbacks(showMap)
        handler.postDelayed(showMap, delayMs)
    }

    override fun onCreate() {
        super.onCreate()
        startInForeground()
        // Restarted by the system after the overlay permission was taken away: nothing to show, so stop.
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return }
        // Landscape for the whole ride, so Google Maps opens sideways even when the phone's rotation is locked upright.
        RotationLock.engage(this)

        settings = RideSettings(this)
        navigation = GoogleMapsNavigation(this)
        media = MediaSessionControl(this, onPlayerOpened = { bringMapsBack(PLAYER_OPEN_MS) })
        calls = TelecomCallControl(this, onDialling = {
            // Don't wait for the call to connect: a call that fails (no network) never does, and the phone's
            // call screen would stay over Maps. Say so instead, since the rider no longer sees the dialer.
            bringMapsBack(CALL_SCREEN_MS)
            handler.removeCallbacks(checkConnected)
            handler.postDelayed(checkConnected, CONNECT_TIMEOUT_MS)
        })
        speaker = TtsSpeaker(this)
        status = RideStatus(this)
        controller = RideController(navigation, media, calls, speaker)

        // Group ride: the same session the Group screen joined. Beacons go out from this service's GPS fixes.
        val link = GroupSession.link(this)
        group = GroupRide(this, link, speaker)
        link.state.onEach(group::onState).launchIn(scope)
        status.fix.onEach { it?.let(group::onFix) }.launchIn(scope)
        status.state.onEach { group.onBattery(it.batteryPercent) }.launchIn(scope)

        calls.callState.onEach { state ->
            // The phone's own call screen takes over when a call connects; the ride keeps Maps in front and
            // handles the call from the panel's call card.
            if (state is CallState.Active && lastCallState !is CallState.Active) bringMapsBack(CALL_SCREEN_MS)
            lastCallState = state
        }.launchIn(scope)
        buildPanel()
    }

    /**
     * Builds the panel in the rider's current look and feeds it. Every input is a StateFlow, so a rebuilt panel
     * starts from the latest track, call, route and status.
     */
    private fun buildPanel() {
        panelFeed?.cancel()
        if (::panel.isInitialized) panel.hide()
        val p = OverlayPanel(this, controller, settings, ::endRide, group)
        panel = p
        panelFeed = scope.launch {
            media.nowPlaying.onEach(p::renderNowPlaying).launchIn(this)
            media.sources.onEach(p::renderSources).launchIn(this)
            calls.callState.onEach(p::renderCall).launchIn(this)
            navigation.status.onEach(p::renderNavigation).launchIn(this)
            status.state.onEach(p::renderStatus).launchIn(this)
            group.panel.onEach(p::renderGroup).launchIn(this)
            group.prompt.onEach(p::renderPrompt).launchIn(this)
        }
        showPanelIfLandscape(resources.configuration)
    }

    /** The look changed (Garage, or the phone went light / dark with Auto): rebuild the panel in it. */
    private fun rebuildIfLookChanged() {
        if (::panel.isInitialized && panel.theme != Looks.theme(this)) buildPanel()
    }

    /** Runs every time the ride is started, so pick up setup changes and newly granted access. */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!::panel.isInitialized) return START_NOT_STICKY
        // Ride Companion's own screen is open: the handle would sit on top of it, so step aside meanwhile.
        when (intent?.action) {
            ACTION_HIDE_PANEL -> { stepAside = true; panel.hide(); return START_STICKY }
            ACTION_SHOW_PANEL -> {
                stepAside = false
                rebuildIfLookChanged()
                showPanelIfLandscape(resources.configuration)
                return START_STICKY
            }
        }
        panel.refreshSettings()
        media.start()
        calls.start()
        status.start()
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!::panel.isInitialized) return
        rebuildIfLookChanged()
        showPanelIfLandscape(newConfig)
    }

    /**
     * The panel is designed for a landscape mount; upright it would cover most of the screen, so it steps aside.
     * With the landscape lock ([RotationLock]) the phone stays landscape for the whole ride anyway.
     */
    private fun showPanelIfLandscape(config: Configuration) {
        if (!stepAside && config.orientation == Configuration.ORIENTATION_LANDSCAPE) panel.show() else panel.hide()
    }

    override fun onDestroy() {
        handler.removeCallbacks(showMap)
        handler.removeCallbacks(checkConnected)
        scope.cancel()
        RotationLock.release(this)
        if (::panel.isInitialized) {
            panel.hide()
            media.stop()
            calls.stop()
            status.stop()
            group.stop()
            speaker.shutdown()
        }
        super.onDestroy()
    }

    /** Hold the speed readout: the ride ends; Ride Companion's screen shows Start riding again. */
    private fun endRide() {
        RideSettings(this).apply { rideActive = false; rideStartedAt = 0L }
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        stopSelf()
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
        // Location type too (when allowed), so the group beacon keeps its GPS fixes while Google Maps is in front.
        val location = checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        val type = when {
            Build.VERSION.SDK_INT >= 34 && location ->
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            Build.VERSION.SDK_INT >= 34 -> ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            Build.VERSION.SDK_INT >= 29 && location -> ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            else -> 0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    companion object {
        const val ACTION_HIDE_PANEL = "app.ridecompanion.HIDE_PANEL"
        const val ACTION_SHOW_PANEL = "app.ridecompanion.SHOW_PANEL"

        private const val CHANNEL = "ride"
        private const val NOTIFICATION_ID = 1
        private const val CALL_SCREEN_MS = 1200L
        private const val CONNECT_TIMEOUT_MS = 6000L
        private const val PLAYER_OPEN_MS = 2500L
    }
}
