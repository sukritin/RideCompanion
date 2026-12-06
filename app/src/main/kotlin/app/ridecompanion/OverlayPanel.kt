package app.ridecompanion

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.view.GestureDetector
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import app.ridecompanion.core.CallState
import app.ridecompanion.core.Destination
import app.ridecompanion.core.GestureMap
import app.ridecompanion.core.NowPlaying
import app.ridecompanion.core.PanelGesture
import app.ridecompanion.core.RideAction
import app.ridecompanion.core.RideController
import app.ridecompanion.databinding.PanelCallBinding
import app.ridecompanion.databinding.PanelConfirmBinding
import app.ridecompanion.databinding.PanelRidingBinding
import app.ridecompanion.databinding.PanelWhereToBinding
import kotlin.math.abs

/**
 * Design C1: a left-hand panel docked over Google Maps, sized for gloves.
 * The map side stays the live Google Maps app and keeps its own gestures.
 */
@SuppressLint("ClickableViewAccessibility")
class OverlayPanel(
    private val context: Context,
    private val controller: RideController,
    private val settings: RideSettings,
) {
    private val windowManager = context.getSystemService(WindowManager::class.java)
    // Services have no theme; wrap so layouts get the Ride Companion look.
    private val themed = ContextThemeWrapper(context, R.style.Theme_RideCompanion)
    private val inflater = LayoutInflater.from(themed)
    private val root = FrameLayout(themed)

    private val riding = PanelRidingBinding.inflate(inflater, root, false)
    private val whereTo = PanelWhereToBinding.inflate(inflater, root, false)
    private val confirm = PanelConfirmBinding.inflate(inflater, root, false)
    private val call = PanelCallBinding.inflate(inflater, root, false)

    private var callState: CallState = CallState.Idle
    private var current: View? = null
    private var attached = false
    private var pending: Destination? = null

    private val params = WindowManager.LayoutParams(
        context.resources.getDimensionPixelSize(R.dimen.panel_width),
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.START or Gravity.TOP }

    init {
        wireRiding()
        wireWhereTo()
        wireConfirm()
        call.answerButton.setOnClickListener { controller.handle(RideAction.AnswerCall) }
        call.declineButton.setOnClickListener { controller.handle(RideAction.DeclineCall) }
        show(riding.root)
    }

    fun show() {
        windowManager.addView(root, params)
        attached = true
    }

    fun hide() {
        if (attached) runCatching { windowManager.removeView(root) }
        attached = false
    }

    // ---- Rendering ----

    fun renderNowPlaying(now: NowPlaying?) {
        riding.trackTitle.text = now?.title ?: context.getString(R.string.nothing_playing)
        riding.trackArtist.text = now?.let { listOf(it.artist, it.source).filter(String::isNotBlank).joinToString(" · ") }.orEmpty()
        riding.playButton.setImageResource(if (now?.isPlaying == true) R.drawable.ic_pause else R.drawable.ic_play)
        riding.playButton.contentDescription = context.getString(if (now?.isPlaying == true) R.string.pause else R.string.play)
    }

    fun renderStatus(status: StatusState) {
        riding.speedText.text = status.speedKmh?.toString() ?: "–"
        riding.audioChip.text = context.getString(if (status.headsetConnected) R.string.headset_on else R.string.headset_off)
        riding.batteryChip.text = status.batteryPercent?.let { "$it%" } ?: "–"
    }

    fun renderCall(state: CallState) {
        callState = state
        when (state) {
            is CallState.Ringing -> {
                call.callerName.text = state.caller.name
                call.callerSub.setText(R.string.incoming_call)
                call.answerButton.visibility = View.VISIBLE
                call.declineButton.setText(R.string.decline)
                show(call.root)
            }
            is CallState.Active -> {
                call.callerName.text = state.caller.name
                call.callerSub.setText(R.string.on_call)
                call.answerButton.visibility = View.GONE
                call.declineButton.setText(R.string.end_call)
                show(call.root)
            }
            CallState.Idle -> if (current == call.root) show(riding.root)
        }
    }

    // ---- Screens ----

    private fun show(view: View) {
        if (current == view) return
        root.removeAllViews()
        root.addView(view)
        current = view
        // Destination screens widen the panel (design: 460 dp); riding and call screens stay narrow.
        val wide = view == whereTo.root || view == confirm.root
        params.width = context.resources.getDimensionPixelSize(if (wide) R.dimen.panel_width_wide else R.dimen.panel_width)
        if (attached) windowManager.updateViewLayout(root, params)
    }

    private fun wireRiding() {
        riding.playButton.setOnClickListener { controller.handle(RideAction.PlayPause) }
        riding.nextButton.setOnClickListener { controller.handle(RideAction.NextTrack) }
        riding.prevButton.setOnClickListener { controller.handle(RideAction.PreviousTrack) }
        riding.whereToButton.setOnClickListener { openWhereTo() }
        riding.whereToMic.setOnClickListener { openVoice() }

        val favButtons = listOf(riding.fav1, riding.fav2, riding.fav3)
        val favourites = settings.favourites
        favButtons.forEachIndexed { i, button ->
            val fav = favourites.getOrNull(i)
            button.visibility = if (fav == null) View.INVISIBLE else View.VISIBLE
            button.text = fav?.name
            // Long press to call, so a stray tap with a glove never dials.
            button.setOnClickListener { button.setText(R.string.hold_to_call) ; button.postDelayed({ button.text = fav?.name }, 1500) }
            button.setOnLongClickListener { fav?.let { controller.handle(RideAction.CallFavourite(it)) }; true }
        }

        val detector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                val start = e1 ?: return false
                val dx = e2.x - start.x
                val dy = e2.y - start.y
                val gesture = when {
                    abs(dx) > abs(dy) && abs(dx) > SWIPE_MIN -> if (dx < 0) PanelGesture.SWIPE_LEFT else PanelGesture.SWIPE_RIGHT
                    abs(dy) > SWIPE_MIN -> if (dy < 0) PanelGesture.SWIPE_UP else PanelGesture.SWIPE_DOWN
                    else -> return false
                }
                GestureMap.actionFor(gesture, callState)?.let(controller::handle)
                return true
            }
            override fun onLongPress(e: MotionEvent) = openVoice()
        })
        riding.mediaCard.setOnTouchListener { _, event -> detector.onTouchEvent(event) }
    }

    private fun wireWhereTo() {
        whereTo.closeButton.setOnClickListener { show(riding.root) }
        whereTo.searchButton.setOnClickListener {
            show(riding.root)
            controller.handle(RideAction.OpenMapSearch)
        }
        whereTo.micButton.setOnClickListener { openVoice() }
    }

    private fun openWhereTo() {
        whereTo.placesList.removeAllViews()
        val places = settings.savedPlaces()
        whereTo.emptyText.visibility = if (places.isEmpty()) View.VISIBLE else View.GONE
        places.forEach { place ->
            val row = inflater.inflate(R.layout.item_place, whereTo.placesList, false) as Button
            row.text = place.label
            row.setOnClickListener { openConfirm(place) }
            whereTo.placesList.addView(row)
        }
        show(whereTo.root)
    }

    private fun wireConfirm() {
        confirm.backButton.setOnClickListener { openWhereTo() }
        confirm.startButton.setOnClickListener {
            val dest = pending ?: return@setOnClickListener
            val chosen = dest.copy(avoidTolls = confirm.avoidTolls.isChecked, avoidHighways = confirm.avoidHighways.isChecked)
            settings.remember(chosen)
            show(riding.root)
            controller.handle(RideAction.Navigate(chosen))
        }
    }

    private fun openConfirm(destination: Destination) {
        pending = destination
        confirm.destinationName.text = destination.label
        show(confirm.root)
    }

    /** Google Assistant: "navigate to…", "call…". Ride Companion's own voice commands come in Phase 3. */
    private fun openVoice() {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VOICE_COMMAND).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    companion object {
        private const val SWIPE_MIN = 80f
    }
}
