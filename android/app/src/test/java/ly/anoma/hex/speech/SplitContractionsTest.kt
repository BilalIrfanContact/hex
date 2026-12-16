package ly.anoma.hex.speech

import org.junit.Assert.assertEquals
import org.junit.Test

class SplitContractionsTest {
    @Test fun splitEnglishContractionsAreJoined() {
        for ((heard, written) in listOf(
            "Yeah no worries I ll do it myself It s gonna take five minutes" to "Yeah no worries I'll do it myself It's gonna take five minutes",
            "Let s meet I m not sure that s the model" to "Let's meet I'm not sure that's the model",
            "don t worry we re late you should ve called" to "don't worry we're late you should've called",
            "Kal subah nau o clock" to "Kal subah nau o'clock",
        )) assertEquals(written, SplitContractions.joined(heard))
    }

    @Test fun hinglishWordsAndSpelledLettersAreLeftAlone() {
        for (text in listOf("Arre re ye kya kar diya", "Tum re", "He se bolo", "Main size M ya S loon", "Let Sana know", "Don ki film",
            "U S A jaana hai", "Wo reh gaya", "Can Tariq come", "T shirt")) assertEquals(text, SplitContractions.joined(text))
    }
}
