package ly.anoma.hex.floating

import org.junit.Assert.assertEquals
import org.junit.Test

class ButtonDockTest {
    // A 1000×2000 screen with a 100px status bar, a 50px navigation bar and the keyboard's top at 1200; a 100px
    // button 10px clear of everything can put its top-left in 10..890 × 110..1090.
    private val bounds = ButtonDock.bounds(width = 1000, height = 2000, insetLeft = 0, insetTop = 100, insetRight = 0,
        insetBottom = 50, keyboardTop = 1200, size = 100, margin = 10)

    @Test fun boundsStayInsideBarsAndAboveTheKeyboard() {
        assertEquals(Bounds(10, 110, 890, 1090), bounds)
    }

    @Test fun boundsUseTheNavigationBarWhenItIsHigherThanTheKeyboard() {
        val noKeyboard = ButtonDock.bounds(1000, 2000, 0, 100, 0, 50, keyboardTop = 2000, size = 100, margin = 10)
        assertEquals(1840, noKeyboard.maxY)
    }

    @Test fun boundsNeverInvert() {
        val cramped = ButtonDock.bounds(1000, 400, 0, 100, 0, 0, keyboardTop = 150, size = 100, margin = 10)
        assertEquals(cramped.minY, cramped.maxY)
    }

    @Test fun positionPlacesTheButtonAlongItsEdge() {
        assertEquals(890 to 110, ButtonDock.position(bounds, Dock(Edge.RIGHT, 0f)))
        assertEquals(10 to 600, ButtonDock.position(bounds, Dock(Edge.LEFT, 0.5f)))
        assertEquals(450 to 110, ButtonDock.position(bounds, Dock(Edge.TOP, 0.5f)))
        assertEquals(890 to 1090, ButtonDock.position(bounds, Dock(Edge.BOTTOM, 1f)))
    }

    @Test fun snapPicksTheNearestEdge() {
        assertEquals(Dock(Edge.RIGHT, 0.5f), ButtonDock.snap(bounds, 800, 600))
        assertEquals(Dock(Edge.LEFT, 0.5f), ButtonDock.snap(bounds, 100, 600))
        assertEquals(Dock(Edge.TOP, 0.5f), ButtonDock.snap(bounds, 450, 150))
        assertEquals(Dock(Edge.BOTTOM, 0.5f), ButtonDock.snap(bounds, 450, 1050))
    }

    @Test fun snapNearACornerDocksInThatCorner() {
        val dock = ButtonDock.snap(bounds, 2000, -50)
        assertEquals(890 to 110, ButtonDock.position(bounds, dock))
    }

    @Test fun theBarGrowsAwayFromItsEdge() {
        assertEquals(590 to 600, ButtonDock.expanded(bounds, Dock(Edge.RIGHT, 0.5f), size = 100, width = 400))
        assertEquals(10 to 600, ButtonDock.expanded(bounds, Dock(Edge.LEFT, 0.5f), size = 100, width = 400))
        assertEquals(502 to 110, ButtonDock.expanded(bounds, Dock(Edge.TOP, 0.9f), size = 100, width = 400))
        assertEquals(362 to 1090, ButtonDock.expanded(bounds, Dock(Edge.BOTTOM, 0.4f), size = 100, width = 400))
    }

    @Test fun theBarStaysOnScreen() {
        assertEquals(190 to 110, ButtonDock.expanded(bounds, Dock(Edge.TOP, 0.45f), size = 100, width = 800))
        assertEquals(10 to 110, ButtonDock.expanded(bounds, Dock(Edge.TOP, 0f), size = 100, width = 2000))
    }

    @Test fun aDockSurvivesAKeyboardHeightChange() {
        val dock = ButtonDock.snap(bounds, 890, 600)
        val taller = ButtonDock.bounds(1000, 2000, 0, 100, 0, 50, keyboardTop = 1000, size = 100, margin = 10)
        assertEquals(890 to 500, ButtonDock.position(taller, dock))
    }
}
