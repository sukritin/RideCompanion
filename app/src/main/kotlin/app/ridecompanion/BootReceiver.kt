package app.ridecompanion

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings

/**
 * The phone restarted (bike switched off and on) in the middle of a ride: bring the ride back, so the rider
 * lands on Google Maps with the panel without touching the phone. Ride Companion may open a screen from the
 * background here because it holds "display over other apps".
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        if (!RideSettings(context).rideActive || !Settings.canDrawOverlays(context)) return
        context.startActivity(
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_START_RIDE, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
