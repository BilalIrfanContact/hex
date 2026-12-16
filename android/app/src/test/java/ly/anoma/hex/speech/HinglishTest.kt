package ly.anoma.hex.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HinglishTest {
    @Test fun everyDictationBecomesEnglishForTheHinglishModel() {
        val translatedAutomatic = SpeechOptions(Style.Polished, DictationLanguage.Spanish, clean = true, translate = true,
            fastEnglish = true, candidates = listOf(DictationLanguage.Spanish, DictationLanguage.English),
            replacements = listOf(WordReplacement("acha", "achha")))
        val hinglish = translatedAutomatic.inHinglish()
        assertTrue(hinglish.hinglish)
        assertEquals(DictationLanguage.English, hinglish.spoken)
        assertFalse(hinglish.translate)
        assertEquals(listOf(DictationLanguage.English), hinglish.languages)
        // Today's Whisper path runs it (never the faster English model), and Word replacements still apply.
        assertEquals(Engine.Standard, engineFor(hinglish))
        assertEquals(translatedAutomatic.replacements, hinglish.replacements)
        assertEquals(Style.Polished, hinglish.style)
    }

    @Test fun aHinglishDictationIsNeverTimedForPickingTheEnglishModel() {
        val times = DictationTimes(DictationPlace.Keyboard, 12_700, 12_000, ModelAtTick.Loaded, 0, true, 20, 25, 4_000,
            4_100, -1, null)
        val english = SpeechOptions(Style.Polished, DictationLanguage.English, clean = false, translate = false)
        assertNotNull(ModelChoice.sample(times, english))
        assertNull(ModelChoice.sample(times, english.inHinglish()))
    }
}
