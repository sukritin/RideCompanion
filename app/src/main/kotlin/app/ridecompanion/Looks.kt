package app.ridecompanion

import android.content.Context
import android.content.res.Configuration
import android.util.TypedValue
import androidx.annotation.AttrRes
import androidx.annotation.ColorInt
import androidx.annotation.StyleRes

/** How Ride Companion looks. Picked in the Garage; Auto follows the phone's own light / dark mode. */
enum class Look { AUTO, DAYLIGHT, NIGHT, CLASSIC }

object Looks {

    /** The theme for the rider's choice right now (Auto: Daylight in light mode, Night cluster in dark mode). */
    @StyleRes
    fun theme(context: Context): Int = when (resolve(context)) {
        Look.DAYLIGHT -> R.style.Theme_RideCompanion_Daylight
        Look.NIGHT -> R.style.Theme_RideCompanion_Night
        else -> R.style.Theme_RideCompanion
    }

    fun resolve(context: Context): Look = when (val look = RideSettings(context).look) {
        Look.AUTO -> if (phoneIsDark(context)) Look.NIGHT else Look.DAYLIGHT
        else -> look
    }

    private fun phoneIsDark(context: Context) =
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
}

/** A colour role (?attr/rc…) from this context's theme. */
@ColorInt
fun Context.themeColor(@AttrRes attr: Int): Int {
    val value = TypedValue()
    theme.resolveAttribute(attr, value, true)
    return if (value.resourceId != 0) getColor(value.resourceId) else value.data
}
