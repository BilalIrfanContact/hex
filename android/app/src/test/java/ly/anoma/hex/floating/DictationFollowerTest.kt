package ly.anoma.hex.floating

import ly.anoma.hex.keyboard.DictationTracker
import ly.anoma.hex.speech.DictationEdit
import ly.anoma.hex.speech.DictationFix
import ly.anoma.hex.speech.DictationFixes
import ly.anoma.hex.speech.DictationOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DictationFollowerTest {
    /** The dictated field, edited as another keyboard or its app would; null text is one that can't be read. */
    private var text: String? = ""
    private var selection = 0..0
    private var reads = 0
    private var now = 1_000L
    private val results = ArrayList<DictationEdit>()
    private val follower = DictationFollower({ length ->
        reads++
        text?.let {
            FieldText(it.substring(maxOf(0, selection.first - length), selection.first),
                it.substring(selection.first, selection.last),
                it.substring(selection.last, minOf(it.length, selection.last + length)))
        }
    }, { now }) { results += it }

    /** The field is now [text], its caret at the end; the service hears the cursor move. */
    private fun shows(text: String?) {
        this.text = text
        select(text.orEmpty().length..text.orEmpty().length)
    }

    private fun select(range: IntRange) { selection = range; follower.check() }

    private fun dictate(words: String) {
        val typed = Insertion.Typed(words, text.orEmpty().takeLast(64), "")
        follower.inserted(words, typed)
        shows(text.orEmpty() + words)
    }

    private fun windowEnds() { now += DictationTracker.editWindow; follower.check() }

    private fun fixes() = results.flatMap { it.pairs }.map { it.heard to it.meant }

    @Test fun aWordFixedOnAnotherKeyboardTwiceIsLearned() {
        repeat(2) {
            text = ""
            dictate("I live in Gulbarg now")
            shows("I live in Gulb now")
            shows("I live in Gulberg now")
            windowEnds()
        }
        assertEquals(listOf("Gulbarg" to "Gulberg", "Gulbarg" to "Gulberg"), fixes())
        val records = results.fold(emptyList<DictationFix>()) { all, edit -> DictationFixes.merge(all, edit, now) }
        assertEquals(listOf("Gulberg"), DictationFixes.learned(records).map { it.meant })
        assertFalse(follower.isFollowing)
    }

    @Test fun aSentMessageIsJudgedFromTheLastTextSeen() {
        dictate("I live in Gulbarg now")
        shows("I live in Gulberg now")
        shows("") // the chat app clears the message it sent
        assertEquals(listOf("Gulbarg" to "Gulberg"), fixes())
        assertFalse(follower.isFollowing)
        shows("Where do you live?")
        assertEquals(1, results.size)
    }

    @Test fun aFieldThatCanNoLongerBeReadIsJudgedFromTheLastTextSeen() {
        dictate("I live in Gulbarg now")
        shows("I live in Gulberg now")
        shows(null)
        assertEquals(listOf("Gulbarg" to "Gulberg"), fixes())
        assertFalse(follower.isFollowing)
    }

    @Test fun aSelectedWordIsStillPartOfTheDictation() {
        dictate("I live in Gulbarg now")
        select(10..17)
        follower.finish()
        assertEquals(listOf(DictationOutcome.Kept), results.map { it.outcome })
    }

    // At the start of a sentence the capital isn't part of the fix: applying it follows the heard word's case.
    @Test fun aWordDeletedLetterByLetterAndRetypedIsAFix() {
        dictate("Gulbarg")
        for (length in 6 downTo 0) shows("Gulbarg".take(length))
        for (length in 1..7) shows("Gulberg".take(length))
        windowEnds()
        assertEquals(listOf("Gulbarg" to "gulberg"), fixes())
    }

    @Test fun aWholeFieldSelectedDeletedAndRetypedIsAFix() {
        dictate("Gulbarg")
        select(0..7)
        shows("")
        shows("Gulberg")
        windowEnds()
        assertEquals(listOf("Gulbarg" to "gulberg"), fixes())
    }

    @Test fun aDictationDeletedAndSpokenAgainIsAFix() {
        dictate("Gulbarg")
        select(0..7)
        shows("")
        follower.settle()
        now += 5_000
        dictate("Gulberg")
        assertEquals(listOf("Gulbarg" to "gulberg"), fixes())
    }

    @Test fun textThatNeverShowedTheDictationTeachesNothing() {
        follower.inserted("Gulbarg", Insertion.Typed("Gulbarg", "", ""))
        shows("Gulber") // only part of the text, or the app's own change to it
        shows("Gulberg")
        windowEnds()
        assertTrue(results.isEmpty())
        assertFalse(follower.isFollowing)
    }

    @Test fun aNoBreakSpaceAWebEditorSwapsIsTheSameText() {
        text = "I live\u00A0"
        follower.inserted("in Gulbarg now", Insertion.Typed("in Gulbarg now", "I live\u00A0", ""))
        shows("I live in Gulbarg now")
        shows("I live in Gulberg\u00A0now")
        windowEnds()
        assertEquals(listOf("Gulbarg" to "Gulberg"), fixes())
    }

    @Test fun theFieldIsReadOnceACheckAndNeverAfterTheWindow() {
        follower.check()
        assertEquals(0, reads)
        dictate("I live in Gulbarg now")
        assertEquals(1, reads)
        windowEnds()
        follower.check()
        assertEquals(1, reads)
    }

    @Test fun aDictationDeletedLateInTheWindowIsNotReadPastIt() {
        dictate("Gulbarg")
        now += 55_000
        select(0..7)
        shows("")
        val read = reads
        now += 6_000
        follower.check()
        assertEquals(read, reads)
        now += 21_000
        follower.check()
        assertFalse(follower.isFollowing)
        assertTrue(fixes().isEmpty())
    }
}
