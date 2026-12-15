package ly.anoma.hex.floating

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.widget.ImageView
import ly.anoma.hex.R
import kotlin.math.roundToInt

/** The floating mic's button: the keyboard's round key look (key fill, pressed fill, ink mic) with a rule outline, as it
 * sits over the app. [FloatingButtonService] adds what a tap and a drag do. */
internal fun micButton(context: Context) = ImageView(context).apply {
    fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
    fun oval(fill: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(context.getColor(fill))
        setStroke(dp(1), context.getColor(R.color.rule))
    }
    setImageResource(R.drawable.ic_mic)
    imageTintList = ColorStateList.valueOf(context.getColor(R.color.ink))
    val pad = dp(11)
    setPadding(pad, pad, pad, pad)
    background = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), oval(R.color.pressed))
        addState(intArrayOf(), oval(R.color.key))
    }
    contentDescription = context.getString(R.string.home_dictate)
}
