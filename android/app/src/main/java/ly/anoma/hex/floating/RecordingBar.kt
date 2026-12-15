package ly.anoma.hex.floating

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import ly.anoma.hex.R
import ly.anoma.hex.speech.SpeechPhase
import kotlin.math.roundToInt

/** The bar the floating mic turns into while it dictates, as tall as the button: ✕ ([cancel]), a flowing wave as tall
 * as the voice ([WaveScopeView]), and ✓ ([finish]), which shows a spinner while the text transcribes (✕ still cancels
 * then). It mirrors the keyboard's voice bar ([ly.anoma.hex.keyboard.VoiceBarView]): ✕ on a modifier key, ✓ on a plain
 * key, in a sheet-coloured well, here with the floating button's rule outline as it sits over the app.
 * [FloatingButtonService] shows it in the button's window while [status] is anything but idle. */
@SuppressLint("ViewConstructor") // built in code only, never inflated
internal class RecordingBar(context: Context, cancel: () -> Unit, finish: () -> Unit) : LinearLayout(context) {
    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
    private val ink = ColorStateList.valueOf(context.getColor(R.color.ink))
    private val scope = WaveScopeView(context)
    private val check = ImageView(context)
    private val spinner = ProgressBar(context, null, 0, android.R.style.Widget_Material_ProgressBar_Small)
    private val doneKey = key(R.color.key, R.string.keyboard_finish_dictation, finish).apply {
        check.setImageResource(R.drawable.ic_check); check.imageTintList = ink
        addView(check, FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
        spinner.indeterminateTintList = ink
        spinner.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(spinner, FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
    }

    init {
        orientation = HORIZONTAL
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        gravity = Gravity.CENTER_VERTICAL
        val pad = dp(4)
        setPadding(pad, pad, pad, pad)
        background = GradientDrawable().apply {
            setColor(context.getColor(R.color.sheet))
            cornerRadius = dp(22).toFloat()
            setStroke(dp(1), context.getColor(R.color.rule))
        }
        scope.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        scope.contentDescription = context.getString(R.string.keyboard_recording)
        val cancelKey = key(R.color.modifier, R.string.keyboard_cancel_dictation, cancel).apply {
            addView(ImageView(context).apply { setImageResource(R.drawable.ic_cancel); imageTintList = ink },
                FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
        }
        addView(cancelKey, LayoutParams(dp(36), dp(36)))
        addView(scope, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginStart = dp(6); marginEnd = dp(6) })
        addView(doneKey, LayoutParams(dp(36), dp(36)))
        status(SpeechPhase.Listening)
    }

    /** The wave follows the voice while [phase] records; while it transcribes it settles to a quiet flow and a
     * spinner takes ✓'s place. */
    fun status(phase: SpeechPhase) {
        val transcribing = phase == SpeechPhase.Transcribing
        if (transcribing) scope.clear()
        check.visibility = if (transcribing) GONE else VISIBLE
        spinner.visibility = if (transcribing) VISIBLE else GONE
        doneKey.isEnabled = !transcribing
        doneKey.contentDescription = context.getString(
            if (transcribing) R.string.keyboard_transcribing else R.string.keyboard_finish_dictation)
    }

    /** The microphone's latest level (rms, 0..1), which sets the wave's height. */
    fun setLevel(value: Float) = scope.push(value)

    /** A round key with [fill] that calls [tap], named [label] for TalkBack. */
    private fun key(fill: Int, label: Int, tap: () -> Unit) = FrameLayout(context).apply {
        contentDescription = context.getString(label)
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), oval(R.color.pressed))
            addState(intArrayOf(), oval(fill))
        }
        setOnClickListener { tap() }
    }

    private fun oval(fill: Int) = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(context.getColor(fill)) }
}
