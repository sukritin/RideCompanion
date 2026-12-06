package app.ridecompanion

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** What the status strip shows: speed, helmet audio, battery. */
data class StatusState(val speedKmh: Int? = null, val headsetConnected: Boolean = false, val batteryPercent: Int? = null)

class RideStatus(private val context: Context) {

    private val _state = MutableStateFlow(StatusState())
    val state: StateFlow<StatusState> = _state

    private val locationManager = context.getSystemService(LocationManager::class.java)
    private val audioManager = context.getSystemService(AudioManager::class.java)

    private val _fix = MutableStateFlow<Location?>(null)
    /** The latest GPS fix, for the group beacon. */
    val fix: StateFlow<Location?> = _fix

    private var gpsFixAt = 0L

    private val locationListener = LocationListener { location: Location ->
        val kmh = if (location.hasSpeed()) (location.speed * 3.6f).toInt() else null
        _state.update { it.copy(speedKmh = kmh) }
        gpsFixAt = SystemClock.elapsedRealtime()
        _fix.value = location
    }

    /**
     * Wi-Fi / cell position, only for the group beacon while GPS has no fix (indoors at the meetup, a tunnel),
     * so riders show up before they ride off. Every 30 s even when not moving (no distance filter), or a phone
     * sitting still indoors would stop reporting. Never used for the speed readout.
     */
    private val networkListener = LocationListener { location: Location ->
        if (SystemClock.elapsedRealtime() - gpsFixAt > GPS_STALE_MS) _fix.value = location
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (level >= 0) _state.update { it.copy(batteryPercent = level * 100 / scale) }
        }
    }

    // Bluetooth audio route (the Cardo) without needing Bluetooth permissions.
    private val audioCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = refreshHeadset()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = refreshHeadset()
    }

    private var started = false

    /** Safe to call again: picks up the location permission once it is granted. */
    @SuppressLint("MissingPermission")
    fun start() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            // GPS every 1 s for the speed readout; Google Maps is already using GPS, so the extra cost is small.
            // Asking again with the same listener replaces the earlier request. A phone without GPS throws.
            runCatching {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, locationListener, Looper.getMainLooper())
            }
            runCatching {
                if (_fix.value == null) {
                    locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                        ?.takeIf { SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < LAST_KNOWN_MAX_NS }
                        ?.let { _fix.value = it }
                }
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 30_000L, 0f, networkListener, Looper.getMainLooper())
            }
        }
        if (started) return
        started = true
        context.registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        audioManager.registerAudioDeviceCallback(audioCallback, null)
        refreshHeadset()
    }

    fun stop() {
        locationManager.removeUpdates(locationListener)
        locationManager.removeUpdates(networkListener)
        if (!started) return
        started = false
        context.unregisterReceiver(batteryReceiver)
        audioManager.unregisterAudioDeviceCallback(audioCallback)
    }

    private companion object {
        const val GPS_STALE_MS = 10_000L
        const val LAST_KNOWN_MAX_NS = 10 * 60 * 1_000_000_000L
    }

    private fun refreshHeadset() {
        val connected = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        }
        _state.update { it.copy(headsetConnected = connected) }
    }
}
