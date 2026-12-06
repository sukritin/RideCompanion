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

    private val locationListener = LocationListener { location: Location ->
        val kmh = if (location.hasSpeed()) (location.speed * 3.6f).toInt() else null
        _state.update { it.copy(speedKmh = kmh) }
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
        }
        if (started) return
        started = true
        context.registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        audioManager.registerAudioDeviceCallback(audioCallback, null)
        refreshHeadset()
    }

    fun stop() {
        locationManager.removeUpdates(locationListener)
        if (!started) return
        started = false
        context.unregisterReceiver(batteryReceiver)
        audioManager.unregisterAudioDeviceCallback(audioCallback)
    }

    private fun refreshHeadset() {
        val connected = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        }
        _state.update { it.copy(headsetConnected = connected) }
    }
}
