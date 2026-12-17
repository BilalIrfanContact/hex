package ly.anoma.hex.speech

import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechStretchesTest {
    private val second = 16_000
    private fun s(seconds: Double) = (seconds * second).toInt()

    /** A recording of [seconds] with a loud tone in each of [spoken] (seconds) over a hum at [room] of full scale. */
    private class Recording(seconds: Double, room: Double, vararg spoken: Pair<Double, Double>) {
        val pcm = ShortArray((seconds * 16_000).toInt()) { i ->
            val loud = spoken.any { i / 16_000.0 >= it.first && i / 16_000.0 < it.second }
            ((if (loud) .1 else room) * 32768 * if (i / 20 % 2 == 0) 1 else -1).toInt().toShort()
        }
        val stretches = SpeechStretches(pcm)
        private val edges = SpeechEdges()
        private var count = 0
        fun to(seconds: Double): SpeechStretches {
            while (count < (seconds * 16_000).toInt()) {
                var energy = 0.0
                for (i in count until count + 640) energy += pcm[i].toDouble() * pcm[i]
                val rms = sqrt(energy / 640) / 32768
                edges.block(count, 640, rms > VOICED)
                stretches.block(count, 640, rms, edges.first)
                count += 640
            }
            return stretches
        }
        /** What a recording stopped now keeps today. */
        val span get() = speechSpan(edges.first, edges.last, count)
    }

    @Test fun aPauseInAQuietRoomHoldsExactlyWhatARecordingStoppedThenKeeps() {
        val r = Recording(6.0, .001, 1.0 to 3.0)
        assertNull(r.to(3.4).paused)
        val paused = r.to(3.6).paused
        assertEquals(r.span, paused)
        assertEquals(paused, r.to(6.0).paused)
        assertEquals(listOf(r.span), r.stretches.all(r.span))
    }

    @Test fun stoppedBeforeAPauseTheWholeSpeechIsWrittenAsBefore() {
        val r = Recording(4.0, .001, 1.0 to 3.0)
        r.to(3.3)
        assertEquals(listOf(r.span), r.stretches.all(r.span))
    }

    @Test fun aPauseIsHeardInARoomLouderThanTheVoicedTest() {
        val r = Recording(6.0, .007, 1.0 to 3.0)
        assertEquals(s(3.5) - 1, r.to(4.0).paused!!.last)
    }

    @Test fun trailingOffIsNoPause() {
        // All of it loud, so the quietest tenth says nothing about the room, then softer for a second.
        val r = Recording(5.0, .04, 0.0 to 3.0)
        assertNull(r.to(4.6).paused)
    }

    @Test fun aShortStretchIsWrittenAgainWithWhatFollows() {
        val r = Recording(8.0, .001, 1.0 to 3.0, 4.0 to 6.0)
        r.to(3.8)
        assertNull(r.to(4.4).paused)
        assertTrue(r.stretches.finished.isEmpty())
        assertEquals(s(.7) until s(6.5), r.to(7.0).paused)
    }

    @Test fun aLongStretchIsFinishedOnceSpeechGoesOn() {
        val r = Recording(14.0, .001, 1.0 to 8.0, 9.0 to 11.0)
        val first = r.to(8.6).paused!!
        assertEquals(s(.7) until s(8.5), first)
        r.to(9.4)
        assertEquals(listOf(first), r.stretches.finished)
        assertEquals(listOf(first, s(8.7) until r.span.last + 1), r.stretches.all(r.span))
        r.to(12.0)
        assertEquals(listOf(first, s(8.7) until s(11.5)), r.stretches.all(r.span))
    }

    @Test fun aFourSecondSentenceIsFinishedOnceSpeechGoesOn() {
        val r = Recording(11.0, .001, 1.0 to 5.4, 6.4 to 9.0)
        val first = r.to(6.0).paused!!
        assertEquals(s(.7) until s(5.9), first)
        r.to(6.8)
        assertEquals(listOf(first), r.stretches.finished)
        assertEquals(listOf(first, s(6.1) until s(9.5)), r.to(10.0).all(r.span))
    }

    @Test fun speechWithNoPauseIsCutAsALongRecordingIs() {
        val r = Recording(30.0, .001, 0.0 to 30.0)
        val all = r.to(30.0).all(r.span)
        assertEquals(SpeechPieces.of(r.pcm, r.pcm.size, HinglishModel.MAX_SAMPLES), all)
        assertEquals(2, all.size)
    }
}
