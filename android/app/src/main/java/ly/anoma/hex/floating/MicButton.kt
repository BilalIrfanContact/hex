package ly.anoma.hex.floating

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.widget.ImageView
import ly.anoma.hex.R
import kotlin.math.roundToInt

/** The floating mic's button: Hex's app icon in a circle, the white hexagon mark ([R.drawable.hex_mark]) on the
 * launcher icon's near-black ([R.color.launcher_background]), the same in light and dark mode. The rule outline keeps
 * its edge visible over a dark app; it is [size] pixels across. [FloatingButtonService] adds what a tap and a drag do,
 * and Settings › Labs › Floating mic previews it. */
internal fun micButton(context: Context, size: Int) = ImageView(context).apply {
    fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
    fun oval(alpha: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(context.getColor(R.color.launcher_background))
        setStroke(dp(1), context.getColor(R.color.rule))
        this.alpha = alpha
    }
    setImageResource(R.drawable.hex_mark)
    fitMark(size)
    background = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), oval(PRESSED_ALPHA))
        addState(intArrayOf(), oval(255))
    }
    contentDescription = context.getString(R.string.home_dictate)
}

/** Pads the mark in a [size]-pixel button by a quarter of it, about the launcher icon's 26% inset. */
internal fun ImageView.fitMark(size: Int) {
    val pad = size / 4
    setPadding(pad, pad, pad, pad)
}

/** A pressed button lets a little of the app through, as no light-and-dark pressed colour suits the dark circle. */
private const val PRESSED_ALPHA = 200
