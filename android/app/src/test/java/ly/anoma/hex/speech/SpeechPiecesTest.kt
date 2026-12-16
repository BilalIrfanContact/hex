package ly.anoma.hex.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechPiecesTest {
    private val second = 16_000
    private val max = 20 * second
    /** A loud tone for [seconds], silent between each pair of [pauses] (seconds). */
    private fun speech(seconds: Int, vararg pauses: Pair<Double, Double>) = ShortArray(seconds * second) { i ->
        val at = i / second.toDouble()
        if (pauses.any { at >= it.first && at < it.second }) 0 else if (i / 20 % 2 == 0) 4000 else -4000
    }

    @Test fun aDictationThatFitsIsGivenWhole() {
        val pcm = speech(20)
        assertEquals(listOf(0 until pcm.size), SpeechPieces.of(pcm, pcm.size, max))
    }

    @Test fun aLongerOneIsCutInItsPausesAndLosesNoSpeech() {
        val pcm = speech(50, 17.0 to 17.5, 33.0 to 33.5)
        val pieces = SpeechPieces.of(pcm, pcm.size, max)
        assertEquals(3, pieces.size)
        assertTrue(pieces.all { it.last - it.first < max })
        for (i in pcm.indices) if (pcm[i].toInt() != 0) assertEquals("sample $i", 1, pieces.count { i in it })
    }

    @Test fun speechWithNoPauseIsStillCut() {
        val pcm = speech(60)
        val pieces = SpeechPieces.of(pcm, pcm.size, max)
        assertTrue(pieces.all { it.last - it.first < max })
        assertEquals(pcm.size, pieces.sumOf { it.count() })
    }

    @Test fun aSilentPieceIsLeftOutAndSilenceAroundSpeechTrimmed() {
        val pcm = speech(55, 5.0 to 50.0)
        val pieces = SpeechPieces.of(pcm, pcm.size, max)
        assertEquals(2, pieces.size)
        assertEquals(0..5 * second + second / 2 - 1, pieces.first())
        assertTrue(pieces.last().first in 50 * second - second / 2..50 * second)
    }
}
