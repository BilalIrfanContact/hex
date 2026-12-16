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
        // Its own model runs it, never the faster English one, and Word replacements still apply.
        assertEquals(Engine.Hinglish, engineFor(hinglish))
        assertEquals(translatedAutomatic.replacements, hinglish.replacements)
        assertEquals(Style.Polished, hinglish.style)
    }

    @Test fun englishWrittenWithMarksAndDigitsKeepsThem() {
        val options = SpeechOptions(Style.Polished, DictationLanguage.English, clean = true, translate = false, formatLists = true,
            spokenPunctuation = true).inHinglish()
        for ((heard, written) in listOf(
            "Can you send it before 5 o'clock? it s due on 20th of January." to "Can you send it before 5 o'clock? It's due on 20th of January.",
            "let s meet at 3:30, the total is 18,500" to "Let's meet at 3:30, the total is 18,500.",
        )) assertEquals(written, SpokenText.format(SplitContractions.joined(heard), options))
    }

    @Test fun aHinglishDictationThatFailsIsNotWrittenByAnotherModel() {
        val pcm = ShortArray(16_000)
        fun run(heard: String?) = transcribe(Engine.Hinglish, pcm, pcm.size, { false },
            { _, _ -> error("the faster model ran") }, { _, _ -> error("today's model ran") }, { _, _ -> heard })
        assertEquals(Decoded("kal milte hain", RanOn.Hinglish), run("kal milte hain"))
        assertEquals(Decoded(null, RanOn.Hinglish), run(null))
    }

    @Test fun aHinglishDictationIsNeverTimedForPickingTheEnglishModel() {
        fun times(ran: RanOn) = DictationTimes(DictationPlace.Keyboard, 12_700, 12_000, ModelAtTick.Loaded, 0, true, 20, 25,
            4_000, 4_100, -1, null, ran)
        val english = SpeechOptions(Style.Polished, DictationLanguage.English, clean = false, translate = false)
        assertNotNull(ModelChoice.sample(times(RanOn.Standard), english))
        assertNull(ModelChoice.sample(times(RanOn.Hinglish), english.inHinglish()))
    }
}
