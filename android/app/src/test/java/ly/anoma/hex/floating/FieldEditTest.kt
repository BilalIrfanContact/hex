package ly.anoma.hex.floating

import org.junit.Assert.assertEquals
import org.junit.Test

class FieldEditTest {
    /** [field] with its caret at "|" (or its selection between two of them), after inserting [words]; "|" marks the
     * new caret. */
    private fun edit(field: String, words: String): String {
        val start = field.indexOf('|')
        val end = field.lastIndexOf('|') - if (field.count { it == '|' } == 2) 1 else 0
        val result = dictationEdit(field.replace("|", ""), start, end, words)
        return result.text.substring(0, result.caret) + "|" + result.text.substring(result.caret)
    }

    @Test fun emptyField() = assertEquals("Hello there|", edit("|", "Hello there"))

    @Test fun middleOfASentence() = assertEquals("He is my best |friend", edit("He is my |friend", "best"))

    @Test fun addsTheMissingSpaceBefore() = assertEquals("He is my best| friend", edit("He is my| friend", "best"))

    @Test fun replacesASelection() = assertEquals("He is my best |friend", edit("He is my |good |friend", "best"))

    @Test fun noSpaceAfterWhitespaceOrANewline() {
        assertEquals("Hi there|", edit("Hi |", "there"))
        assertEquals("Hi\nThere|", edit("Hi\n|", "There"))
    }

    @Test fun afterAPeriodASentenceKeepsItsCapital() = assertEquals("Done. Then go|", edit("Done.|", "Then go"))

    @Test fun midSentenceAWhisperCapitalIsLowered() = assertEquals("I think so|", edit("I think|", "So"))

    @Test fun noSpaceBeforePunctuationAfterTheCursor() {
        assertEquals("See you soon|.", edit("See you|.", "soon"))
        assertEquals("Wait, what|?", edit("Wait,|?", "what"))
    }

    @Test fun closingPunctuationJoinsTheWordBefore() = assertEquals("Fine, |ok", edit("Fine|ok", ","))

    @Test fun caretAtStart() = assertEquals("Hello |world", edit("|world", "Hello"))

    @Test fun unknownOrReversedSelection() {
        assertEquals(FieldEdit("Hi there", 8), dictationEdit("Hi", -1, -1, "there"))
        assertEquals(FieldEdit("He is my best friend", 14), dictationEdit("He is my good friend", 14, 9, "best"))
        assertEquals(FieldEdit("Hi there", 8), dictationEdit("Hi", 7, 9, "there"))
    }

    @Test fun theTextToPasteCarriesOnlyTheSpacesTheCursorNeeds() {
        assertEquals("best ", dictationText("He is my friend", 9, 9, "best"))
        assertEquals(" best", dictationText("He is my friend", 8, 8, "best"))
        assertEquals("best ", dictationText("He is my good friend", 14, 9, "best"))
        assertEquals("", dictationText("Hi", 2, 2, "  "))
    }

    @Test fun nothingToInsertLeavesTheField() = assertEquals(FieldEdit("Hi", 2), dictationEdit("Hi", 2, 2, "  "))
}
