package ly.anoma.hex.floating

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.content.pm.PackageManager
import android.util.Log
import android.widget.Toast
import ly.anoma.hex.R
import ly.anoma.hex.keyboard.speechNote
import ly.anoma.hex.speech.DictationPlace
import ly.anoma.hex.speech.LocalSpeech
import ly.anoma.hex.speech.MicCapture
import ly.anoma.hex.speech.SpeechOptions
import ly.anoma.hex.speech.SpeechPhase
import ly.anoma.hex.speech.SpeechPreferences

/** The floating mic's dictation, with the keyboard's [MicCapture] and its options: the same language, style, model,
 * notes and 1-minute stop. [FloatingButtonService] calls [start] on a tap and [finish]/[cancel] from the bar's ✓/✕, all
 * on the main thread; [changed] gets each phase and [level] the microphone's level while it records. The text goes in
 * at the cursor of whichever field is focused when it is ready ([insertAtCursor]). MicCapture's notes (no speech heard,
 * stopped at 1 minute, failures) and a text that couldn't go in show as a short toast. What went in is
 * followed for a minute while Labs › Learn from my fixes is on ([fixes]). */
internal class FloatingDictation(private val context: AccessibilityService, private val changed: (SpeechPhase) -> Unit,
                                 level: (Float) -> Unit) {
    private val speech = SpeechPreferences(context)
    private val fixes = FloatingFixes(context, speech)
    private val capture = MicCapture(context.applicationContext, LocalSpeech(context.applicationContext),
        DictationPlace.Floating, update = { phase, note -> context.speechNote(note)?.let(::say); changed(phase) },
        meter = level, insert = { text, heard, options, _ -> insert(text, heard, options) })

    /** Starts recording, or says why it can't (the microphone not allowed in Hex yet). */
    fun start() {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Log.i(TAG, "microphone not allowed")
            say(context.getString(R.string.keyboard_hint_microphone))
            return
        }
        if (!capture.canStart) return
        // First, so a fix just made to the dictation before counts for this one, as the keyboard does. One read of the field.
        fixes.settle()
        capture.start(speech.options(null))
    }

    /** The cursor moved in the focused field, or its input started. */
    fun cursorMoved() = fixes.check()

    /** ✓: the microphone stops and what was heard is transcribed. */
    fun finish() = capture.finish()

    /** ✕: discards the recording, or stops its transcription; nothing goes in. */
    fun cancel() = capture.cancel(sound = true)

    fun close() {
        capture.close()
        fixes.close()
    }

    /** The text goes in as the keyboard's would, in the language it was written in. With no field, or one that refuses
     * it (some browser and banking fields), it is lost for now and the toast says dictation can't go there. */
    private fun insert(text: String, heard: String, options: SpeechOptions) {
        val field = context.focusedEditable()
        val result = field?.let { context.insertAtCursor(it, text, if (options.translate) "en" else options.spoken.code) }
        Log.i(TAG, when (result) { null -> "no field"; Insertion.Refused -> "refused"; else -> "inserted" })
        if (result == null || result == Insertion.Refused) say(context.getString(R.string.voice_only_unavailable))
        if (result is Insertion.Typed) fixes.inserted(result, heard, options, field)
    }

    private fun say(note: String) = Toast.makeText(context, note, Toast.LENGTH_SHORT).show()

    private companion object {
        const val TAG = "HexFloating"
    }
}
