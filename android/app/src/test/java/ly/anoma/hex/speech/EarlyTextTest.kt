package ly.anoma.hex.speech

import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EarlyTextTest {
    private val mixed = SpeechOptions(Style.Casual, DictationLanguage.English, clean = false, translate = false, hinglish = true)
    private val english = mixed.copy(hinglishEnglish = true)

    /** Writes "e" or "h" and the seconds it was given; [during] runs in the middle of a decode. */
    private class Fake : Recognizer {
        val decoded = mutableListOf<String>()
        val aborted = mutableSetOf<Long>()
        var during: () -> Unit = {}
        var fails = 0
        override fun decode(pcm: ShortArray, count: Int, options: SpeechOptions, job: Long): Heard {
            during.also { during = {} }()
            val text = "${if (options.hinglishEnglish) "e" else "h"}${count / 1600}"
            decoded += text
            return Heard(text.takeIf { job !in aborted && fails-- <= 0 })
        }
        override fun abort(job: Long) { aborted += job }
    }
    private val fake = Fake()
    private val waiting = ArrayDeque<Runnable>()
    private fun work() { while (waiting.isNotEmpty()) waiting.removeFirst().run() }
    private val pcm = ShortArray(60 * 16_000)
    private var jobs = 0L
    private val early = EarlyText(pcm, fake, Executor(waiting::add)) { ++jobs }
    private val edges = SpeechEdges()
    private var count = 0
    /** Records on to [seconds], speaking or not. */
    private fun record(seconds: Double, speaking: Boolean, options: SpeechOptions? = mixed) {
        while (count < (seconds * 16_000).toInt()) {
            val rms = if (speaking) .1 else .001
            pcm.fill((rms * 32768).toInt().toShort(), count, count + 640)
            edges.block(count, 640, speaking)
            early.block(count, 640, rms, edges.first, options)
            count += 640
        }
    }
    private fun stop(options: SpeechOptions = mixed) = early.stop(speechSpan(edges.first, edges.last, count), options)

    @Test fun aPauseIsWrittenOnceAndUsedAtTheTap() {
        record(2.0, true); record(3.0, false); work(); record(5.0, false); work()
        assertEquals(EarlyText.Ready.All, stop())
        assertEquals("h25", early.text().text)
        assertEquals(listOf("h25"), fake.decoded)
    }

    @Test fun withNoPauseAllOfItIsWrittenAfterTheTap() {
        record(2.0, true); record(2.2, false)
        assertEquals(EarlyText.Ready.None, stop())
        assertEquals("h22", early.text().text)
    }

    @Test fun speechThatGoesOnStopsAShortStretchAtOnce() {
        record(2.0, true); record(3.0, false)
        fake.during = { record(4.0, true) }
        work()
        assertEquals(setOf(1L), fake.aborted)
        assertEquals(EarlyText.Ready.None, stop())
        assertEquals("h40", early.text().text)
    }

    @Test fun aTapInTheMiddleOfAWrongOneStopsItFirst() {
        record(2.0, true); record(3.0, false)
        fake.during = { stop(english) }
        work()
        assertEquals(setOf(1L), fake.aborted)
        assertEquals("e25", early.text().text)
    }

    @Test fun aTapWaitsOnlyForWhatIsLeft() {
        record(2.0, true); record(3.0, false)
        fake.during = { assertEquals(EarlyText.Ready.Partly, stop()) }
        work()
        assertEquals("h25", early.text().text)
        assertEquals(1, fake.decoded.size)
        assertTrue(fake.aborted.isEmpty())
    }

    @Test fun nothingStartsWhileTheLanguageIsHeardAndAWrongOneIsNotUsed() {
        record(2.0, true); record(3.0, false); work()
        record(3.4, false, null); work()
        assertEquals(listOf("h25"), fake.decoded)
        record(3.8, false, english); work()
        assertEquals(EarlyText.Ready.All, stop(english))
        assertEquals("e25", early.text().text)
    }

    @Test fun aLongDictationLeavesOnlyItsEnd() {
        record(7.0, true); record(8.0, false); work(); record(10.0, true)
        assertEquals(EarlyText.Ready.Partly, stop())
        assertEquals(2, early.count)
        assertEquals("h75 h23", early.text().text)
        assertEquals(listOf("h75", "h23"), fake.decoded)
    }

    @Test fun aFailedOneIsTriedAgain() {
        fake.fails = 1
        record(2.0, true); record(3.0, false); work()
        assertEquals(EarlyText.Ready.None, stop())
        assertEquals("h25", early.text().text)
    }

    @Test fun cancelStopsTheOneRunningAndStartsNoMore() {
        record(7.0, true); record(8.0, false)
        fake.during = { early.cancel() }
        work()
        assertEquals(setOf(1L), fake.aborted)
        record(12.0, true); record(13.0, false)
        assertTrue(waiting.isEmpty())
        stop()
        assertNull(early.text().text)
        assertEquals(1, fake.decoded.size)
    }

    @Test fun aBriefBreathOnAShortStretchDoesNotStartAWastedDecode() {
        record(2.0, true); record(2.7, false); work()
        assertTrue("short breath should not decode speculatively", fake.decoded.isEmpty())
        record(4.0, true); record(5.0, false); work()
        assertEquals(listOf("h45"), fake.decoded)
        assertEquals(EarlyText.Ready.All, stop())
    }

    @Test fun aLongStretchStartsDecodingAtTheShortPauseThreshold() {
        record(7.0, true); record(7.6, false); work()
        assertEquals(listOf("h75"), fake.decoded)
    }
}
