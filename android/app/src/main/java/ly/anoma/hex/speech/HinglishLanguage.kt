package ly.anoma.hex.speech

import android.content.Context
import java.util.concurrent.Executors

/** The language Labs › Hinglish dictation's model is told to write, heard while the person is still talking: English when
 * the bundled Whisper model clearly takes the first [SAMPLES] of speech for it, else Hinglish, the setting that writes
 * everything but misses more words of English alone. It listens on a thread of its own with a cached copy of the bundled
 * model and paused threadpool, freed alongside [SpeechModel] on idle or memory trim so back-to-back dictations don't
 * reload ~75 MB from the APK every time. */
internal object HinglishLanguage {
    /** What it hears from where the speech starts: 3 s. */
    const val SAMPLES = 3 * 16_000
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "Hex speech language").apply { isDaemon = true } }
    /** Whether [Whisper.detectEnglish] has been used in this process, so [free] never loads libhexspeech.so unasked. */
    @Volatile private var used = false
    /** The last dictation it took for English. */
    @Volatile private var english = 0L
    /** The last dictation it was done with, whatever it heard. */
    @Volatile private var done = 0L

    /** Listens to [audio], [job]'s first speech, off the caller's thread. */
    fun listen(app: Context, audio: ShortArray, job: Long) = worker.execute {
        // A library that didn't load throws UnsatisfiedLinkError the first time and NoClassDefFoundError after it.
        try {
            used = true
            if (Whisper.detectEnglish(app.assets, audio, SpeechModel.threads, SpeechModel.poolMask, job) == 1) english = job
        } catch (_: LinkageError) {} finally { done = job }
    }

    /** Whether [job] is English, or null while it is still being heard. */
    fun answer(job: Long): Boolean? = if (done == job) english == job else null

    /** [job] stopped recording: ends listening to it, answered or not, without waiting. Whether it is English. */
    fun stop(job: Long): Boolean {
        if (used) try { Whisper.stopDetecting(job) } catch (_: LinkageError) {}
        return english == job
    }

    /** Releases the cached bundled Whisper detector and its threadpool. Called on [SpeechModel] idle, switch, or trim. */
    fun free() {
        if (!used) return
        try { Whisper.freeDetector() } catch (_: LinkageError) {}
    }
}
