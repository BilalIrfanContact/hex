package ly.anoma.hex.floating

import android.accessibilityservice.AccessibilityService
import android.content.res.ColorStateList
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.ImageView
import ly.anoma.hex.R
import kotlin.math.roundToInt

/** Hex's floating mic: an accessibility service that draws a small round mic button just above the on-screen
 * keyboard, at the end side, whenever an editable text field is focused in any app and a keyboard is up, and removes
 * it otherwise. The button is an accessibility overlay (no "Display over other apps" permission) that never takes
 * focus, so tapping it leaves the field focused and the keyboard up. A tap only logs for now. */
class FloatingButtonService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private val update = Runnable { place(keyboardTop()?.takeIf { focusedEditable() != null }) }
    private var button: View? = null
    private val windowManager by lazy { getSystemService(WindowManager::class.java) }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    // Events come in bursts as a field gains focus or the keyboard opens; one check after they settle is enough.
    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        main.removeCallbacks(update)
        main.postDelayed(update, SETTLE_MS)
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        main.removeCallbacks(update)
        place(null)
        super.onDestroy()
    }

    /** The top of the on-screen keyboard in screen pixels, or null while no keyboard is up. */
    private fun keyboardTop(): Int? = windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        ?.let { Rect().also(it::getBoundsInScreen).top }

    /** Shows the button with its bottom just above [keyboardTop], or removes it when that is null. */
    private fun place(keyboardTop: Int?) {
        val shown = button
        if (keyboardTop == null) {
            if (shown != null) windowManager.removeView(shown)
            button = null
            return
        }
        val size = dp(SIZE_DP)
        val y = keyboardTop - size - dp(MARGIN_DP)
        if (shown != null) {
            val params = shown.layoutParams as WindowManager.LayoutParams
            if (params.y != y) windowManager.updateViewLayout(shown, params.apply { this.y = y })
            return
        }
        val params = WindowManager.LayoutParams(size, size, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT).apply {
            // Screen coordinates, as the keyboard's bounds are: no inset for the status bar or a cutout.
            gravity = Gravity.TOP or Gravity.END
            x = dp(MARGIN_DP)
            this.y = y
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            fitInsetsTypes = 0
        }
        button = micButton().also { windowManager.addView(it, params) }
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
        setOnClickListener { Log.i(TAG, "floating mic tapped") }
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
    }
}
