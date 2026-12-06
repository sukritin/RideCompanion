package app.ridecompanion.adapters

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import app.ridecompanion.core.NavigationStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Notification access does two jobs: it lets [MediaSessionControl] see other apps' media sessions, and it lets us
 * read Google Maps' ongoing navigation notification (next turn, road, ETA), so the panel knows a route is running.
 * Nothing else from other notifications is read or kept.
 */
class RideNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        val current = runCatching { activeNotifications }.getOrNull().orEmpty().firstOrNull(::isNavigation)
        navigationFlow.value = current?.let(::toStatus)
    }

    override fun onListenerDisconnected() {
        navigationFlow.value = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (isNavigation(sbn)) navigationFlow.value = toStatus(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (isNavigation(sbn)) navigationFlow.value = null
    }

    private fun isNavigation(sbn: StatusBarNotification) =
        sbn.packageName == GoogleMapsNavigation.MAPS_PACKAGE && sbn.notification.category == Notification.CATEGORY_NAVIGATION

    private fun toStatus(sbn: StatusBarNotification): NavigationStatus {
        val extras = sbn.notification.extras
        fun text(key: String) = extras.getCharSequence(key)?.toString()?.trim().orEmpty()
        return NavigationStatus(
            nextStep = text(Notification.EXTRA_TITLE),
            road = text(Notification.EXTRA_TEXT),
            summary = text(Notification.EXTRA_SUB_TEXT),
        )
    }

    companion object {
        private val navigationFlow = MutableStateFlow<NavigationStatus?>(null)

        /** Lives in the companion because the system, not the app, creates the listener instance. */
        val navigation: StateFlow<NavigationStatus?> = navigationFlow
    }
}
