package app.ridecompanion

import android.content.Context
import app.ridecompanion.core.Destination
import app.ridecompanion.core.Favourite
import app.ridecompanion.core.SafetyLevel

/** Rider settings kept on the device. Small and plain on purpose. */
class RideSettings(context: Context) {

    private val prefs = context.getSharedPreferences("ride_settings", Context.MODE_PRIVATE)

    var home: String
        get() = prefs.getString("home", "").orEmpty()
        set(value) = prefs.edit().putString("home", value.trim()).apply()

    var office: String
        get() = prefs.getString("office", "").orEmpty()
        set(value) = prefs.edit().putString("office", value.trim()).apply()

    var safetyLevel: SafetyLevel
        get() = SafetyLevel.valueOf(prefs.getString("safety", SafetyLevel.GENTLE.name)!!)
        set(value) = prefs.edit().putString("safety", value.name).apply()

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

    fun savedPlaces(): List<Destination> = buildList {
        if (home.isNotEmpty()) add(Destination("Home", home))
        if (office.isNotEmpty()) add(Destination("Office", office))
        recents.forEach { add(Destination(it, it)) }
    }
}
