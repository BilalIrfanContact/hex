package ly.anoma.hex.floating

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityNodeInfo

/** The editable text field that has input focus in the app in front, or null. [FloatingButtonService] shows its
 * button only while there is one, and dictation inserts into it.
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
