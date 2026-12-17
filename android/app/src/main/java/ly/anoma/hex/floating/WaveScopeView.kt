package ly.anoma.hex.floating

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.view.View
import ly.anoma.hex.R
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** The wave's maths, free of Android types: the microphone level it shows and the shape of each ribbon. */
internal object Wave {
    /** A microphone level (rms, 0..1) as the wave's height, 0..1: the same curve the keyboard's dots use. */
    fun level(rms: Float) = (sqrt(rms.coerceAtLeast(0f)) * 3.2f).coerceIn(0f, 1f)

    /** [shown] eased towards [target] over [ms]: it rises within tens of milliseconds and falls over a quarter
     * second, so speech lifts the wave at once and a level that flickers between words doesn't make it jitter. */
    fun smooth(shown: Float, target: Float, ms: Long): Float {
        val tau = if (target > shown) ATTACK_MS else DECAY_MS
        return shown + (target - shown) * (1f - exp(-ms / tau))
    }

    /** How much of the wave's height reaches [x] of [width]: none at either end, all of it in the middle. */
    fun envelope(x: Float, width: Float) = if (width <= 0f) 0f else sin(PI * x / width).toFloat().coerceAtLeast(0f)

    private const val ATTACK_MS = 40f
    private const val DECAY_MS = 250f
}

/** The floating mic's recording wave: two sine ribbons, one solid and one half see-through, flowing in opposite
 * directions, tapering to a flat line at both ends and as tall as the voice ([push] gets the same level feed as the
 * keyboard's dots). A quiet room still moves it gently. It redraws on each frame only while it is drawn, so it stops
 * when hidden or detached. */
internal class WaveScopeView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val step = 2 * density
    private val waveScale = 9 * density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2 * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = context.getColor(R.color.ink)
    }
    private val path = Path()
    private val start = SystemClock.uptimeMillis()
    /** Precomputed [Wave.envelope] per horizontal step so [onDraw] avoids redundant trig calls each frame. */
    private var envelopes = FloatArray(0)
    private var target = 0f
    private var shown = 0f
    private var drawnAt = 0L

    /** The microphone's latest level (rms, 0..1). */
    fun push(rms: Float) { target = Wave.level(rms) }

    /** Back to a quiet room, at once. */
    fun clear() { target = 0f; shown = 0f; invalidate() }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0) { envelopes = FloatArray(0); return }
        val widthF = w.toFloat()
        val points = (widthF / step).toInt() + 1
        envelopes = FloatArray(points) { i -> Wave.envelope(i * step, widthF) }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); drawnAt = 0L; invalidate() }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        drawnAt = 0L
        if (isShown) invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        if (drawnAt != 0L) shown = Wave.smooth(shown, target, now - drawnAt)
        drawnAt = now
        val mid = height / 2f
        // A 2dp floor so silence still flows, up to nearly half the height while speaking.
        val reach = 2 * density + shown * (mid - 3 * density).coerceAtLeast(0f)
        val t = (now - start).toFloat()
        val env = envelopes
        if (env.isNotEmpty()) {
            for (r in RIBBONS.indices) {
                val ribbon = RIBBONS[r]
                val scale = reach * ribbon.amplitude
                val phase = t * ribbon.speed
                path.reset()
                for (i in env.indices) {
                    val x = i * step
                    val y = mid + sin(x / waveScale + phase) * env[i] * scale
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                paint.alpha = ribbon.alpha
                canvas.drawPath(path, paint)
            }
        }
        if (isShown) postInvalidateOnAnimation()
    }

    private class Ribbon(val amplitude: Float, val alpha: Int, val speed: Float)

    private companion object {
        /** Each ribbon's share of the height, opacity and phase speed per millisecond (its sign is its direction). */
        val RIBBONS = arrayOf(Ribbon(1f, (255 * 0.9f).toInt(), 0.01f), Ribbon(0.6f, (255 * 0.5f).toInt(), -0.014f))
    }
}
