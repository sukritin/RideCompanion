package app.ridecompanion.adapters

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import app.ridecompanion.core.Destination
import app.ridecompanion.core.NavigationProvider
import app.ridecompanion.core.NavigationStatus
import kotlinx.coroutines.flow.StateFlow

/**
 * Drives the real Google Maps app. Ride Companion never draws its own map:
 * route, distance, ETA and traffic always come from Google Maps.
 */
class GoogleMapsNavigation(private val context: Context) : NavigationProvider {

    override val status: StateFlow<NavigationStatus?> = RideNotificationListener.navigation

    override fun startNavigation(destination: Destination): Boolean {
        val avoid = buildString {
            if (destination.avoidTolls) append('t')
            if (destination.avoidHighways) append('h')
        }
        // mode=l = two-wheeler routing.
        val uri = buildString {
            append("google.navigation:q=").append(Uri.encode(destination.query)).append("&mode=l")
            if (avoid.isNotEmpty()) append("&avoid=").append(avoid)
        }
        return launch(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).setPackage(MAPS_PACKAGE))
    }

    override fun openSearch(): Boolean =
        launch(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=")).setPackage(MAPS_PACKAGE))

    override fun showMap(): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(MAPS_PACKAGE) ?: return false
        return launch(intent)
    }

    private fun launch(intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        false
    }

    companion object {
        const val MAPS_PACKAGE = "com.google.android.apps.maps"
    }
}
