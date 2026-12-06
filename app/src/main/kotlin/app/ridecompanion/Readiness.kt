package app.ridecompanion

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import app.ridecompanion.adapters.GoogleMapsNavigation
import app.ridecompanion.adapters.RideNotificationListener

/** What the home screen checks before a ride: access Ride Companion needs, and the rider's kit. */
object Readiness {

    val RUNTIME_PERMISSIONS: Array<String> = buildList {
        add(Manifest.permission.READ_PHONE_STATE)
        add(Manifest.permission.ANSWER_PHONE_CALLS)
        add(Manifest.permission.CALL_PHONE)
        add(Manifest.permission.READ_CALL_LOG)
        add(Manifest.permission.READ_CONTACTS)
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()

    fun overlayAllowed(context: Context) = Settings.canDrawOverlays(context)

    fun notificationAccess(context: Context): Boolean {
        val enabled = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
        val ours = ComponentName(context, RideNotificationListener::class.java).flattenToString()
        return enabled.split(':').any { it == ours }
    }

    fun runtimePermissionsGranted(context: Context) = RUNTIME_PERMISSIONS.all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    /** Everything a ride needs from Android; otherwise the Garage still has something to grant. */
    fun accessComplete(context: Context) =
        overlayAllowed(context) && notificationAccess(context) && runtimePermissionsGranted(context)

    /**
     * Google Maps may post notifications. Android 13+ asks per app; without it Maps never shows its navigation
     * notification, so the panel can't show the route, next turn or ETA.
     */
    fun mapsNotificationsOn(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 33) return true
        return context.packageManager.checkPermission(
            Manifest.permission.POST_NOTIFICATIONS, GoogleMapsNavigation.MAPS_PACKAGE,
        ) == PackageManager.PERMISSION_GRANTED
    }

    /** Google Maps' own notification settings, to switch them on. */
    fun mapsNotificationSettings() = android.content.Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, GoogleMapsNavigation.MAPS_PACKAGE)

    /** Name of the connected Bluetooth headset (the Cardo), or null when none is connected. */
    fun helmet(context: Context): String? {
        val audio = context.getSystemService(AudioManager::class.java)
        val headset = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                (Build.VERSION.SDK_INT >= 31 && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
        } ?: return null
        return headset.productName?.toString()?.trim().orEmpty().ifEmpty { "Connected" }
    }

    fun gpsOn(context: Context): Boolean =
        context.getSystemService(LocationManager::class.java).isProviderEnabled(LocationManager.GPS_PROVIDER)

    data class Battery(val percent: Int?, val charging: Boolean)

    fun battery(context: Context): Battery {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return Battery(null, false)
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        return Battery(if (level >= 0 && scale > 0) level * 100 / scale else null, charging)
    }

    /** The music app Ride Companion last controlled (remembered by the media adapter), by its name. */
    fun musicPlayer(context: Context): String? {
        val pkg = context.getSharedPreferences("media", Context.MODE_PRIVATE).getString("last_player", null) ?: return null
        val pm = context.packageManager
        // Only apps a rider can open (music players), not system services with a media session.
        if (pm.getLaunchIntentForPackage(pkg) == null) return null
        return runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrNull()
    }
}
