package app.ridecompanion

import android.content.Context
import android.widget.Toast
import app.ridecompanion.adapters.FirebaseGroupLink
import app.ridecompanion.core.GroupLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

/**
 * The one group link for the whole app, shared by the Group screen and the ride service, so joining on the Group
 * screen and riding with the panel are the same session. Remembers the group's code so a restart rejoins it.
 */
object GroupSession {

    /** Where a shared link points; the page there opens the app (docs/join/index.html, GitHub Pages). */
    const val JOIN_URL = "https://sukritin.github.io/RideCompanion/join/?c="

    private var instance: GroupLink? = null

    fun link(context: Context): GroupLink {
        instance?.let { return it }
        val app = context.applicationContext
        val settings = RideSettings(app)
        val link = FirebaseGroupLink()
        instance = link
        var inGroup = false
        link.state.onEach { state ->
            if (state != null) {
                inGroup = true
                settings.groupCode = state.code
            } else if (inGroup) {
                // Ended by the lead, expired, or we left.
                inGroup = false
                if (settings.groupCode.isNotEmpty()) Toast.makeText(app, R.string.group_ended_toast, Toast.LENGTH_LONG).show()
                settings.groupCode = ""
            }
        }.launchIn(CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate))
        settings.groupCode.takeIf { it.isNotEmpty() }?.let(link::resume)
        return link
    }

    /** Leaves on purpose: no "group ended" toast. */
    fun leave(context: Context) {
        RideSettings(context).groupCode = ""
        instance?.leave()
    }

    fun shareLink(code: String) = JOIN_URL + code
}
