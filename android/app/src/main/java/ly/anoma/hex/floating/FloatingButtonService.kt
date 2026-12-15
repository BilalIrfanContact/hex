package ly.anoma.hex.floating

import android.accessibilityservice.AccessibilityService
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.ImageView
import ly.anoma.hex.R
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Hex's floating mic: an accessibility service that draws a small round mic button docked to a screen edge whenever
 * an editable text field is focused in any app and a keyboard is up, and removes it otherwise. The button is an
 * accessibility overlay (no "Display over other apps" permission) that never takes focus, so tapping or dragging it
 * leaves the field focused and the keyboard up. Dragging it and letting go docks it to the nearest edge of the screen
 * above the keyboard ([ButtonDock]). A tap types a stand-in word at the cursor until dictation lands. */
class FloatingButtonService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private val update = Runnable { place(keyboardTop()?.takeIf { focusedEditable() != null }) }
    private var button: View? = null
    private val prefs by lazy { getSharedPreferences("floating", MODE_PRIVATE) }
    /** Where the button rests, remembered across shows and restarts. By default a third of the way down the right
     * edge, clear of chat apps' compose row and send button. */
    private var dock: Dock
        get() = Dock(Edge.entries.firstOrNull { it.name == prefs.getString(EDGE, null) } ?: Edge.RIGHT,
            prefs.getFloat(FRACTION, 1 / 3f))
        set(value) = prefs.edit().putString(EDGE, value.edge.name).putFloat(FRACTION, value.fraction).apply()
    /** Where the button may go for the latest screen and keyboard; a drop snaps within it. */
    private var area = Bounds(0, 0, 0, 0)
    /** True from a drag's first move until its snap settles, so window changes don't yank the button meanwhile. */
    private var dragging = false
    private val windowManager by lazy { getSystemService(WindowManager::class.java) }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    // Events come in bursts as a field gains focus or the keyboard opens; one check after they settle is enough.
    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        main.removeCallbacks(update)
        main.postDelayed(update, SETTLE_MS)
    }

    override fun onInterrupt() {}

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        main.removeCallbacks(update)
        main.postDelayed(update, SETTLE_MS)
    }

    override fun onDestroy() {
        main.removeCallbacks(update)
        place(null)
        super.onDestroy()
    }

    /** The top of the on-screen keyboard in screen pixels, or null while no keyboard is up. */
    private fun keyboardTop(): Int? = windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        ?.let { Rect().also(it::getBoundsInScreen).top }

    /** Shows the button at its [dock] for a keyboard whose top is at [keyboardTop], or removes it when that is null. */
    @SuppressLint("RtlHardcoded") // x counts from the screen's left in every locale, as the keyboard's bounds do
    private fun place(keyboardTop: Int?) {
        val shown = button
        if (keyboardTop == null) {
            if (shown != null) windowManager.removeView(shown)
            button = null
            dragging = false // a drag cut short by the keyboard closing may never see its release
            return
        }
        val metrics = windowManager.maximumWindowMetrics
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        area = ButtonDock.bounds(metrics.bounds.width(), metrics.bounds.height(), insets.left, insets.top, insets.right,
            insets.bottom, keyboardTop, dp(SIZE_DP), dp(MARGIN_DP))
        if (dragging) return
        val (x, y) = ButtonDock.position(area, dock)
        if (shown != null) return move(shown, x, y)
        val params = WindowManager.LayoutParams(dp(SIZE_DP), dp(SIZE_DP),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT).apply {
            // Screen coordinates from the top-left, as the keyboard's bounds and the insets are: the window itself
            // is not inset for the status bar or a cutout.
            gravity = Gravity.TOP or Gravity.LEFT
            this.x = x
            this.y = y
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            fitInsetsTypes = 0
        }
        button = micButton().also { windowManager.addView(it, params) }
    }

    /** Moves the button's window so its top-left is at ([x], [y]) in screen pixels, if it is still shown. */
    private fun move(view: View, x: Int, y: Int) {
        val params = view.layoutParams as WindowManager.LayoutParams
        if (!view.isAttachedToWindow || (params.x == x && params.y == y)) return
        windowManager.updateViewLayout(view, params.apply { this.x = x; this.y = y })
    }

    /** Drags the button with the finger once it moves past the touch slop, then snaps it to the nearest edge on
     * release (or cancel). Anything shorter is a tap. */
    private fun dragToDock() = object : View.OnTouchListener {
        val slop = ViewConfiguration.get(this@FloatingButtonService).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            val params = view.layoutParams as WindowManager.LayoutParams
            val dx = event.rawX - downX
            val dy = event.rawY - downY
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY; startX = params.x; startY = params.y
                    moved = false
                    view.isPressed = true
                }
                MotionEvent.ACTION_MOVE -> if (moved || hypot(dx, dy) > slop) {
                    moved = true
                    dragging = true
                    view.isPressed = false
                    move(view, startX + dx.roundToInt(), startY + dy.roundToInt())
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.isPressed = false
                    if (moved) settle(view, ButtonDock.snap(area, params.x, params.y))
                    else if (event.actionMasked == MotionEvent.ACTION_UP) view.performClick()
                }
            }
            return true
        }
    }

    /** Docks the button at [to], sliding it there from where it was dropped. */
    private fun settle(view: View, to: Dock) {
        dock = to
        val params = view.layoutParams as WindowManager.LayoutParams
        val (fromX, fromY) = params.x to params.y
        val (x, y) = ButtonDock.position(area, to)
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = SNAP_MS
            addUpdateListener {
                val t = it.animatedFraction
                move(view, fromX + ((x - fromX) * t).roundToInt(), fromY + ((y - fromY) * t).roundToInt())
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) { dragging = false }
            })
            start()
        }
    }

    /** The keyboard's round key look (key fill, pressed fill, ink mic) with a rule outline, as it sits over the app. */
    private fun micButton() = ImageView(this).apply {
        setImageResource(R.drawable.ic_mic)
        imageTintList = ColorStateList.valueOf(getColor(R.color.ink))
        val pad = dp(11)
        setPadding(pad, pad, pad, pad)
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), oval(R.color.pressed))
            addState(intArrayOf(), oval(R.color.key))
        }
        contentDescription = getString(R.string.home_dictate)
        // "hello" stands in for dictated text until dictation lands in the next slice.
        setOnClickListener {
            val field = focusedEditable()
            Log.i(TAG, when {
                field == null -> "no field"
                insertAtCursor(field, "hello") -> "inserted"
                else -> "refused"
            })
        }
        setOnTouchListener(dragToDock())
    }

    private fun oval(fill: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(getColor(fill))
        setStroke(dp(1), getColor(R.color.rule))
    }

    private companion object {
        const val TAG = "HexFloating"
        const val SETTLE_MS = 100L
        const val SIZE_DP = 44
        const val MARGIN_DP = 12
        const val SNAP_MS = 150L
        const val EDGE = "dock_edge"
        const val FRACTION = "dock_fraction"
    }
}
