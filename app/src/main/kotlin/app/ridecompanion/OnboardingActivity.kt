package app.ridecompanion

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import app.ridecompanion.core.Favourite
import app.ridecompanion.databinding.ActivityOnboardingBinding
import app.ridecompanion.databinding.ItemAccessCardBinding
import app.ridecompanion.databinding.ItemFavouriteBinding
import app.ridecompanion.databinding.ItemPlaceBoardBinding
import app.ridecompanion.databinding.ModuleRiderFormBinding

/**
 * First run, three steps: who's riding (name, mobile, share it with the group), the three Android permissions,
 * then places and crew (optional). Ends on the home screen. Everything is also in the Garage afterwards.
 */
class OnboardingActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOnboardingBinding
    private lateinit var settings: RideSettings
    private var step = 1

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(Looks.theme(this))
        super.onCreate(savedInstanceState)
        binding = ActivityOnboardingBinding.inflate(layoutInflater)
        settings = RideSettings(this)
        setContentView(binding.root)

        RiderForm.bind(binding.riderForm, settings, garage = false)
        binding.riderNext.setOnClickListener {
            if (settings.riderName.isBlank()) {
                binding.riderForm.nameInput.error = getString(R.string.name_needed)
                binding.riderForm.nameInput.requestFocus()
                return@setOnClickListener
            }
            showStep(2)
        }
        binding.back.setOnClickListener { showStep(step - 1) }

        access(binding.accessOverlay, R.string.access_overlay_short, R.string.access_overlay_desc) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        access(binding.accessMusic, R.string.access_music_short, R.string.access_music_desc) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        access(binding.accessCalls, R.string.access_calls_short, R.string.access_calls_desc) {
            requestPermissions(Readiness.RUNTIME_PERMISSIONS, 1)
        }
        binding.accessNext.setOnClickListener { showStep(3) }

        place(binding.homeBoard, R.string.place_home_caps, settings.home) { settings.home = it }
        place(binding.officeBoard, R.string.place_office_caps, settings.office) { settings.office = it }
        crew.forEachIndexed { i, chip -> chip.root.setOnClickListener { pickContactFor(i) } }
        renderCrew()
        binding.skip.setOnClickListener { finishOnboarding() }
        binding.finish.setOnClickListener { finishOnboarding() }

        showStep(savedInstanceState?.getInt(STATE_STEP) ?: 1)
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
        outState.putInt(STATE_STEP, step)
    }

    @Deprecated("Back steps through onboarding")
    override fun onBackPressed() {
        if (step > 1) showStep(step - 1) else super.onBackPressed()
    }

    private fun showStep(next: Int) {
        step = next.coerceIn(1, 3)
        currentFocus?.let { getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(it.windowToken, 0) }
        binding.riderStep.visibility = if (step == 1) View.VISIBLE else View.GONE
        binding.accessStep.visibility = if (step == 2) View.VISIBLE else View.GONE
        binding.placesStep.visibility = if (step == 3) View.VISIBLE else View.GONE
        binding.back.visibility = if (step == 1) View.GONE else View.VISIBLE
        binding.logo.visibility = if (step == 1) View.VISIBLE else View.GONE
        listOf(binding.step1, binding.step2, binding.step3).forEachIndexed { i, bar ->
            bar.setBackgroundResource(
                when {
                    i + 1 == step -> R.drawable.bg_step_on
                    i + 1 < step -> R.drawable.bg_step_done
                    else -> R.drawable.bg_step_off
                },
            )
        }
        binding.stepText.text = getString(R.string.step_of, step)
        binding.title.setText(listOf(R.string.whos_riding, R.string.hand_over_keys, R.string.where_usually)[step - 1])
        binding.subtitle.setText(listOf(R.string.whos_riding_sub, R.string.hand_over_keys_sub, R.string.where_usually_sub)[step - 1])
    }

    private fun finishOnboarding() {
        settings.onboarded = true
        settings.setupDone = true
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
        finish()
    }

    // ---- Step 2: permissions ----

    private fun access(card: ItemAccessCardBinding, title: Int, desc: Int, grant: () -> Unit) {
        card.title.setText(title)
        card.desc.setText(desc)
        card.state.setOnClickListener { grant() }
    }

    private fun renderAccess() {
        listOf(
            binding.accessOverlay to Readiness.overlayAllowed(this),
            binding.accessMusic to Readiness.notificationAccess(this),
            binding.accessCalls to Readiness.runtimePermissionsGranted(this),
        ).forEach { (card, granted) ->
            card.state.setText(if (granted) R.string.done_caps else R.string.access_allow)
            card.state.setBackgroundResource(if (granted) 0 else R.drawable.bg_signal_pill)
            card.state.setTextColor(themeColor(if (granted) R.attr.rcText else R.attr.rcOnAccent))
            card.state.setCompoundDrawablesRelativeWithIntrinsicBounds(if (granted) R.drawable.ic_check else 0, 0, 0, 0)
            card.state.compoundDrawableTintList = android.content.res.ColorStateList.valueOf(themeColor(R.attr.rcText))
            card.state.isClickable = !granted
        }
    }

    // ---- Step 3: places and crew ----

    private fun place(board: ItemPlaceBoardBinding, title: Int, value: String, save: (String) -> Unit) {
        board.title.setText(title)
        board.input.setText(value)
        board.input.setHint(if (title == R.string.place_home_caps) R.string.add_home_address else R.string.add_office_address)
        fun style() {
            val filled = board.input.text.isNotBlank()
            board.root.setBackgroundResource(if (filled) R.drawable.bg_sign_board else R.drawable.bg_dashed_board)
            board.icon.setImageResource(if (filled) R.drawable.ic_check else R.drawable.ic_add)
        }
        style()
        board.root.setOnClickListener {
            board.input.requestFocus()
            getSystemService(InputMethodManager::class.java).showSoftInput(board.input, InputMethodManager.SHOW_IMPLICIT)
        }
        board.input.setOnEditorActionListener { v, actionId, _ ->
            if (actionId != EditorInfo.IME_ACTION_DONE) return@setOnEditorActionListener false
            v.clearFocus()
            getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(v.windowToken, 0)
            true
        }
        board.input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) { save(s.toString()); style() }
        })
    }

    private val crew: List<ItemFavouriteBinding> by lazy { listOf(binding.crew1, binding.crew2, binding.crew3) }
    private var pickingSlot = 0

    private val pickPhone = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (result.resultCode != RESULT_OK || uri == null) return@registerForActivityResult
        val columns = arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER)
        runCatching { contentResolver.query(uri, columns, null, null, null) }.getOrNull()?.use { c ->
            if (!c.moveToFirst()) return@use
            val number = c.getString(1)?.trim().orEmpty()
            if (number.isEmpty()) return@use
            val name = c.getString(0)?.replace(Regex("[|\\n\\r]+"), " ")?.trim().orEmpty().ifEmpty { number }
            val list = settings.favourites.toMutableList<Favourite?>()
            while (list.size < 3) list.add(null)
            list[pickingSlot] = Favourite(name, number)
            settings.favourites = list.filterNotNull()
            renderCrew()
        }
    }

    private fun pickContactFor(slot: Int) {
        pickingSlot = minOf(slot, settings.favourites.size)
        try {
            pickPhone.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.no_contacts_app, Toast.LENGTH_SHORT).show()
        }
    }

    private fun renderCrew() {
        val favourites = settings.favourites
        crew.forEachIndexed { i, chip ->
            val fav = favourites.getOrNull(i)
            if (fav != null) {
                chip.root.setBackgroundResource(R.drawable.bg_search_bar)
                chip.avatar.visibility = View.VISIBLE
                chip.avatar.text = fav.name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?"
                chip.name.text = fav.name
                chip.name.gravity = android.view.Gravity.START
            } else {
                chip.root.setBackgroundResource(R.drawable.bg_dashed_pill)
                chip.avatar.visibility = View.GONE
                chip.name.text = getString(R.string.add_caps)
                chip.name.gravity = android.view.Gravity.CENTER
            }
            chip.root.contentDescription = fav?.name ?: getString(R.string.add_to_crew)
        }
    }

    private companion object {
        const val STATE_STEP = "step"
    }
}

/** The rider form (name, mobile, share switch), shared by onboarding and Garage > Rider. Saves as you type. */
object RiderForm {
    fun bind(form: ModuleRiderFormBinding, settings: RideSettings, garage: Boolean) {
        form.nameInput.setText(settings.riderName)
        form.phoneInput.setText(settings.riderPhone)
        form.shareCheck.isChecked = settings.sharePhone
        form.shareSub.setText(if (garage) R.string.share_number_sub_garage else R.string.share_number_sub)
        form.nameInput.addTextChangedListener(saver { settings.riderName = it })
        form.phoneInput.addTextChangedListener(saver { settings.riderPhone = it })
        form.shareCheck.setOnCheckedChangeListener { _, on -> settings.sharePhone = on }
        form.shareRow.setOnClickListener { form.shareCheck.toggle() }
    }

    private fun saver(save: (String) -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        override fun afterTextChanged(s: Editable?) = save(s.toString())
    }
}
