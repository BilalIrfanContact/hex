package ly.anoma.hex.floating

import ly.anoma.hex.keyboard.insertion
import ly.anoma.hex.speech.SpokenText

/** A field's full text after an edit, and where its caret goes. */
data class FieldEdit(val text: String, val caret: Int)

/** [words] put into a field holding [text] with the selection [start]..[end], the way the keyboard puts a dictation in:
 * the selection is replaced, a space is added on either side only where one is missing ([insertion]), and a first word
 * Whisper capitalised mid-sentence is lowercased ([SpokenText.continuing]). The caret lands after the inserted text.
 * An unknown selection (-1) is a caret at the end; a reversed one is put in order and both ends are clamped to [text].
 * A field showing its placeholder should be passed as empty text. Used by [insertAtCursor]. */
fun dictationEdit(text: String, start: Int, end: Int, words: String, language: String? = null): FieldEdit {
    val (from, to) = if (start < 0 || end < 0) text.length to text.length
        else minOf(start, end).coerceAtMost(text.length) to maxOf(start, end).coerceAtMost(text.length)
    val before = text.substring(0, from)
    val after = text.substring(to)
    val spaced = insertion(SpokenText.continuing(words, before, language), before.lastOrNull(), after.firstOrNull())
    if (spaced.isEmpty()) return FieldEdit(text, to)
    return FieldEdit(before + spaced + after, from + spaced.length)
}
