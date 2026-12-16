package ly.anoma.hex.floating

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import androidx.annotation.RequiresApi
import ly.anoma.hex.keyboard.DictationTracker
import ly.anoma.hex.keyboard.FieldTyping
import ly.anoma.hex.speech.DictationFixStore
import ly.anoma.hex.speech.SpeechOptions
import ly.anoma.hex.speech.SpeechPreferences

/** Labs › Learn from my fixes for the floating mic: follows each dictation for a minute in the field it went into
 * ([DictationFollower]) and keeps the word pairs the person corrected, as the keyboard does. Off, or with no dictation
 * to follow, it reads nothing. [FloatingButtonService] calls [check] as the cursor moves, and it checks by itself every
 * [DictationTracker.checkInterval] meanwhile. All on the main thread. Android 13 and later only: before that the
 * service has no input connection, and a field's accessibility text can be its placeholder and doesn't say when the
 * field asks keyboards not to learn. */
internal class FloatingFixes(private val service: AccessibilityService, private val speech: SpeechPreferences) {
    private val main = Handler(Looper.getMainLooper())
    private val tick = Runnable { check() }
    private val store by lazy { DictationFixStore(service) }
    private var field: DictatedField? = null
    private var follower = follower()

    @SuppressLint("NewApi") // there is a field only from Android 13 ([inserted])
    private fun follower() = DictationFollower({ field?.read(it) }, SystemClock::elapsedRealtime) { edit ->
        Log.i(TAG, "dictation ${edit.outcome}, ${edit.pairs.size} fixes")
        if (speech.learnFixes) store.record(edit)
    }

    /** [typed] just went into [node], dictated with [options] from the raw [heard] transcript. Its first check waits
     * for the next turn of the main thread, so the insertion never waits for it. */
    fun inserted(typed: Insertion.Typed, heard: String, options: SpeechOptions, node: AccessibilityNodeInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (!options.learnFixes || !speech.learnFixes || options.translate) return
        field = DictatedField.of(service, node) ?: return
        follower.inserted(heard, typed)
        main.removeCallbacks(tick)
        main.post(tick)
    }

    fun check() = following { check() }

    /** A new dictation is starting: the one before it is judged from the field as it is now. */
    fun settle() = following { settle() }

    /** The service is stopping. */
    fun close() = following { finish() }

    /** Runs [step] if a dictation is being followed, then sets the next check, or lets the field go once it isn't. With
     * the lab turned off meanwhile, what was held is dropped instead. */
    private fun following(step: DictationFollower.() -> Unit) {
        if (!follower.isFollowing) return
        main.removeCallbacks(tick)
        if (speech.learnFixes) follower.step() else follower = follower()
        if (follower.isFollowing) main.postDelayed(tick, DictationTracker.checkInterval) else field = null
    }

    private companion object {
        const val TAG = "HexFloating"
    }
}

/** The field a dictation was typed into, read back through the service's input connection, which never gives a
 * placeholder as text. [input] is its input as last started: a new one is another field, or the same one restarted (an
 * app that sets its whole text, a switch of keyboard), which [node] tells apart. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class DictatedField private constructor(private val service: AccessibilityService,
                                                private val node: AccessibilityNodeInfo, private var input: EditorInfo) {
    /** Its text, up to [length] characters either side of the selection, or null when it has no input now, can't be
     * read, or says there is more before the part it gave. */
    fun read(length: Int): FieldText? {
        val started = service.startedInput() ?: return null
        val editor = started.currentInputEditorInfo ?: return null
        if (editor !== input) {
            if (!learnable(editor) || service.focusedEditable() != node) return null
            input = editor
        }
        val around = started.currentInputConnection?.getSurroundingText(length, length, 0) ?: return null
        val text = around.text.toString()
        val (from, to) = selection(text, around.selectionStart, around.selectionEnd)
        if (around.offset > 0 && from < length) return null
        return FieldText(text.substring(0, from), text.substring(from, to), text.substring(to))
    }

    companion object {
        /** [node], which has the input now, or null when Hex must not learn there: a password, email or number field, or
         * one that asks keyboards not to learn (a browser's incognito tab). The keyboard's own rule. */
        fun of(service: AccessibilityService, node: AccessibilityNodeInfo): DictatedField? =
            service.startedInput()?.currentInputEditorInfo?.takeIf(::learnable)?.let { DictatedField(service, node, it) }

        private fun learnable(editor: EditorInfo) =
            FieldTyping.of(editor.inputType, editor.imeOptions).let { it.words && it.learns }
    }
}
