package ly.anoma.hex.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HinglishLanguageTest {
    private fun s(seconds: Double) = (seconds * 16_000).toInt()

    @Test fun nothingIsHeardBeforeThreeSecondsOfSpeech() {
        assertNull(firstSpeech(-1, s(30.0)))
        assertNull(firstSpeech(s(2.0), s(5.0) - 1))
    }

    @Test fun theSpeechIsHeardWithItsLeadHoweverLateItIsAskedFor() {
        assertEquals(s(1.7) until s(5.0), firstSpeech(s(2.0), s(5.0)))
        assertEquals(s(1.7) until s(5.0), firstSpeech(s(2.0), s(40.0)))
    }

    @Test fun speechFromTheStartHasNoLeadToTake() {
        assertEquals(0 until s(3.1), firstSpeech(s(0.1), s(3.5)))
    }
}
