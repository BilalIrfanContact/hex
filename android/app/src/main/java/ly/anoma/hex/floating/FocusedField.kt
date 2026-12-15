package ly.anoma.hex.floating

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.InputMethod
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.RequiresApi
import ly.anoma.hex.R
import ly.anoma.hex.keyboard.ClipboardRules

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

/** The input Hex's accessibility input method has started in the focused field (Android 13+, flagInputMethodEditor):
 * its connection types there as a keyboard does, and its EditorInfo says what kind of field it is. Null below Android
 * 13 and until the field's input has started, which can lag its focus. AccessibilityService's own InputMethod tracks
 * the start and finish, so the service needs no subclass. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal fun AccessibilityService.startedInput(): InputMethod? = inputMethod?.takeIf { it.currentInputStarted }

/** Puts [words] into editable [node] at its cursor (replacing a selection) with [dictationText]'s spacing and case in
 * [language] (a dictation language code), the caret ending after them. Returns false, changing nothing, for a password
 * field or when the app takes neither a paste nor ACTION_SET_TEXT (some browser and banking fields).
 *
 * It pastes, so the editor makes the change itself, as a keyboard's commit does: setting the whole text from here
 * leaves the editor and the keyboard out of step (Google Keep with Gboard: Enter only moved the caret afterwards).
 * Only a field that refuses the paste gets ACTION_SET_TEXT and ACTION_SET_SELECTION instead.
 *
 * A field showing its placeholder counts as empty: some apps (WhatsApp) report the hint as the text without
 * isShowingHintText, so text equal to the hint is a placeholder too, and its selection is ignored. */
internal fun Context.insertAtCursor(node: AccessibilityNodeInfo, words: String, language: String? = null): Boolean {
    if (node.isPassword) return false
    val current = node.text?.toString().orEmpty()
    val placeholder = node.isShowingHintText || (current.isNotEmpty() && current == node.hintText?.toString())
    val (text, start, end) = if (placeholder) Triple("", 0, 0)
        else Triple(current, node.textSelectionStart, node.textSelectionEnd)
    val added = dictationText(text, start, end, words, language)
    if (added.isEmpty()) return true
    if (paste(node, added)) { Log.i(TAG, "inserted by paste"); return true }
    val edit = dictationEdit(text, start, end, words, language)
    val set = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, edit.text) }
    if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, set)) return false
    val caret = Bundle().apply {
        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, edit.caret)
        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, edit.caret)
    }
    node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, caret)
    Log.i(TAG, "inserted by setting the text")
    return true
}

/** Pastes [text] into [node] through the clipboard, marked sensitive (Android 13+ shows no preview of it) and as Hex's
 * own (Clipboard history never keeps it). The clip before it comes back [RESTORE_MS] later, but only when Hex can read
 * it: Android lets only the focused app and the default keyboard read the clipboard, so while Hex isn't the keyboard
 * the read gives null and the dictation stays on the clipboard, to paste again by hand. */
private fun Context.paste(node: AccessibilityNodeInfo, text: String): Boolean {
    val clipboard = getSystemService(ClipboardManager::class.java) ?: return false
    val previous = runCatching { clipboard.primaryClip }.getOrNull()
    clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), text).apply {
        description.extras = PersistableBundle().apply {
            putBoolean(ClipboardRules.OWN, true) // as hexClip marks Hex's own copies
            putBoolean(ClipboardRules.SENSITIVE, true)
        }
    })
    // The app pastes before performAction returns; the delay is margin for one that reads the clip a moment later.
    val pasted = node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
    if (previous != null) Handler(Looper.getMainLooper()).postDelayed({ clipboard.setPrimaryClip(previous) }, RESTORE_MS)
    return pasted
}

private const val TAG = "HexFloating"
private const val RESTORE_MS = 300L
