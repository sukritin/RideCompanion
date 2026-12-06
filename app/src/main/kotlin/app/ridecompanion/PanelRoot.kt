package app.ridecompanion

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.widget.FrameLayout
import app.ridecompanion.core.PanelGesture
import app.ridecompanion.core.TouchFilter
import kotlin.math.abs

/**
 * Root of the left panel. Sees every touch before the buttons do, so it can:
 *  - drop presses too short to be a finger (rain, vibration),
 *  - turn a drag that starts anywhere, even on a button, into a swipe,
 *  - report taps outside the panel (on the Google Maps side).
 */
@SuppressLint("ViewConstructor")
class PanelRoot(
    context: Context,
    private val onGesture: (PanelGesture) -> Unit,
    private val onOutsideTap: () -> Unit,
    /** Any finger on the panel, used to push back the auto-hide. */
    private val onAnyTouch: () -> Unit,
) : FrameLayout(context) {

    private val density = resources.displayMetrics.density
    private val interceptSlop = INTERCEPT_DP * density
    private val swipeMin = SWIPE_MIN_DP * density

    private var downX = 0f
    private var downY = 0f

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_OUTSIDE -> { onOutsideTap(); return true }
            MotionEvent.ACTION_DOWN -> onAnyTouch()
            MotionEvent.ACTION_UP -> if (!TouchFilter.isDeliberate(ev.eventTime - ev.downTime)) {
                // Too short to be a finger: tell the children it never happened.
                val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                super.dispatchTouchEvent(cancel)
                cancel.recycle()
                return true
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = ev.x; downY = ev.y }
            // A scrolling list asks us not to intercept before the finger gets this far, so lists still scroll.
            MotionEvent.ACTION_MOVE ->
                if (abs(ev.x - downX) > interceptSlop || abs(ev.y - downY) > interceptSlop) return true
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = ev.x; downY = ev.y }
            MotionEvent.ACTION_UP -> {
                val dx = ev.x - downX
                val dy = ev.y - downY
                when {
                    abs(dx) >= abs(dy) && abs(dx) > swipeMin ->
                        onGesture(if (dx < 0) PanelGesture.SWIPE_LEFT else PanelGesture.SWIPE_RIGHT)
                    abs(dy) > swipeMin ->
                        onGesture(if (dy < 0) PanelGesture.SWIPE_UP else PanelGesture.SWIPE_DOWN)
                }
            }
        }
        return true
    }

    private companion object {
        const val INTERCEPT_DP = 24f
        const val SWIPE_MIN_DP = 64f
    }
}
