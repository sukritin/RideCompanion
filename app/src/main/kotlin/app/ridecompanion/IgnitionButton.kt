package app.ridecompanion

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.widget.FrameLayout
import kotlin.math.min

/**
 * The round RIDE button: a gauge ring of ticks around a dark disc, like an engine-start button on a cluster.
 * [progress] lights that share of the ticks in [ringColor] (readiness before a ride, a full ring during one).
 * Its children (icon, RIDE / MAP, the small line under it) sit in the middle.
 */
class IgnitionButton @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    FrameLayout(context, attrs) {

    private val density = resources.displayMetrics.density
    private val tickWidth = 10 * density
    private val ticks = DashPathEffect(floatArrayOf(2.5f * density, 6f * density), 0f)

    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = tickWidth; pathEffect = ticks; color = context.themeColor(R.attr.rcIgnitionTrack)
    }
    private val lit = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = tickWidth; pathEffect = ticks
    }
    private val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.themeColor(R.attr.rcIgnitionDisc) }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3 * density }
    private val arc = RectF()

    var ringColor: Int = context.themeColor(R.attr.rcIgnitionRing)
        set(value) { field = value; invalidate() }

    /** 0..1: share of the ring that is lit, starting at the top. */
    var progress: Float = 1f
        set(value) { field = value.coerceIn(0f, 1f); invalidate() }

    init {
        setWillNotDraw(false)
        isClickable = true
        isFocusable = true
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val outer = min(width, height) / 2f - tickWidth / 2f
        arc.set(cx - outer, cy - outer, cx + outer, cy + outer)
        canvas.drawArc(arc, 0f, 360f, false, track)
        lit.color = ringColor
        canvas.drawArc(arc, -90f, 360f * progress, false, lit)
        val inner = outer - tickWidth / 2f - 6 * density
        canvas.drawCircle(cx, cy, inner, disc)
        rim.color = ringColor
        canvas.drawCircle(cx, cy, inner, rim)
        super.onDraw(canvas)
    }
}
