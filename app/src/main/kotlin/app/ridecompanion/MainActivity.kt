package app.ridecompanion

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import app.ridecompanion.adapters.GoogleMapsNavigation
import app.ridecompanion.adapters.RideNotificationListener
import app.ridecompanion.core.Destination
import app.ridecompanion.core.NavigationStatus
import app.ridecompanion.databinding.ActivityMainBinding
import app.ridecompanion.databinding.ItemReadyRowBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

/**
 * Home, design A "Ignition". Before a ride: a readiness list (helmet, GPS, phone, music), the round RIDE button,
 * and highway-sign boards to ride straight to Home, Office, the last ride, or anywhere via Search.
 * During a ride: how it's going, MAP to get back to Google Maps, change route, End ride.
 * Permissions, places, favourites and safety live in the Garage (gear, top right).
 */
class MainActivity : AppCompatActivity() {

    /** The look this screen was drawn in. */
    private var appliedTheme = 0

    private lateinit var binding: ActivityMainBinding
    private lateinit var settings: RideSettings
    private val navigation by lazy { GoogleMapsNavigation(this) }
    private var scope: CoroutineScope? = null
    private var navStatus: NavigationStatus? = null

    private val rows by lazy { listOf(binding.row1, binding.row2, binding.row3, binding.row4) }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = render()
    }
    private val audioCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = render()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = render()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        appliedTheme = Looks.theme(this)
        setTheme(appliedTheme)
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        settings = RideSettings(this)
        setContentView(binding.root)
        rows.last().divider.visibility = View.GONE

        binding.garage.setOnClickListener { openGarage() }
        binding.group.setOnClickListener { startActivity(Intent(this, GroupActivity::class.java)) }
        // First run: who's riding, permissions, places.
        if (!settings.onboarded) startActivity(Intent(this, OnboardingActivity::class.java))
        binding.ignition.setOnClickListener { beginRide() }
        binding.boardHome.setOnClickListener { rideTo(Destination(getString(R.string.place_home), settings.home)) }
        binding.boardOffice.setOnClickListener { rideTo(Destination(getString(R.string.place_office), settings.office)) }
        binding.boardLast.setOnClickListener {
            settings.recents.firstOrNull()?.let { rideTo(Destination(it, it)) }
        }
        binding.boardSearch.setOnClickListener { beginRide { navigation.openSearch() } }
        binding.boardMic.setOnClickListener { beginRide { openVoice() } }
        binding.endRide.setOnClickListener {
            RotationLock.release(this)
            settings.rideActive = false
            settings.rideStartedAt = 0L
            stopService(Intent(this, RideService::class.java))
            render()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        // The look was changed in the Garage: redraw in it.
        if (Looks.theme(this) != appliedTheme) recreate()
        // In a group: the GROUP button shows its code.
        val code = settings.groupCode
        binding.group.text = if (code.isEmpty()) getString(R.string.group_caps) else code
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        getSystemService(AudioManager::class.java).registerAudioDeviceCallback(audioCallback, null)
        RideScreens.started(this)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { s ->
            RideNotificationListener.navigation.onEach { navStatus = it; render() }.launchIn(s)
        }
    }

    override fun onStop() {
        RideScreens.stopped(this)
        unregisterReceiver(batteryReceiver)
        getSystemService(AudioManager::class.java).unregisterAudioDeviceCallback(audioCallback)
        scope?.cancel()
        scope = null
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        // Asked to start from outside (phone restarted mid-ride, phone-setup's "start"): straight to the map.
        if (intent.getBooleanExtra(EXTRA_START_RIDE, false)) {
            intent.removeExtra(EXTRA_START_RIDE)
            beginRide()
        }
        render()
    }

    // ---- Actions ----

    /** Starts (or rejoins) the ride, then [then]: by default, Google Maps in front with the panel. */
    private fun beginRide(then: () -> Unit = { navigation.showMap() }) {
        if (!Readiness.accessComplete(this)) {
            Toast.makeText(this, R.string.finish_garage, Toast.LENGTH_LONG).show()
            openGarage()
            return
        }
        if (!settings.rideActive) {
            settings.rideActive = true
            settings.rideStartedAt = System.currentTimeMillis()
        }
        ContextCompat.startForegroundService(this, Intent(this, RideService::class.java))
        then()
    }

    private fun rideTo(place: Destination) {
        if (place.query.isBlank()) { openGarage(); return }
        beginRide {
            settings.remember(place)
            navigation.startNavigation(place)
        }
    }

    /** Hide or show the ride panel's handle; only while a ride (and so the panel's service) is running. */

    private fun openGarage() = startActivity(Intent(this, GarageActivity::class.java))

    /** Google Assistant: "navigate to …". Ride Companion's own voice commands come in Phase 3. */
    private fun openVoice() {
        runCatching { startActivity(Intent(Intent.ACTION_VOICE_COMMAND).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    // ---- Rendering ----

    private fun render() {
        if (!::binding.isInitialized) return
        if (!settings.rideActive) RotationLock.release(this)
        if (settings.rideActive) renderRiding() else renderReady()
    }

    private fun renderReady() {
        val access = Readiness.accessComplete(this)
        val helmet = Readiness.helmet(this)
        val gps = Readiness.gpsOn(this)
        val battery = Readiness.battery(this)
        val batteryLow = battery.percent != null && battery.percent < LOW_BATTERY && !battery.charging

        binding.title.setText(R.string.kit_up)
        val mapsNotes = Readiness.mapsNotificationsOn(this)
        val warning = when {
            !access -> R.string.finish_garage
            !mapsNotes -> R.string.maps_notifications_off
            helmet == null -> R.string.helmet_quiet
            !gps -> R.string.gps_off
            batteryLow -> R.string.battery_low
            else -> null
        }
        binding.subtitle.setText(warning ?: R.string.all_green)
        // The Maps warning is a shortcut to the setting that fixes it.
        binding.subtitle.setOnClickListener(
            if (warning == R.string.maps_notifications_off) View.OnClickListener {
                runCatching { startActivity(Readiness.mapsNotificationSettings()) }
            } else null,
        )
        binding.subtitle.isClickable = warning == R.string.maps_notifications_off
        binding.subtitle.setTextColor(themeColor(if (warning == null) R.attr.rcAccent else R.attr.rcWarn))

        row(0, R.string.label_helmet, helmet ?: getString(R.string.not_connected), ok = helmet != null)
        row(1, R.string.label_gps, getString(if (gps) R.string.gps_on else R.string.gps_off_short), ok = gps)
        row(2, R.string.label_phone, batteryText(battery), ok = !batteryLow)
        row(3, R.string.label_music, Readiness.musicPlayer(this) ?: getString(R.string.any_player), ok = true)

        val ready = listOf(access && mapsNotes, helmet != null, gps, !batteryLow).count { it }
        binding.ignition.progress = ready / 4f
        binding.ignition.ringColor = themeColor(if (warning == null) R.attr.rcIgnitionRing else R.attr.rcWarn)
        binding.ignition.contentDescription = getString(R.string.start_ride_desc)
        binding.ignitionIcon.setImageResource(R.drawable.ic_power)
        binding.ignitionLabel.setText(R.string.ride)
        binding.ignitionSub.setText(R.string.tap_to_start)

        binding.boardsLabel.setText(R.string.ride_straight_to)
        binding.boardHome.visibility = if (settings.home.isNotBlank()) View.VISIBLE else View.GONE
        binding.boardOffice.visibility = if (settings.office.isNotBlank()) View.VISIBLE else View.GONE
        val last = settings.recents.firstOrNull()
        binding.boardLast.visibility = if (last != null) View.VISIBLE else View.GONE
        binding.boardLastTitle.text = last.orEmpty()
        binding.endRide.visibility = View.GONE
    }

    private fun renderRiding() {
        val nav = navStatus
        val battery = Readiness.battery(this)
        val helmet = Readiness.helmet(this)

        binding.title.setText(R.string.on_the_road)
        // Without Maps' notifications there's no route, next turn or ETA here or on the panel: say so, tap to fix.
        val mapsNotes = Readiness.mapsNotificationsOn(this)
        binding.subtitle.text = if (mapsNotes) rideDuration() else getString(R.string.maps_notifications_off)
        binding.subtitle.setTextColor(themeColor(if (mapsNotes) R.attr.rcAccent else R.attr.rcWarn))
        binding.subtitle.setOnClickListener(
            if (mapsNotes) null else View.OnClickListener { runCatching { startActivity(Readiness.mapsNotificationSettings()) } },
        )
        binding.subtitle.isClickable = !mapsNotes

        row(0, R.string.label_next, nav?.let { listOf(it.nextStep, it.road).filter(String::isNotBlank).joinToString(" · ") }
            ?: getString(R.string.free_ride), ok = true)
        row(1, R.string.label_left, nav?.summary?.takeIf { it.isNotBlank() } ?: getString(R.string.no_destination), ok = true)
        row(2, R.string.label_phone, batteryText(battery), ok = battery.charging || (battery.percent ?: 100) >= LOW_BATTERY)
        row(3, R.string.label_helmet, helmet ?: getString(R.string.not_connected), ok = helmet != null)

        binding.ignition.progress = 1f
        binding.ignition.ringColor = themeColor(R.attr.rcIgnitionRing)
        binding.ignition.contentDescription = getString(R.string.back_to_map_desc)
        binding.ignitionIcon.setImageResource(R.drawable.ic_map)
        binding.ignitionLabel.setText(R.string.map)
        binding.ignitionSub.setText(R.string.back_to_the_map)

        binding.boardsLabel.setText(R.string.change_route)
        binding.boardHome.visibility = if (settings.home.isNotBlank()) View.VISIBLE else View.GONE
        binding.boardOffice.visibility = View.GONE
        binding.boardLast.visibility = View.GONE
        binding.endRide.visibility = View.VISIBLE
    }

    private fun row(index: Int, label: Int, value: String, ok: Boolean) {
        val row: ItemReadyRowBinding = rows[index]
        row.label.setText(label)
        row.value.text = value
        row.dot.setImageResource(if (ok) R.drawable.dot_signal else R.drawable.dot_indicator)
    }

    private fun batteryText(battery: Readiness.Battery): String {
        val percent = battery.percent?.let { "$it%" } ?: getString(R.string.no_value)
        return if (battery.charging) getString(R.string.charging_suffix, percent) else percent
    }

    private fun rideDuration(): String {
        val started = settings.rideStartedAt
        if (started <= 0L) return getString(R.string.just_started)
        val minutes = ((System.currentTimeMillis() - started) / 60_000).toInt()
        if (minutes < 1) return getString(R.string.just_started)
        val text = if (minutes < 60) "$minutes min" else "${minutes / 60} h ${minutes % 60} min"
        return getString(R.string.in_the_saddle, text)
    }

    companion object {
        /** Starts a ride from outside the screen: [BootReceiver], phone-setup/ride-setup.sh start. */
        const val EXTRA_START_RIDE = "start_ride"
        private const val LOW_BATTERY = 20
    }
}
