package app.ridecompanion

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.Settings
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import app.ridecompanion.core.Favourite
import app.ridecompanion.core.SafetyLevel
import app.ridecompanion.databinding.ActivityGarageBinding

/**
 * The Garage: everything set once and rarely touched, as a rail of sections (Places, Crew, Safety, Access) with
 * the chosen one in a card. Home and Office, three favourites picked from contacts, the safety lock, and the
 * permissions Ride Companion needs. Everything saves as you go.
 */
class GarageActivity : AppCompatActivity() {

    private lateinit var binding: ActivityGarageBinding
    private lateinit var settings: RideSettings
    private var safety = SafetyLevel.GENTLE
    private var tab = 0

    private val tabs by lazy { listOf(binding.tabRider, binding.tabPlaces, binding.tabCrew, binding.tabSafety, binding.tabLook, binding.tabAccess) }
    private val sections by lazy {
        listOf(binding.riderSection, binding.placesSection, binding.crewSection, binding.safetySection, binding.lookSection, binding.accessSection)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(Looks.theme(this))
        super.onCreate(savedInstanceState)
        binding = ActivityGarageBinding.inflate(layoutInflater)
        settings = RideSettings(this)
        setContentView(binding.root)

        binding.grantOverlay.setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        binding.grantNotifications.setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        binding.grantPhone.setOnClickListener { requestPermissions(Readiness.RUNTIME_PERMISSIONS, 1) }
        binding.grantRotation.setOnClickListener { runCatching { startActivity(RotationLock.settingsIntent(this)) } }
        binding.back.setOnClickListener { finish() }

        // Opens on Access while something is still missing, otherwise on Rider (or the tab asked for).
        tab = savedInstanceState?.getInt(STATE_TAB)
            ?: intent.getIntExtra(EXTRA_TAB, -1).takeIf { it >= 0 }
            ?: if (Readiness.accessComplete(this)) 0 else 5
        tabs.forEachIndexed { i, t -> t.setOnClickListener { showTab(i) } }
        showTab(tab)

        safety = settings.safetyLevel
        val safetyChips = mapOf(
            SafetyLevel.OFF to binding.safetyOff,
            SafetyLevel.GENTLE to binding.safetyGentle,
            SafetyLevel.STRICT to binding.safetyStrict,
        )
        val ticks = mapOf(
            SafetyLevel.OFF to binding.safetyOffTick,
            SafetyLevel.GENTLE to binding.safetyGentleTick,
            SafetyLevel.STRICT to binding.safetyStrictTick,
        )
        fun showSafety() = safetyChips.forEach { (level, option) ->
            option.isSelected = level == safety
            ticks.getValue(level).visibility = if (level == safety) View.VISIBLE else View.INVISIBLE
        }
        safetyChips.forEach { (level, chip) ->
            chip.setOnClickListener { safety = level; settings.safetyLevel = level; showSafety() }
        }
        showSafety()

        wireLooks()
        RiderForm.bind(binding.riderForm, settings, garage = true)

        binding.homeInput.setText(settings.home)
        binding.officeInput.setText(settings.office)
        wireBoard(binding.homeBoard, binding.homeInput)
        wireBoard(binding.officeBoard, binding.officeInput)
        slots.forEachIndexed { i, slot ->
            slot.root.setOnClickListener { pickContactFor(i) }
            slot.remove.setOnClickListener { setFavourite(i, null) }
        }
        renderFavourites()
    }

    override fun onStart() {
        super.onStart()
        RideScreens.started(this)
    }

