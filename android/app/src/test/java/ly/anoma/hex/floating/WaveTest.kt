package ly.anoma.hex.floating

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WaveTest {
    @Test fun theWaveTapersToNothingAtBothEnds() {
        assertEquals(0f, Wave.envelope(0f, 200f), 1e-6f)
        assertEquals(1f, Wave.envelope(100f, 200f), 1e-6f)
        assertEquals(0f, Wave.envelope(200f, 200f), 1e-6f)
    }

    @Test fun speechLiftsTheWaveFasterThanSilenceLowersIt() {
        val risen = Wave.smooth(0f, 1f, 50)
        val fallen = 1f - Wave.smooth(1f, 0f, 50)
        assertTrue("rose $risen, fell $fallen", risen > 0.6f && fallen < 0.25f)
        assertEquals(0.5f, Wave.smooth(0.5f, 0.9f, 0), 1e-6f)
    }
}
