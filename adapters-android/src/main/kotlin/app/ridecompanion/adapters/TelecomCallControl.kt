package app.ridecompanion.adapters

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.telecom.TelecomManager
import android.telephony.PhoneStateListener
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import app.ridecompanion.core.CallControl
import app.ridecompanion.core.CallState
import app.ridecompanion.core.Caller
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Answers, declines and places calls without becoming the default dialer.
 * Call audio goes to the paired Cardo headset through normal Bluetooth HFP.
 */
class TelecomCallControl(
    private val context: Context,
    /** Called right after we start an outgoing call, when the phone's call screen is about to appear. */
    private val onDialling: () -> Unit = {},
) : CallControl {

    private val telecom = context.getSystemService(TelecomManager::class.java)
    private val telephony = context.getSystemService(TelephonyManager::class.java)

    private val _callState = MutableStateFlow<CallState>(CallState.Idle)
    override val callState: StateFlow<CallState> = _callState

    // PhoneStateListener is deprecated on Android 12+, but it still works and covers Android 9-11 phones.
    // Swap for TelephonyCallback when minSdk moves to 31.
    @Suppress("DEPRECATION")
    private val phoneListener = object : PhoneStateListener() {
        @Deprecated("Deprecated in Java")
        override fun onCallStateChanged(state: Int, phoneNumber: String?) {
            val caller = Caller(name = lookupName(phoneNumber) ?: phoneNumber ?: "Unknown caller", number = phoneNumber)
            _callState.value = when (state) {
                TelephonyManager.CALL_STATE_RINGING -> CallState.Ringing(caller)
                TelephonyManager.CALL_STATE_OFFHOOK -> CallState.Active(
                    (_callState.value as? CallState.Ringing)?.caller ?: outgoing ?: caller, muted = false,
                )
                else -> CallState.Idle
            }
            if (state != TelephonyManager.CALL_STATE_OFFHOOK) outgoing = null
        }
    }

    @Suppress("DEPRECATION")
    fun start() {
        if (granted(Manifest.permission.READ_PHONE_STATE)) {
            telephony.listen(phoneListener, PhoneStateListener.LISTEN_CALL_STATE)
        }
    }

    @Suppress("DEPRECATION")
    fun stop() = telephony.listen(phoneListener, PhoneStateListener.LISTEN_NONE)

    @SuppressLint("MissingPermission")
    override fun answer(): Boolean {
        if (!granted(Manifest.permission.ANSWER_PHONE_CALLS)) return false
        telecom.acceptRingingCall()
        return true
    }

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    override fun decline(): Boolean {
        if (!granted(Manifest.permission.ANSWER_PHONE_CALLS)) return false
        return telecom.endCall()
    }

    /** The number we are dialling, so the call card shows the favourite's name rather than "Unknown caller". */
    private var outgoing: Caller? = null

    override fun call(number: String): Boolean {
        if (!granted(Manifest.permission.CALL_PHONE)) return false
        outgoing = Caller(lookupName(number) ?: number, number)
        context.startActivity(
            Intent(Intent.ACTION_CALL, Uri.fromParts("tel", number, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        onDialling()
        return true
    }

    private fun lookupName(number: String?): String? {
        if (number.isNullOrBlank() || !granted(Manifest.permission.READ_CONTACTS)) return null
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        context.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) return cursor.getString(0) }
        return null
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
