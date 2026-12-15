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

    @Test fun positionPlacesTheButtonDownItsSide() {
        assertEquals(890 to 110, ButtonDock.position(bounds, Dock(Edge.RIGHT, 0f)))
        assertEquals(10 to 600, ButtonDock.position(bounds, Dock(Edge.LEFT, 0.5f)))
        assertEquals(890 to 1090, ButtonDock.position(bounds, Dock(Edge.RIGHT, 1f)))
    }

    @Test fun snapPicksTheNearerSideAndKeepsTheHeight() {
        assertEquals(Dock(Edge.RIGHT, 0.5f), ButtonDock.snap(bounds, 800, 600))
        assertEquals(Dock(Edge.LEFT, 0.5f), ButtonDock.snap(bounds, 100, 600))
        // Dropped mid-screen at the top or just above the keyboard: still a side, at that height.
        assertEquals(Dock(Edge.LEFT, 0f), ButtonDock.snap(bounds, 400, 150 - 40))
        assertEquals(Dock(Edge.RIGHT, 1f), ButtonDock.snap(bounds, 500, 1090))
    }

    @Test fun snapKeepsTheButtonAboveTheKeyboard() {
        assertEquals(Dock(Edge.RIGHT, 1f), ButtonDock.snap(bounds, 700, 1500))
        assertEquals(Dock(Edge.LEFT, 0f), ButtonDock.snap(bounds, 0, -50))
    }

    @Test fun theBarGrowsInwardsFromItsSide() {
        assertEquals(590 to 600, ButtonDock.expanded(bounds, Dock(Edge.RIGHT, 0.5f), size = 100, width = 400))
        assertEquals(10 to 600, ButtonDock.expanded(bounds, Dock(Edge.LEFT, 0.5f), size = 100, width = 400))
    }

    @Test fun theBarStaysOnScreen() {
        assertEquals(10 to 110, ButtonDock.expanded(bounds, Dock(Edge.RIGHT, 0f), size = 100, width = 2000))
    }

    @Test fun aDockSurvivesAKeyboardHeightChange() {
        val dock = ButtonDock.snap(bounds, 890, 600)
        val taller = ButtonDock.bounds(1000, 2000, 0, 100, 0, 50, keyboardTop = 1000, size = 100, margin = 10)
        assertEquals(890 to 500, ButtonDock.position(taller, dock))
    }

    @Test fun aLargerButtonDocksAndOpensWithinTheSameArea() {
        val large = ButtonDock.bounds(1000, 2000, 0, 100, 0, 50, keyboardTop = 1200, size = 160, margin = 10)
        assertEquals(Bounds(10, 110, 830, 1030), large)
        assertEquals(830 to 570, ButtonDock.position(large, Dock(Edge.RIGHT, 0.5f)))
        assertEquals(Dock(Edge.RIGHT, 0.5f), ButtonDock.snap(large, 600, 570))
        // A bar scaled with the button still ends at the button's outer edge.
        assertEquals(365 to 570, ButtonDock.expanded(large, Dock(Edge.RIGHT, 0.5f), size = 160, width = 625))
    }

    @Test fun savedDocksLoad() {
        assertEquals(Dock(Edge.LEFT, 0.7f), ButtonDock.saved("LEFT", 0.7f))
        assertEquals(Dock(Edge.RIGHT, 0.2f), ButtonDock.saved("RIGHT", 0.2f))
        assertEquals(ButtonDock.DEFAULT, ButtonDock.saved(null, 0.9f))
        assertEquals(ButtonDock.DEFAULT, ButtonDock.saved("MIDDLE", 0.9f))
    }

    @Test fun anOldTopOrBottomDockGoesToItsNearerSide() {
        assertEquals(Dock(Edge.LEFT, 0f), ButtonDock.saved("TOP", 0.2f))
        assertEquals(Dock(Edge.RIGHT, 1f), ButtonDock.saved("BOTTOM", 0.8f))
    }
}
