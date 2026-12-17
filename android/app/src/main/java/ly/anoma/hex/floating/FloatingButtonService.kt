package ly.anoma.hex.floating

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.InputMethod
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import androidx.annotation.RequiresApi
import androidx.core.content.edit
import ly.anoma.hex.speech.SpeechModel
import ly.anoma.hex.speech.SpeechPhase
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Hex's floating mic: an accessibility service that draws a small round button docked to the screen's left or right
 * side whenever an editable text field is focused in any app and a keyboard is up, and removes it otherwise. The button
 * is an accessibility overlay (no "Display over other apps" permission) that never takes focus, so tapping or dragging
 * it leaves the field focused and the keyboard up. Dragging it and letting go docks it to the nearer side, at the
 * height it was dropped above the keyboard ([ButtonDock]). A tap dictates ([FloatingDictation]): the button turns into
 * a [RecordingBar] at the same dock until the dictation ends, and that bar stays even if the field or the keyboard goes
 * meanwhile. */
class FloatingButtonService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private val update = Runnable {
        val top = keyboardTop()
        place(if (phase != SpeechPhase.Idle) top ?: Int.MAX_VALUE else top?.takeIf { hasDictatableField() })
    }
    /** The overlay window's view, holding [mic] and [bar] (one shows at a time), while it is shown. */
    private var button: FrameLayout? = null
    private var mic: View? = null
    private var bar: RecordingBar? = null
    /** The button's size in pixels ([floatingButtonSize]), read each time the window is made. */
    private var size = 0
    /** Made on the first tap, so the service costs nothing until then. */
    private var dictation: FloatingDictation? = null
    private var phase = SpeechPhase.Idle
    private val prefs by lazy { getSharedPreferences(FLOATING_PREFS, MODE_PRIVATE) }
    /** Where the button rests, cached in memory and persisted across restarts ([ButtonDock.saved], which also reads a top
     * or bottom dock saved by earlier builds). */
    private var cachedDock: Dock? = null
    private var dock: Dock
        get() = cachedDock ?: ButtonDock.saved(
            prefs.getString(EDGE, null),
            prefs.getFloat(FRACTION, ButtonDock.DEFAULT.fraction),
        ).also { cachedDock = it }
        set(value) {
            cachedDock = value
            prefs.edit { putString(EDGE, value.edge.name).putFloat(FRACTION, value.fraction) }
        }
    /** Where the button may go for the latest screen and keyboard; a drop snaps within it. */
    private var area = Bounds(0, 0, 0, 0)
    /** True from a drag's first move until its snap settles, so window changes don't yank the button meanwhile. */
    private var dragging = false
    private var snapAnimator: ValueAnimator? = null
    private val windowManager by lazy { getSystemService(WindowManager::class.java) }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    private fun scheduleUpdate() {
        main.removeCallbacks(update)
        main.postDelayed(update, SETTLE_MS)
    }

    // Events come in bursts as a field gains focus or the keyboard opens; one check after they settle is enough.
    override fun onAccessibilityEvent(event: AccessibilityEvent) = scheduleUpdate()

    /** The input method Android 13 gives this service (flagInputMethodEditor), which hears input start/finish (used by
     * [hasDictatableField] to avoid walking the view tree) and cursor moves in the focused field for Labs › Learn from
     * my fixes ([FloatingFixes]), so the service listens for no text events. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    override fun onCreateInputMethod(): InputMethod = object : InputMethod(this) {
        override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
            dictation?.cursorMoved()
            scheduleUpdate()
        }
        override fun onFinishInput() = scheduleUpdate()
        override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
                                       candidatesStart: Int, candidatesEnd: Int) { dictation?.cursorMoved() }
    }

    override fun onInterrupt() {}

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        scheduleUpdate()
    }

    /** Gives the speech model back when memory is short or nothing of Hex shows, as the keyboard does (HexKeyboard): with
     * another keyboard in use, Android tells only this service. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW) SpeechModel.releaseSoon()
    }

    override fun onDestroy() {
        main.removeCallbacks(update)
        cancelSnap()
        dictation?.close()
        phase = SpeechPhase.Idle
        place(null)
        super.onDestroy()
    }

    /** The top of the on-screen keyboard in screen pixels, or null while no keyboard is up. */
    private fun keyboardTop(): Int? = windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        ?.let { Rect().also(it::getBoundsInScreen).top }

    /** Shows the button at its [dock] (the bar, while dictating) for a keyboard whose top is at [keyboardTop] (beyond
     * the screen: none), or removes it when that is null. */
    @SuppressLint("RtlHardcoded") // x counts from the screen's left in every locale, as the keyboard's bounds do
    private fun place(keyboardTop: Int?) {
        val shown = button
        if (keyboardTop == null) {
            cancelSnap()
            if (shown != null) windowManager.removeView(shown)
            button = null; mic = null; bar = null
            dragging = false // a drag cut short by the keyboard closing may never see its release
            return
        }
        if (shown == null) size = dp(floatingButtonSize)
        val metrics = windowManager.maximumWindowMetrics
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        area = ButtonDock.bounds(metrics.bounds.width(), metrics.bounds.height(), insets.left, insets.top, insets.right,
            insets.bottom, keyboardTop, size, dp(MARGIN_DP))
        if (dragging) return
        val busy = phase != SpeechPhase.Idle
        val width = if (busy) dp(BAR_DP) * size / dp(ButtonSize.DEFAULT) else size
        val (x, y) = if (busy) ButtonDock.expanded(area, dock, size, width) else ButtonDock.position(area, dock)
        if (shown != null) {
            if (busy) ensureBar(shown)
            mic?.visibility = if (busy) View.GONE else View.VISIBLE
            bar?.visibility = if (busy) View.VISIBLE else View.GONE
            // Permission-free in an overlay: a long dictation outlasts the screen timeout, as in the keyboard.
            shown.keepScreenOn = busy
            return move(shown, x, y, width)
        }
        val params = WindowManager.LayoutParams(width, size,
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
        val window = FrameLayout(this).apply { keepScreenOn = busy }
        mic = dictateButton().also {
            it.visibility = if (busy) View.GONE else View.VISIBLE
            window.addView(it)
        }
        if (busy) ensureBar(window)
        button = window
        windowManager.addView(window, params)
    }

    /** Creates the [RecordingBar] lazily on the first dictation for this overlay window, so normal typing never
     * allocates the waveform, spinner or its drawables. */
    private fun ensureBar(window: FrameLayout): RecordingBar = bar ?: RecordingBar(
        this,
        cancel = { dictation?.cancel() },
        finish = { dictation?.finish() },
    ).also {
        // The bar keeps its design (BAR_DP by the default button size) and is scaled to the button, icons and all.
        it.scaleX = size.toFloat() / dp(ButtonSize.DEFAULT); it.scaleY = it.scaleX
        it.status(phase)
        window.addView(it, FrameLayout.LayoutParams(dp(BAR_DP), dp(ButtonSize.DEFAULT), Gravity.CENTER))
        bar = it
    }

    private fun cancelSnap() {
        snapAnimator?.cancel()
        snapAnimator = null
    }

    /** Moves the window to ([x], [y]) in screen pixels, [width] wide, if it is still shown. */
    private fun move(view: View, x: Int, y: Int, width: Int? = null) {
        val params = view.layoutParams as WindowManager.LayoutParams
        val wide = width ?: params.width
        if (!view.isAttachedToWindow || (params.x == x && params.y == y && params.width == wide)) return
        windowManager.updateViewLayout(view, params.apply { this.x = x; this.y = y; this.width = wide })
    }

    /** A dictation's phase changed: the bar shows its state, and the window becomes the bar or the button again. */
    private fun dictating(next: SpeechPhase) {
        phase = next
        bar?.status(next)
        main.removeCallbacks(update)
        update.run()
    }

    /** Drags the button with the finger once it moves past the touch slop, then snaps it to the nearer side on
     * release (or cancel). Anything shorter is a tap. */
    private fun dragToDock() = object : View.OnTouchListener {
        val slop = ViewConfiguration.get(this@FloatingButtonService).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            val window = button ?: return false
            val params = window.layoutParams as WindowManager.LayoutParams
            val dx = event.rawX - downX
            val dy = event.rawY - downY
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    cancelSnap()
                    downX = event.rawX; downY = event.rawY; startX = params.x; startY = params.y
                    moved = false
                    view.isPressed = true
                }
                MotionEvent.ACTION_MOVE -> if (moved || hypot(dx, dy) > slop) {
                    moved = true
                    dragging = true
                    view.isPressed = false
                    move(window, startX + dx.roundToInt(), startY + dy.roundToInt())
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.isPressed = false
                    if (moved) settle(window, ButtonDock.snap(area, params.x, params.y))
                    else if (event.actionMasked == MotionEvent.ACTION_UP) view.performClick()
                }
            }
            return true
        }
    }

    /** Docks the button at [to], sliding it there from where it was dropped. */
    private fun settle(view: View, to: Dock) {
        cancelSnap()
        dock = to
        val params = view.layoutParams as WindowManager.LayoutParams
        val (fromX, fromY) = params.x to params.y
        val (x, y) = ButtonDock.position(area, to)
        snapAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = SNAP_MS
            addUpdateListener {
                val t = it.animatedFraction
                move(view, fromX + ((x - fromX) * t).roundToInt(), fromY + ((y - fromY) * t).roundToInt())
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (snapAnimator === animation) {
                        snapAnimator = null
                        dragging = false
                    }
                }
            })
            start()
        }
    }

    /** [micButton] that dictates on a tap and docks elsewhere when dragged. */
    private fun dictateButton() = micButton(this, size).apply {
        setOnClickListener {
            (dictation ?: FloatingDictation(this@FloatingButtonService, ::dictating) { bar?.setLevel(it) }
                .also { dictation = it }).start()
        }
        setOnTouchListener(dragToDock())
    }

    private companion object {
        const val SETTLE_MS = 100L
        /** The recording bar's width beside a button of the default size: ✕, a waveform and ✓. */
        const val BAR_DP = 172
        const val MARGIN_DP = 12
        const val SNAP_MS = 150L
        const val EDGE = "dock_edge"
        const val FRACTION = "dock_fraction"
    }
}
