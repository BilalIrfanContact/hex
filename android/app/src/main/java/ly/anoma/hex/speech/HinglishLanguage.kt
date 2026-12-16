package ly.anoma.hex.speech

import android.content.Context
import java.util.concurrent.Executors

/** The language Labs › Hinglish dictation's model is told to write, heard while the person is still talking: English when
 * the bundled Whisper model clearly takes the first [SAMPLES] of speech for it, else Hinglish, the setting that writes
 * everything but misses more words of English alone. It listens on a thread of its own with its own copy of the bundled
 * model, loaded only meanwhile, so a dictation never waits for it: no answer in time means Hinglish. */
internal object HinglishLanguage {
    /** What it hears from where the speech starts: 3 s. */
    const val SAMPLES = 3 * 16_000
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "Hex speech language").apply { isDaemon = true } }
    /** The last dictation it took for English. */
    @Volatile private var english = 0L
    /** The last dictation it was done with, whatever it heard. */
    @Volatile private var done = 0L

    /** Listens to [audio], [job]'s first speech, off the caller's thread. */
    fun listen(app: Context, audio: ShortArray, job: Long) = worker.execute {
        // A library that didn't load throws UnsatisfiedLinkError the first time and NoClassDefFoundError after it.
        try {
            if (Whisper.detectEnglish(app.assets, audio, SpeechModel.threads, SpeechModel.poolMask, job) == 1) english = job
        } catch (_: LinkageError) {} finally { done = job }
    }

    /** Whether [job] is English, or null while it is still being heard. */
    fun answer(job: Long): Boolean? = if (done == job) english == job else null

    /** [job] stopped recording: ends listening to it, answered or not, without waiting. Whether it is English. */
    fun stop(job: Long): Boolean {
        try { Whisper.stopDetecting(job) } catch (_: LinkageError) {}
        return english == job
    }
}
