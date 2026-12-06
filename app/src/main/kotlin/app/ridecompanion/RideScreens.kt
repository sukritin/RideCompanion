package app.ridecompanion

import android.content.Context
import android.content.Intent

/**
 * The panel floats over Google Maps, not over Ride Companion's own screens. Each screen reports when it is
 * visible; the panel hides while any of them is, and comes back when the last one leaves. Counting (rather than
 * each screen toggling the panel) matters because a new screen starts before the old one stops.
 */
object RideScreens {
    private var visible = 0

    fun started(context: Context) {
        if (visible++ == 0) panelAction(context, RideService.ACTION_HIDE_PANEL)
    }

    fun stopped(context: Context) {
        visible = (visible - 1).coerceAtLeast(0)
        if (visible == 0) panelAction(context, RideService.ACTION_SHOW_PANEL)
    }

    private fun panelAction(context: Context, action: String) {
        if (!RideSettings(context).rideActive) return
        runCatching { context.startService(Intent(context, RideService::class.java).setAction(action)) }
    }
}
