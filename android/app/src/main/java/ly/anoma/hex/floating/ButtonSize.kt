package ly.anoma.hex.floating

import android.content.Context
import androidx.core.content.edit

/** The floating mic button's size in dp, chosen in Settings › Labs › Floating mic. [FloatingButtonService] reads it
 * each time its window is made, so a new size shows the next time a text field is in front. */
object ButtonSize {
    const val MIN = 32
    const val MAX = 72
    const val DEFAULT = 44

    /** A saved size within [MIN]..[MAX]; nothing saved is [DEFAULT]. */
    fun of(saved: Int?) = saved?.coerceIn(MIN, MAX) ?: DEFAULT
}

/** [ButtonSize] as saved in the floating mic's preferences (the file its dock is kept in). */
internal var Context.floatingButtonSize: Int
    get() = getSharedPreferences(FLOATING_PREFS, Context.MODE_PRIVATE)
        .let { ButtonSize.of(if (it.contains(SIZE_KEY)) it.getInt(SIZE_KEY, ButtonSize.DEFAULT) else null) }
    set(value) = getSharedPreferences(FLOATING_PREFS, Context.MODE_PRIVATE).edit { putInt(SIZE_KEY, ButtonSize.of(value)) }

internal const val FLOATING_PREFS = "floating"
private const val SIZE_KEY = "button_size_dp"
