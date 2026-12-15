package ly.anoma.hex.floating

import kotlin.math.roundToInt

/** A screen edge the floating mic rests against. */
enum class Edge { LEFT, TOP, RIGHT, BOTTOM }

/** Where the floating mic rests: against [edge], at [fraction] (0..1) of the way along it, left to right or top to
 * bottom. Kept as a fraction rather than pixels so it survives rotation and keyboards of any height. */
data class Dock(val edge: Edge, val fraction: Float)

/** The range the button's top-left corner may take, in screen pixels: [minX]..[maxX] and [minY]..[maxY]. */
data class Bounds(val minX: Int, val minY: Int, val maxX: Int, val maxY: Int)

/** The floating mic's position maths, free of Android types so it can be unit-tested. [FloatingButtonService] gets
 * [bounds] for the current screen and keyboard, places the button with [position] (its recording bar with
 * [expanded]), and on a drop [snap]s it to the nearest edge. */
object ButtonDock {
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
        val f = dock.fraction.coerceIn(0f, 1f)
        fun along(min: Int, max: Int) = min + ((max - min) * f).roundToInt()
        return when (dock.edge) {
            Edge.LEFT -> bounds.minX to along(bounds.minY, bounds.maxY)
            Edge.RIGHT -> bounds.maxX to along(bounds.minY, bounds.maxY)
            Edge.TOP -> along(bounds.minX, bounds.maxX) to bounds.minY
            Edge.BOTTOM -> along(bounds.minX, bounds.maxX) to bounds.maxY
        }
    }

    /** The top-left of the [width]-wide recording bar the [size] button at [dock] opens into (as tall as the button):
     * it grows away from a side edge, and from the top or bottom edge towards the middle, staying within [bounds]. The
     * dock itself doesn't change, so the button comes back where it was. */
    fun expanded(bounds: Bounds, dock: Dock, size: Int, width: Int): Pair<Int, Int> {
        val (x, y) = position(bounds, dock)
        val leftwards = when (dock.edge) {
            Edge.RIGHT -> true
            Edge.LEFT -> false
            Edge.TOP, Edge.BOTTOM -> dock.fraction > 0.5f
        }
        val from = if (leftwards) x + size - width else x
        return from.coerceIn(bounds.minX, maxOf(bounds.minX, bounds.maxX + size - width)) to y
    }

    /** The dock for a button dropped with its top-left at ([x], [y]): the nearest edge of [bounds], at the drop's place
     * along it. A drop near a corner docks in that corner. */
    fun snap(bounds: Bounds, x: Int, y: Int): Dock {
        val cx = x.coerceIn(bounds.minX, bounds.maxX)
        val cy = y.coerceIn(bounds.minY, bounds.maxY)
        fun fraction(value: Int, min: Int, max: Int) = if (max == min) 0f else (value - min).toFloat() / (max - min)
        val distances = listOf(Edge.LEFT to cx - bounds.minX, Edge.RIGHT to bounds.maxX - cx,
            Edge.TOP to cy - bounds.minY, Edge.BOTTOM to bounds.maxY - cy)
        return when (val edge = distances.minBy { it.second }.first) {
            Edge.LEFT, Edge.RIGHT -> Dock(edge, fraction(cy, bounds.minY, bounds.maxY))
            Edge.TOP, Edge.BOTTOM -> Dock(edge, fraction(cx, bounds.minX, bounds.maxX))
        }
    }
}
