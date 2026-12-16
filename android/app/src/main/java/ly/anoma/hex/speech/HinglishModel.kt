package ly.anoma.hex.speech

import android.content.Context

/** Labs › Hinglish dictation's model while it is loaded. Only [SpeechModel] uses it, under its lock ([abort] aside), so it
 * is the one model loaded, kept and freed as the others are. It has no fallback: when it can't run, nothing is written. */
internal object HinglishModel {
    /** The longest audio decoded at once; a longer dictation goes in pieces ([SpeechPieces]). On 428 s of one person's
     * Hinglish and English, pieces of up to 10, 15, 20 and 30 s differed from each sentence decoded alone in 4% of words;
     * up to 40 s it was 8%, with whole sentences missing, and up to 60 s 14%. */
    private const val MAX_SAMPLES = 20 * 16_000
    /** The languages it writes here: English alone, with digits and full stops, or Hindi and English mixed, in Roman script. */
    const val ENGLISH = "en"
    const val HINGLISH = "hi-Latn"
    private var session = 0L
    /** Whether libhexhinglish.so has been loaded in this process: until then nothing touches [Hinglish]. */
    @Volatile private var used = false
    val loaded get() = session != 0L

    /** Opens the model, its file hashed once per process ([ModelStore.verified]), to decode on [cores]; false when
     * it can't. */
    fun open(app: Context, threads: Int, cores: Long): Boolean {
        if (loaded) return true
        if (!hinglishSupported) return false
        val file = ModelStore.hinglish.verified(app) ?: return false
        // A library that didn't load throws UnsatisfiedLinkError the first time and NoClassDefFoundError after it.
        try { session = Hinglish.load(file.absolutePath, threads, cores); used = true } catch (_: LinkageError) {}
        return loaded
    }

    /** What was said, every piece written in [language], or null when a piece failed or [abandoned]
     * says the person discarded the dictation. */
    fun decode(pcm: ShortArray, count: Int, language: String, job: Long, abandoned: () -> Boolean): String? {
        val texts = SpeechPieces.of(pcm, count, MAX_SAMPLES).map { piece ->
            if (abandoned()) return null
            val audio = if (piece.first == 0) pcm else pcm.copyOfRange(piece.first, piece.last + 1)
            Hinglish.decode(session, audio, piece.count(), language, null, job)?.decodeToString()?.trim() ?: return null
        }
        return SplitContractions.joined(texts.filter(String::isNotEmpty).joinToString(" "))
    }

    fun abort(job: Long) { if (used) Hinglish.abort(job) }
    fun free() { if (loaded) Hinglish.free(session); session = 0L }
}
