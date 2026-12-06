package app.ridecompanion

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.Surface

/**
 * Landscape lock for the ride: switches the phone's own rotation setting to landscape (as the rider would in quick
 * settings), so every app, Google Maps included, lays itself out sideways. The rider's own setting is saved first and
 * put back when the ride ends. Needs "Modify system settings" (Garage > Access, optional).
 *
 * Asking for landscape from the panel's overlay window instead turned the screen but, on Android 16+ (Galaxy S25),
 * left Google Maps drawing in portrait, rotated into a strip.
 */
object RotationLock {

    fun allowed(context: Context) = Settings.System.canWrite(context)

    fun settingsIntent(context: Context) =
        Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}"))

    fun engage(context: Context) {
        if (!allowed(context)) return
        val resolver = context.contentResolver
        val prefs = prefs(context)
        // Save the rider's setting once per ride (a restart mid-ride must not save our own landscape as theirs).
        if (!prefs.getBoolean(SAVED, false)) {
            prefs.edit()
                .putBoolean(SAVED, true)
                .putInt(AUTO, Settings.System.getInt(resolver, Settings.System.ACCELEROMETER_ROTATION, 1))
                .putInt(ROTATION, Settings.System.getInt(resolver, Settings.System.USER_ROTATION, Surface.ROTATION_0))
                .apply()
        }
        runCatching {
            Settings.System.putInt(resolver, Settings.System.ACCELEROMETER_ROTATION, 0)
            Settings.System.putInt(resolver, Settings.System.USER_ROTATION, Surface.ROTATION_90)
        }
    }

    /** Puts the rider's own rotation setting back. Safe to call when nothing was locked. */
    fun release(context: Context) {
        val prefs = prefs(context)
        if (!prefs.getBoolean(SAVED, false)) return
        if (allowed(context)) runCatching {
            val resolver = context.contentResolver
            Settings.System.putInt(resolver, Settings.System.USER_ROTATION, prefs.getInt(ROTATION, Surface.ROTATION_0))
            Settings.System.putInt(resolver, Settings.System.ACCELEROMETER_ROTATION, prefs.getInt(AUTO, 1))
        }
        prefs.edit().putBoolean(SAVED, false).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences("rotation_lock", Context.MODE_PRIVATE)

    private const val SAVED = "saved"
    private const val AUTO = "accelerometer_rotation"
    private const val ROTATION = "user_rotation"
}