    override fun onStop() {
        RideScreens.stopped(this)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        renderAccess()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        renderAccess()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_TAB, tab)
    }

    private fun showTab(index: Int) {
        tab = index
        tabs.forEachIndexed { i, t -> t.isSelected = i == index }
        sections.forEachIndexed { i, s -> s.visibility = if (i == index) View.VISIBLE else View.GONE }
        currentFocus?.let { hideKeyboard(it) }
    }

    /** Each permission row says ON when granted, or offers ALLOW. */
    private fun renderAccess() {
        listOf(
            binding.grantOverlayState to Readiness.overlayAllowed(this),
            binding.grantNotificationsState to Readiness.notificationAccess(this),
            binding.grantPhoneState to Readiness.runtimePermissionsGranted(this),
            binding.grantRotationState to RotationLock.allowed(this),
        ).forEach { (state, granted) -> renderAccessState(state, granted) }
    }

    private fun renderAccessState(state: TextView, granted: Boolean) {
        state.setText(if (granted) R.string.access_on else R.string.access_allow)
        state.setBackgroundResource(if (granted) R.drawable.bg_chip_outline else R.drawable.bg_signal_pill)
        state.setTextColor(themeColor(if (granted) R.attr.rcText else R.attr.rcOnAccent))
        state.setCompoundDrawablesRelativeWithIntrinsicBounds(if (granted) R.drawable.dot_signal else 0, 0, 0, 0)
    }

    // ---- Look: picking one redraws the Garage in it straight away ----

    private fun wireLooks() {
        val tiles = mapOf(
            Look.AUTO to (binding.lookAuto to binding.lookAutoTick),
            Look.DAYLIGHT to (binding.lookDaylight to binding.lookDaylightTick),
            Look.NIGHT to (binding.lookNight to binding.lookNightTick),
            Look.CLASSIC to (binding.lookClassic to binding.lookClassicTick),
        )
        val current = settings.look
        tiles.forEach { (look, views) ->
            val (tile, tick) = views
            tile.isSelected = look == current
            tick.visibility = if (look == current) View.VISIBLE else View.INVISIBLE
            tile.setOnClickListener {
                if (look == settings.look) return@setOnClickListener
                val before = Looks.theme(this)
                settings.look = look
                if (Looks.theme(this) != before) recreate() else wireLooks()
            }
        }
    }

    // ---- Places: the sign board is the text field ----

    private fun wireBoard(board: View, input: EditText) {
        board.setOnClickListener {
            input.requestFocus()
            input.setSelection(input.text.length)
            getSystemService(InputMethodManager::class.java).showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }
        input.setOnEditorActionListener { v, actionId, _ ->
            if (actionId != EditorInfo.IME_ACTION_DONE) return@setOnEditorActionListener false
            savePlaces()
            v.clearFocus()
            hideKeyboard(v)
            true
        }
    }

    private fun savePlaces() {
        settings.home = binding.homeInput.text.toString().trim()
        settings.office = binding.officeInput.text.toString().trim()
    }

    private fun hideKeyboard(view: View) {
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(view.windowToken, 0)
    }

    /** Places are typed, so they are saved when the rider leaves the Garage. */
    override fun onPause() {
        super.onPause()
        savePlaces()
        settings.setupDone = true
        // In a group: the group sees the new name or number straight away.
        GroupSession.link(this).let { if (it.state.value != null) it.updateProfile(settings.profile) }
    }

    // ---- Favourites, picked from the phone's contacts ----

    private val slots by lazy { listOf(binding.favSlot1, binding.favSlot2, binding.favSlot3) }
    private var pickingSlot = 0

    /** The system contact picker, filtered to phone numbers; it grants read access to the one picked entry. */
    private val pickPhone = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (result.resultCode != RESULT_OK || uri == null) return@registerForActivityResult
        val columns = arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER)
        val cursor = runCatching { contentResolver.query(uri, columns, null, null, null) }.getOrNull()
        cursor?.use { c ->
            if (!c.moveToFirst()) return@use
            val number = c.getString(1)?.trim().orEmpty()
            if (number.isEmpty()) return@use
            // Stored as "name|number" lines, so keep those characters out of the name.
            val name = c.getString(0)?.replace(Regex("[|\\n\\r]+"), " ")?.trim().orEmpty().ifEmpty { number }
            setFavourite(pickingSlot, Favourite(name, number))
        }
    }

    private fun pickContactFor(slot: Int) {
        pickingSlot = slot
        try {
            pickPhone.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.no_contacts_app, Toast.LENGTH_SHORT).show()
        }
    }

    /** Saves straight away (no need to press Start riding); empty slots close up. */
    private fun setFavourite(slot: Int, favourite: Favourite?) {
        val list = settings.favourites.toMutableList<Favourite?>()
        while (list.size < slots.size) list.add(null)
        list[slot] = favourite
        settings.favourites = list.filterNotNull()
        renderFavourites()
    }

    private fun renderFavourites() {
        val favourites = settings.favourites
        slots.forEachIndexed { i, slot ->
            val fav = favourites.getOrNull(i)
            slot.name.text = fav?.name ?: getString(R.string.add_to_crew)
            slot.number.text = fav?.number.orEmpty()
            slot.number.visibility = if (fav == null) View.GONE else View.VISIBLE
            slot.avatar.text = fav?.name?.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "+"
            slot.remove.visibility = if (fav == null) View.GONE else View.VISIBLE
            slot.root.contentDescription = fav?.let { "${it.name}, ${it.number}" } ?: getString(R.string.add_to_crew)
        }
    }

    companion object {
        /** Open on this tab (0 Rider, 1 Places, 2 Crew, 3 Safety, 4 Look, 5 Access). */
        const val EXTRA_TAB = "tab"
        private const val STATE_TAB = "tab"
    }

}
