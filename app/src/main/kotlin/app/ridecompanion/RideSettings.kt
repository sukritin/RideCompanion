package app.ridecompanion

import android.content.Context
import app.ridecompanion.core.Destination
import app.ridecompanion.core.Favourite
import app.ridecompanion.core.SafetyLevel

enum class PlaceKind { HOME, OFFICE, RECENT }

data class SavedPlace(val destination: Destination, val kind: PlaceKind)

/** Rider settings kept on the device. Small and plain on purpose. */
class RideSettings(context: Context) {

    private val prefs = context.getSharedPreferences("ride_settings", Context.MODE_PRIVATE)

    /** True once the rider has pressed Start riding on the setup screen. */
    var setupDone: Boolean
        get() = prefs.getBoolean("setup_done", false) || home.isNotEmpty() || favourites.isNotEmpty()
        set(value) = prefs.edit().putBoolean("setup_done", value).apply()

    /**
     * True from "Start riding" until End ride (or holding the speed readout). While true, a phone restart
     * brings the ride back by itself ([BootReceiver]).
     */
    var rideActive: Boolean
        get() = prefs.getBoolean("ride_active", false)
        set(value) = prefs.edit().putBoolean("ride_active", value).apply()

    /** When the current ride started (ms since epoch), 0 when no ride. Survives restarts like [rideActive]. */
    var rideStartedAt: Long
        get() = prefs.getLong("ride_started_at", 0L)
        set(value) = prefs.edit().putLong("ride_started_at", value).apply()

    var home: String
        get() = prefs.getString("home", "").orEmpty()
        set(value) = prefs.edit().putString("home", value.trim()).apply()

    var office: String
        get() = prefs.getString("office", "").orEmpty()
        set(value) = prefs.edit().putString("office", value.trim()).apply()

    var look: Look
        get() = runCatching { Look.valueOf(prefs.getString("look", null).orEmpty()) }.getOrDefault(Look.AUTO)
        set(value) = prefs.edit().putString("look", value.name).apply()

    var safetyLevel: SafetyLevel
        get() = runCatching { SafetyLevel.valueOf(prefs.getString("safety", null).orEmpty()) }
            .getOrDefault(SafetyLevel.GENTLE)
        set(value) = prefs.edit().putString("safety", value.name).apply()

    /** Up to three favourites, stored as "name|number" lines. */
    var favourites: List<Favourite>
        get() = prefs.getString("favourites", "").orEmpty().lines()
            .mapNotNull { line -> line.split('|').takeIf { it.size == 2 }?.let { Favourite(it[0], it[1]) } }
        set(value) = prefs.edit()
            .putString("favourites", value.take(3).joinToString("\n") { "${it.name}|${it.number}" })
            .apply()

    // ---- Rider (onboarding, Garage > Rider) ----

    var riderName: String
        get() = prefs.getString("rider_name", "").orEmpty()
        set(value) = prefs.edit().putString("rider_name", value.trim().take(40)).apply()

    /** As typed, without the country code (shown as "+91" beside the field). */
    var riderPhone: String
        get() = prefs.getString("rider_phone", "").orEmpty()
        set(value) = prefs.edit().putString("rider_phone", value.filter { it.isDigit() || it == ' ' }.trim().take(16)).apply()

    var sharePhone: Boolean
        get() = prefs.getBoolean("share_phone", true)
        set(value) = prefs.edit().putBoolean("share_phone", value).apply()

    /** First run done: rider named, access walked through, places offered. */
    var onboarded: Boolean
        get() = prefs.getBoolean("onboarded", false) && riderName.isNotBlank()
        set(value) = prefs.edit().putBoolean("onboarded", value).apply()

    /** The group this phone is in, so a restart rejoins it. Empty when not in one. */
    var groupCode: String
        get() = prefs.getString("group_code", "").orEmpty()
        set(value) = prefs.edit().putString("group_code", value).apply()

    /** What the group sees: the name, and the number only when shared. */
    val profile: app.ridecompanion.core.RiderProfile
        get() {
            val digits = riderPhone.filter { it.isDigit() }
            val phone = if (sharePhone && digits.length >= 8) {
                if (digits.length == 10) "+91$digits" else "+$digits"
            } else null
            return app.ridecompanion.core.RiderProfile(riderName.ifBlank { "Rider" }, phone)
        }

    /** Last two destinations, newest first. */
    val recents: List<String>
        get() = prefs.getString("recents", "").orEmpty().lines().filter { it.isNotBlank() }

    fun remember(destination: Destination) {
        if (destination.query == home || destination.query == office) return
        val updated = (listOf(destination.query) + recents.filter { it != destination.query }).take(2)
        prefs.edit().putString("recents", updated.joinToString("\n")).apply()
    }

    fun savedPlaces(homeLabel: String, officeLabel: String): List<SavedPlace> = buildList {
        if (home.isNotEmpty()) add(SavedPlace(Destination(homeLabel, home), PlaceKind.HOME))
        if (office.isNotEmpty()) add(SavedPlace(Destination(officeLabel, office), PlaceKind.OFFICE))
        recents.forEach { add(SavedPlace(Destination(it, it), PlaceKind.RECENT)) }
    }
}
