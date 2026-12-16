package ly.anoma.hex.floating

import ly.anoma.hex.keyboard.insertion
import ly.anoma.hex.speech.SpokenText

/** A field's full text after an edit, and where its caret goes. */
data class FieldEdit(val text: String, val caret: Int)

/** The text that replaces the selection [start]..[end] of a field holding [text] when [words] go in the way the
 * keyboard puts a dictation in: a space on either side only where one is missing ([insertion]), and a first word
 * Whisper capitalised mid-sentence lowercased ([SpokenText.continuing]). Empty when there is nothing to insert.
 * An unknown selection (-1) is a caret at the end; a reversed one is put in order and both ends are clamped to [text].
 * A field showing its placeholder should be passed as empty text. [insertAtCursor] commits this through the field's
 * input connection. */
fun dictationText(text: String, start: Int, end: Int, words: String, language: String? = null): String {
    val (from, to) = selection(text, start, end)
    val before = text.substring(0, from)
    return insertion(SpokenText.continuing(words, before, language), before.lastOrNull(), text.getOrNull(to))
}

/** The field after [dictationText] replaces its selection, with the caret after the inserted text. [insertAtCursor]
 * sets this when the field has no input connection to commit through. */
fun dictationEdit(text: String, start: Int, end: Int, words: String, language: String? = null): FieldEdit {
    val (from, to) = selection(text, start, end)
    val spaced = dictationText(text, start, end, words, language)
    if (spaced.isEmpty()) return FieldEdit(text, to)
    return FieldEdit(text.substring(0, from) + spaced + text.substring(to), from + spaced.length)
}

/** [start]..[end] in order and within [text]; unknown (-1) is the end. */
internal fun selection(text: String, start: Int, end: Int) =
    if (start < 0 || end < 0) text.length to text.length
    else minOf(start, end).coerceAtMost(text.length) to maxOf(start, end).coerceAtMost(text.length)
