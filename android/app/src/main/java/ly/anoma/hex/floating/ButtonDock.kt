package ly.anoma.hex.floating

import kotlin.math.roundToInt

/** The side of the screen the floating mic rests against. */
enum class Edge { LEFT, RIGHT }

/** Where the floating mic rests: against [edge], [fraction] (0..1) of the way down the usable height. Kept as a fraction
 * rather than pixels so it survives rotation and keyboards of any height. */
data class Dock(val edge: Edge, val fraction: Float)

/** The range the button's top-left corner may take, in screen pixels: [minX]..[maxX] and [minY]..[maxY]. */
data class Bounds(val minX: Int, val minY: Int, val maxX: Int, val maxY: Int)

/** The floating mic's position maths, free of Android types so it can be unit-tested. [FloatingButtonService] gets
 * [bounds] for the current screen and keyboard, places the button with [position] (its recording bar with
 * [expanded]), and on a drop [snap]s it to the nearer side at the height it was dropped. It only ever docks left or
 * right: docked to the top or bottom (just above the keyboard) it looked glued to the keyboard. */
object ButtonDock {
    /** Where it rests on first run: a third of the way down the right side, clear of chat apps' compose row. */
    val DEFAULT = Dock(Edge.RIGHT, 1 / 3f)

    /** Where the button's top-left may go on a [width]×[height] screen: inside the system bars and cutout insets, above
     * [keyboardTop] (the effective bottom edge while the keyboard is up), and [margin] clear of all of them. */
    fun bounds(width: Int, height: Int, insetLeft: Int, insetTop: Int, insetRight: Int, insetBottom: Int,
               keyboardTop: Int, size: Int, margin: Int): Bounds {
        val minX = insetLeft + margin
        val minY = insetTop + margin
        val bottom = minOf(keyboardTop, height - insetBottom)
        // A screen too small for the button still gets a single valid spot rather than an inverted range.
        return Bounds(minX, minY, maxOf(minX, width - insetRight - margin - size), maxOf(minY, bottom - margin - size))
    }

    /** The button's top-left in screen pixels for [dock] within [bounds]. */
    fun position(bounds: Bounds, dock: Dock): Pair<Int, Int> {
        val y = bounds.minY + ((bounds.maxY - bounds.minY) * dock.fraction.coerceIn(0f, 1f)).roundToInt()
        return (if (dock.edge == Edge.LEFT) bounds.minX else bounds.maxX) to y
    }

    /** The top-left of the [width]-wide recording bar the [size] button at [dock] opens into (as tall as the button):
     * it grows inwards from its side, staying within [bounds]. The dock itself doesn't change, so the button comes back
     * where it was. */
    fun expanded(bounds: Bounds, dock: Dock, size: Int, width: Int): Pair<Int, Int> {
        val (x, y) = position(bounds, dock)
        val from = if (dock.edge == Edge.RIGHT) x + size - width else x
        return from.coerceIn(bounds.minX, maxOf(bounds.minX, bounds.maxX + size - width)) to y
    }

    /** The dock for a button dropped with its top-left at ([x], [y]): the side its centre is nearer, at the drop's
     * height kept inside [bounds]. */
    fun snap(bounds: Bounds, x: Int, y: Int): Dock {
        val edge = if (x * 2 < bounds.minX + bounds.maxX) Edge.LEFT else Edge.RIGHT
        val span = bounds.maxY - bounds.minY
        return Dock(edge, if (span == 0) 0f else (y.coerceIn(bounds.minY, bounds.maxY) - bounds.minY).toFloat() / span)
    }

    /** The dock saved as [edge]'s name and [fraction]. A top or bottom dock from before docks were left or right only
     * goes to the side it was nearer ([fraction] ran left to right there), at the top or the bottom; nothing saved, or
     * anything unreadable, is [DEFAULT]. */
    fun saved(edge: String?, fraction: Float): Dock = when (edge) {
        "LEFT" -> Dock(Edge.LEFT, fraction)
        "RIGHT" -> Dock(Edge.RIGHT, fraction)
        "TOP" -> Dock(if (fraction < 0.5f) Edge.LEFT else Edge.RIGHT, 0f)
        "BOTTOM" -> Dock(if (fraction < 0.5f) Edge.LEFT else Edge.RIGHT, 1f)
        else -> DEFAULT
    }
}
