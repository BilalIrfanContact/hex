package ly.anoma.hex.floating

import ly.anoma.hex.keyboard.DictationTracker
import ly.anoma.hex.keyboard.TextAround
import ly.anoma.hex.speech.DictationEdit

/** A field's text as it is now: [before] the selection, the [selected] text (empty for a caret) and [after] it. */
internal class FieldText(val before: String, val selected: String, val after: String) {
    val whole get() = before + selected + after
}

/** Follows a floating dictation with the keyboard's [DictationTracker], while the person edits it with whatever keyboard
 * they use, and hands what became of it to [learned]. [read] gives the dictated field's text, up to that many characters
 * on each side of the selection, or null once it can't be read or something else has the input. It is called only when
 * the tracker needs the text, and never after its window. */
internal class DictationFollower(private val read: (Int) -> FieldText?, private val now: () -> Long,
                                 learned: (DictationEdit) -> Unit) {
    private var dictation = ""
    private var insertedAt = 0L
    /** Whether the field has shown the dictation as it went in. Until then nothing in it counts: the app may be behind,
     * give only part of its text, or have changed the words itself. */
    private var shown = false
    /** Whether the next thing to empty the field is the person deleting. Their keyboard's Delete can't be seen from
     * here as Hex's own can, so it is told from the last text seen: down to one character, or all of it selected. An app
     * that clears a message it sent empties it from anywhere else. */
    private var deleting = false

    private val field = object : TextAround {
        private var rest: String? = null

        // The tracker asks for the text before and then for the text after, so both come from one read. The selection
        // counts as after: the text being replaced is still the dictation's.
        override fun before(length: Int): String? {
            rest = null
            // The tracker waits for a deleted dictation to come back a little past its window; the field isn't read then.
            if (now() - insertedAt >= DictationTracker.editWindow) return null
            val text = read(length) ?: return null
            val whole = text.whole.plain()
            shown = shown || dictation in whole
            if (!shown) return null
            deleting = dictation.length > 1 && whole.isNotEmpty() &&
                (whole.length == 1 || text.selected.length == whole.length)
            rest = (text.selected + text.after).plain()
            return text.before.plain()
        }

        override fun after(length: Int) = rest.also { rest = null }
    }
    private val tracker = DictationTracker(field, now, learned)

    val isFollowing get() = tracker.isTracking

    /** [typed] just went in, from the raw [heard] transcript. */
    fun inserted(heard: String, typed: Insertion.Typed) {
        dictation = typed.text.plain()
        insertedAt = now()
        shown = false
        deleting = false
        tracker.inserted(heard, dictation, typed.before.plain(), typed.after.plain())
    }

    /** The cursor moved, or the check interval passed. */
    fun check() {
        tracker.observe()
        if (deleting) tracker.keyboardRemoved()
    }

    /** A new dictation is starting: the one before it is judged from the field as it is now. */
    fun settle() = tracker.settle()

    /** Following stops for good: the dictation is judged from the last text seen. */
    fun finish() = tracker.finish()

    /** Web editors swap a space at the edge of the text for a no-break one and back as the text around it changes. */
    private fun String.plain() = replace('\u00A0', ' ')
}
