package ly.anoma.hex.floating

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo

/** The editable text field that has input focus in the app in front, or null. [FloatingButtonService] shows its
 * button only while there is one, and dictation inserts into it ([insertAtCursor]).
 *
 * findFocus(FOCUS_INPUT) lags: right after a field gains focus it often still returns a plain, non-editable view
 * while the field itself is already in the window's tree, editable and focused. So when findFocus has no editable
 * node, the active window's tree is searched for one that is editable and focused. */
internal fun AccessibilityService.focusedEditable(): AccessibilityNodeInfo? {
    findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { if (it.isEditable) return it }
    val queue = ArrayDeque<AccessibilityNodeInfo>()
    queue.add(rootInActiveWindow ?: return null)
    while (queue.isNotEmpty()) {
        val node = queue.removeFirst()
        if (node.isEditable && node.isFocused) return node
        for (i in 0 until node.childCount) node.getChild(i)?.let(queue::add)
    }
    return null
}

/** Puts [words] into editable [node] at its cursor (replacing a selection) with [dictationEdit]'s spacing and case in
 * [language] (a dictation language code),
 * then moves the caret after them. Returns false, changing nothing, for a password field or when the app refuses
 * ACTION_SET_TEXT (some browser and banking fields do).
 *
 * A field showing its placeholder counts as empty: some apps (WhatsApp) report the hint as the text without
 * isShowingHintText, so text equal to the hint is a placeholder too, and its selection is ignored. */
internal fun insertAtCursor(node: AccessibilityNodeInfo, words: String, language: String? = null): Boolean {
    if (node.isPassword) return false
    val current = node.text?.toString().orEmpty()
    val placeholder = node.isShowingHintText || (current.isNotEmpty() && current == node.hintText?.toString())
    val edit = if (placeholder) dictationEdit("", 0, 0, words, language)
        else dictationEdit(current, node.textSelectionStart, node.textSelectionEnd, words, language)
    val text = Bundle().apply {
        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, edit.text)
    }
    if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, text)) return false
    val caret = Bundle().apply {
        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, edit.caret)
        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, edit.caret)
    }
    node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, caret)
    return true
}
