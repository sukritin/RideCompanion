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

    var home: String
        get() = prefs.getString("home", "").orEmpty()
        set(value) = prefs.edit().putString("home", value.trim()).apply()

    var office: String
        get() = prefs.getString("office", "").orEmpty()
        set(value) = prefs.edit().putString("office", value.trim()).apply()

    var safetyLevel: SafetyLevel
        get() = runCatching { SafetyLevel.valueOf(prefs.getString("safety", null).orEmpty()) }
            .getOrDefault(SafetyLevel.GENTLE)
        set(value) = prefs.edit().putString("safety", value.name).apply()

    /** Route options, remembered from the last ride. */
    var avoidTolls: Boolean
        get() = prefs.getBoolean("avoid_tolls", false)
        set(value) = prefs.edit().putBoolean("avoid_tolls", value).apply()

    var avoidHighways: Boolean
        get() = prefs.getBoolean("avoid_highways", false)
        set(value) = prefs.edit().putBoolean("avoid_highways", value).apply()

    /** Up to three favourites, stored as "name|number" lines. */
    var favourites: List<Favourite>
        get() = prefs.getString("favourites", "").orEmpty().lines()
            .mapNotNull { line -> line.split('|').takeIf { it.size == 2 }?.let { Favourite(it[0], it[1]) } }
        set(value) = prefs.edit()
            .putString("favourites", value.take(3).joinToString("\n") { "${it.name}|${it.number}" })
            .apply()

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
