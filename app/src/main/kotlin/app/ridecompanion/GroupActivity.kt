package app.ridecompanion

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import app.ridecompanion.adapters.GoogleMapsNavigation
import app.ridecompanion.core.GroupCode
import app.ridecompanion.core.GroupLink
import app.ridecompanion.core.GroupState
import app.ridecompanion.core.JoinResult
import app.ridecompanion.databinding.ActivityGroupBinding
import app.ridecompanion.databinding.ItemMemberRowBinding
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/**
 * Group ride. In a group: the code on a sign board, SHARE LINK, a QR code to scan at the meetup, who's in, and a guide
 * to Google Maps' own location sharing. Not in one: join by code, QR or a shared link, or start a new group.
 */
class GroupActivity : AppCompatActivity() {

    private lateinit var binding: ActivityGroupBinding
    private lateinit var settings: RideSettings
    private lateinit var link: GroupLink
    private var busy = false
    private var endArmedUntil = 0L
    private var qrFor: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(Looks.theme(this))
        super.onCreate(savedInstanceState)
        binding = ActivityGroupBinding.inflate(layoutInflater)
        settings = RideSettings(this)
        setContentView(binding.root)
        link = GroupSession.link(this)

        binding.back.setOnClickListener { finish() }
        binding.joinButton.setOnClickListener { join(binding.codeInput.text.toString()) }
        binding.codeInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) { join(binding.codeInput.text.toString()); true } else false
        }
        binding.startButton.setOnClickListener { start() }
        binding.scanButton.setOnClickListener { scan() }
        binding.ridingAs.setOnClickListener { startActivity(Intent(this, GarageActivity::class.java).putExtra(GarageActivity.EXTRA_TAB, 0)) }
        binding.myNumberCheck.setOnCheckedChangeListener { _, on -> settings.sharePhone = on }
        binding.myNumberRow.setOnClickListener { binding.myNumberCheck.toggle() }
        binding.shareLink.setOnClickListener { share() }
        binding.mapsSharing.setOnClickListener { mapsSharingGuide() }
        binding.endGroup.setOnClickListener { endOrLeave() }

        link.state.onEach(::render).launchIn(lifecycleScope)
        handleLink(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleLink(intent)
    }

    override fun onStart() {
        super.onStart()
        RideScreens.started(this)
    }

    override fun onResume() {
        super.onResume()
        binding.ridingAsName.text = settings.riderName.ifBlank { getString(R.string.name_hint) }
        binding.myNumberCheck.isChecked = settings.sharePhone
        // Name or number changed in the Garage while in a group: tell the group.
        if (link.state.value != null) link.updateProfile(settings.profile)
    }

    override fun onStop() {
        RideScreens.stopped(this)
        super.onStop()
    }

    /** ridecompanion://join/NH48KX or https://sukritin.github.io/RideCompanion/join/?c=NH48KX */
    private fun handleLink(intent: Intent?) {
        val uri = intent?.data ?: return
        val code = codeFrom(uri) ?: return
        intent.data = null
        if (link.state.value?.code == code) return
        binding.codeInput.setText(code)
        join(code)
    }

    private fun codeFrom(uri: Uri): String? {
        val raw = uri.getQueryParameter("c") ?: uri.lastPathSegment ?: return null
        return GroupCode.normalize(raw).takeIf(GroupCode::isValid)
    }

    private fun render(state: GroupState?) {
        binding.groupSection.visibility = if (state != null) View.VISIBLE else View.GONE
        binding.joinSection.visibility = if (state == null) View.VISIBLE else View.GONE
        binding.endGroup.visibility = if (state != null) View.VISIBLE else View.GONE
        if (state == null) return
        binding.endGroup.setText(if (state.isLead) R.string.end_group else R.string.leave_group)
        binding.codeBoard.text = state.code
        if (qrFor != state.code) {
            binding.qr.setImageBitmap(qr(GroupSession.shareLink(state.code)))
            qrFor = state.code
        }
        // Me first, then the lead, then everyone else by name.
        val members = state.riders.values.sortedWith(
            compareBy({ it.id != state.myId }, { it.id != state.leadId }, { it.name.lowercase() }),
        )
        binding.membersLabel.text = getString(R.string.in_the_group, members.size)
        binding.members.removeAllViews()
        members.forEachIndexed { i, rider ->
            val row = ItemMemberRowBinding.inflate(layoutInflater, binding.members, false)
            row.name.text = if (rider.id == state.myId) getString(R.string.you) else rider.name
            row.state.setText(
                when {
                    rider.id == state.leadId && rider.id == state.myId -> R.string.started_caps
                    rider.id == state.leadId -> R.string.lead_caps
                    else -> R.string.in_caps
                },
            )
            row.divider.visibility = if (i == members.lastIndex) View.GONE else View.VISIBLE
            binding.members.addView(row.root)
        }
    }

    private fun start() {
        if (busy) return
        if (!named()) return
        busy = true
        binding.startButton.setText(R.string.starting)
        lifecycleScope.launch {
            val code = link.create(settings.profile)
            busy = false
            binding.startButton.setText(R.string.start_new_group)
            if (code == null) showError(R.string.group_offline)
        }
    }

    private fun join(input: String) {
        if (busy) return
        val code = GroupCode.normalize(input)
        if (!GroupCode.isValid(code)) { showError(R.string.code_six); return }
        if (!named()) return
        hideKeyboard()
        busy = true
        binding.joinError.visibility = View.GONE
        binding.joinButton.setText(R.string.joining)
        lifecycleScope.launch {
            val result = link.join(code, settings.profile)
            busy = false
            binding.joinButton.setText(R.string.join_caps)
            when (result) {
                is JoinResult.Joined -> Unit
                JoinResult.NoSuchGroup -> showError(R.string.no_such_group)
                JoinResult.Expired -> showError(R.string.group_expired)
                is JoinResult.Failed -> showError(R.string.group_offline)
            }
        }
    }

    /** A group needs a name to show; send the rider to onboarding's first step if there isn't one. */
    private fun named(): Boolean {
        if (settings.riderName.isNotBlank()) return true
        startActivity(Intent(this, OnboardingActivity::class.java))
        return false
    }

    private fun showError(text: Int) {
        binding.joinError.setText(text)
        binding.joinError.visibility = View.VISIBLE
    }

    /** Google's code scanner: the camera opens in Google Play services, so Ride Companion needs no camera permission. */
    private fun scan() {
        GmsBarcodeScanning.getClient(this).startScan()
            .addOnSuccessListener { barcode ->
                val raw = barcode.rawValue ?: return@addOnSuccessListener
                val code = runCatching { codeFrom(Uri.parse(raw)) }.getOrNull() ?: GroupCode.normalize(raw)
                binding.codeInput.setText(code)
                join(code)
            }
            .addOnFailureListener { showError(R.string.group_offline) }
    }

    private fun share() {
        val code = link.state.value?.code ?: return
        val text = getString(R.string.share_text, code, GroupSession.shareLink(code))
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), getString(R.string.share_title)))
    }

    /** The lead ends the group for everyone (tap twice); anyone else just leaves it. */
    private fun endOrLeave() {
        val state = link.state.value ?: return
        if (state.isLead && System.currentTimeMillis() > endArmedUntil) {
            endArmedUntil = System.currentTimeMillis() + 4000
            android.widget.Toast.makeText(this, R.string.end_group_confirm, android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        GroupSession.leave(this)
    }

    private fun mapsSharingGuide() {
        AlertDialog.Builder(this)
            .setTitle(R.string.maps_sharing_title)
            .setMessage(R.string.maps_sharing_steps)
            .setPositiveButton(R.string.open_google_maps) { _, _ ->
                packageManager.getLaunchIntentForPackage(GoogleMapsNavigation.MAPS_PACKAGE)?.let(::startActivity)
            }
            .setNegativeButton(R.string.not_now, null)
            .show()
    }

    private fun hideKeyboard() {
        currentFocus?.let { getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(it.windowToken, 0) }
    }

    private fun qr(text: String): Bitmap {
        val size = 512
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 0))
        val pixels = IntArray(size * size) { i -> if (matrix[i % size, i / size]) Color.BLACK else Color.WHITE }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }
}
