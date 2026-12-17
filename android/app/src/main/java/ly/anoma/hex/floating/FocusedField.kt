package ly.anoma.hex.floating

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.InputMethod
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.RequiresApi
import ly.anoma.hex.keyboard.DictationTracker
import ly.anoma.hex.keyboard.FieldTyping

/** The editable, non-password text field that has input focus in the app in front, or null. Dictation inserts into it
 * ([insertAtCursor]), and [hasDictatableField] falls back to it when Android hasn't started an input session yet.
 *
 * findFocus(FOCUS_INPUT) lags: right after a field gains focus it often still returns a plain, non-editable view
 * while the field itself is already in the window's tree, editable and focused. So when findFocus has no editable
 * node, the active window's tree is searched for one that is editable and focused. */
internal fun AccessibilityService.focusedEditable(): AccessibilityNodeInfo? {
    findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { if (it.isEditable) return it.takeUnless(AccessibilityNodeInfo::isPassword) }
    val queue = ArrayDeque<AccessibilityNodeInfo>()
    queue.add(rootInActiveWindow ?: return null)
    while (queue.isNotEmpty()) {
        val node = queue.removeFirst()
        if (node.isEditable && node.isFocused) return node.takeUnless(AccessibilityNodeInfo::isPassword)
        for (i in 0 until node.childCount) node.getChild(i)?.let(queue::add)
    }
    return null
}

/** Whether a non-password editable text field is ready for the floating mic. On Android 13+, a started accessibility
 * input session already carries the field's [android.view.inputmethod.EditorInfo], answering directly without an
 * accessibility tree walk; TYPE_NULL fields (such as terminals or non-text views) and earlier Android versions fall
 * back to [focusedEditable]. */
internal fun AccessibilityService.hasDictatableField(): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        startedInput()?.currentInputEditorInfo?.let { editor ->
            val field = FieldTyping.of(editor.inputType, editor.imeOptions)
            if (field.secure) return false
            if (!field.keyEvents) return true
        }
    }
    return focusedEditable() != null
}

/** The input Hex's accessibility input method has started in the focused field (Android 13+, flagInputMethodEditor):
 * its connection types there as a keyboard does, and its EditorInfo says what kind of field it is. Null below Android
 * 13 and until the field's input has started, which can lag its focus. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal fun AccessibilityService.startedInput(): InputMethod? = inputMethod?.takeIf { it.currentInputStarted }

/** What [insertAtCursor] did with a dictation. */
internal sealed interface Insertion {
    /** The field took neither way in, or is a password field; nothing changed. */
    data object Refused : Insertion
    /** The field's whole text was set, so there is no input connection to read it back through. */
    data object Set : Insertion
    /** [text] was typed through the input connection, between the [before] and [after] next to the cursor. */
    class Typed(val text: String, val before: String, val after: String) : Insertion
}

/** Puts [words] into editable [node] at its cursor (replacing a selection) with [dictationText]'s spacing and case in
 * [language] (a dictation language code), the caret ending after them. Refused for a password field or when the field
 * takes neither way in below.
 *
 * From Android 13 it commits the text through the field's input connection ([startedInput]), as a keyboard's commit
 * does, with the spacing worked out from the editor's own text around the cursor (no placeholder to mistake). Setting
 * the whole text from here instead leaves the editor and the keyboard out of step (Google Keep with Gboard: Enter only
 * moved the caret afterwards), so ACTION_SET_TEXT and ACTION_SET_SELECTION are only the fallback: below Android 13,
 * before the field's input has started, or when the editor gives no text around the cursor.
 *
 * For that fallback a field showing its placeholder counts as empty: some apps (WhatsApp) report the hint as the text
 * without isShowingHintText, so text equal to the hint is a placeholder too, and its selection is ignored. */
internal fun AccessibilityService.insertAtCursor(node: AccessibilityNodeInfo, words: String, language: String? = null): Insertion {
    if (node.isPassword) return Insertion.Refused
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        commit(words, language)?.let { committed ->
            if (committed is Insertion.Typed) Log.i(TAG, "inserted by input connection")
            return committed
        }
    }
    val current = node.text?.toString().orEmpty()
    val placeholder = node.isShowingHintText || (current.isNotEmpty() && current == node.hintText?.toString())
    val edit = if (placeholder) dictationEdit("", 0, 0, words, language)
        else dictationEdit(current, node.textSelectionStart, node.textSelectionEnd, words, language)
    val set = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, edit.text) }
    if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, set)) return Insertion.Refused
    val caret = Bundle().apply {
        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, edit.caret)
        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, edit.caret)
    }
    node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, caret)
    Log.i(TAG, "inserted by setting the text")
    return Insertion.Set
}

/** Commits [words] at the cursor through the started input: refused for a password field, null when there is no usable
 * connection (none started yet, a key-events-only field, or no text around the cursor). commitText reports nothing
 * back, so an editor that answered for its text is taken to have taken the commit. Spacing and case need only the
 * characters next to the selection and the sentence before it, so [AROUND] each side is enough, and more than
 * following the dictation afterwards needs ([DictationTracker.anchorLength]). */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun AccessibilityService.commit(words: String, language: String?): Insertion? {
    val input = startedInput() ?: return null
    val editor = input.currentInputEditorInfo ?: return null
    val field = FieldTyping.of(editor.inputType, editor.imeOptions)
    if (field.secure) return Insertion.Refused
    if (field.keyEvents) return null
    val connection = input.currentInputConnection ?: return null
    val around = connection.getSurroundingText(AROUND, AROUND, 0) ?: return null
    val text = around.text.toString()
    val added = dictationText(text, around.selectionStart, around.selectionEnd, words, language)
    if (added.isNotEmpty()) connection.commitText(added, 1, null)
    val (from, to) = selection(text, around.selectionStart, around.selectionEnd)
    return Insertion.Typed(added, text.substring(0, from), text.substring(to))
}

private const val TAG = "HexFloating"
private const val AROUND = 64
