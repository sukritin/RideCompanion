package app.ridecompanion

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import app.ridecompanion.adapters.GoogleMapsNavigation
import app.ridecompanion.adapters.RideNotificationListener
import app.ridecompanion.core.Favourite
import app.ridecompanion.core.SafetyLevel
import app.ridecompanion.databinding.ActivityLauncherBinding

/**
 * The home screen. If everything is granted it starts the ride panel and hands the screen to Google Maps.
 * Otherwise it shows a one-time setup checklist with big buttons.
 */
class LauncherActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLauncherBinding
    private lateinit var settings: RideSettings
    private var safety = SafetyLevel.GENTLE

    private val runtimePermissions = buildList {
        add(Manifest.permission.READ_PHONE_STATE)
        add(Manifest.permission.ANSWER_PHONE_CALLS)
        add(Manifest.permission.CALL_PHONE)
        add(Manifest.permission.READ_CALL_LOG)
        add(Manifest.permission.READ_CONTACTS)
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLauncherBinding.inflate(layoutInflater)
        settings = RideSettings(this)
        setContentView(binding.root)

        binding.grantOverlay.setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        binding.grantNotifications.setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        binding.grantPhone.setOnClickListener { requestPermissions(runtimePermissions, 1) }
        binding.startRide.setOnClickListener { saveSetup(); startRide() }

        safety = settings.safetyLevel
        val safetyChips = mapOf(
            SafetyLevel.OFF to binding.safetyOff,
            SafetyLevel.GENTLE to binding.safetyGentle,
            SafetyLevel.STRICT to binding.safetyStrict,
        )
        fun showSafety() = safetyChips.forEach { (level, chip) -> OverlayPanel.setToggle(chip, level == safety) }
        safetyChips.forEach { (level, chip) -> chip.setOnClickListener { safety = level; showSafety() } }
        showSafety()

        binding.homeInput.setText(settings.home)
        binding.officeInput.setText(settings.office)
        binding.favouritesInput.setText(settings.favourites.joinToString("\n") { "${it.name}, ${it.number}" })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        val overlayOk = Settings.canDrawOverlays(this)
        val notificationsOk = notificationAccessGranted()
        val phoneOk = runtimePermissions.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
        binding.grantOverlay.visibility = if (overlayOk) View.GONE else View.VISIBLE
        binding.grantNotifications.visibility = if (notificationsOk) View.GONE else View.VISIBLE
        binding.grantPhone.visibility = if (phoneOk) View.GONE else View.VISIBLE

        // Stay on this screen on first run, while something is still to grant, or when the rider asked for setup.
        val setupRequested = intent.getBooleanExtra(EXTRA_SETUP, false)
        if (overlayOk && notificationsOk && phoneOk && settings.setupDone && !setupRequested) startRide()
    }

    private fun saveSetup() {
        settings.setupDone = true
        settings.safetyLevel = safety
        intent.removeExtra(EXTRA_SETUP)
        settings.home = binding.homeInput.text.toString()
        settings.office = binding.officeInput.text.toString()
        settings.favourites = binding.favouritesInput.text.toString().lines().mapNotNull { line ->
            val parts = line.split(',').map { it.trim() }
            if (parts.size == 2 && parts[1].isNotEmpty()) Favourite(parts[0], parts[1]) else null
        }
    }

    private fun startRide() {
        if (!Settings.canDrawOverlays(this)) return
        ContextCompat.startForegroundService(this, Intent(this, RideService::class.java))
        GoogleMapsNavigation(this).showMap()
    }

    private fun notificationAccessGranted(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, "enabled_notification_listeners").orEmpty()
        val ours = ComponentName(this, RideNotificationListener::class.java).flattenToString()
        return enabled.split(':').any { it == ours }
    }

    companion object {
        /** Set by the panel (hold the speed readout) to open setup instead of jumping straight to the ride. */
        const val EXTRA_SETUP = "setup"
    }
}
