package ly.anoma.hex.floating

import org.junit.Assert.assertEquals
import org.junit.Test

class ButtonSizeTest {
    @Test fun nothingSavedIsTodaysSize() = assertEquals(44, ButtonSize.of(null))

    @Test fun aSavedSizeIsKeptWithinRange() {
        assertEquals(60, ButtonSize.of(60))
        assertEquals(32, ButtonSize.of(10))
        assertEquals(72, ButtonSize.of(200))
    }
}
