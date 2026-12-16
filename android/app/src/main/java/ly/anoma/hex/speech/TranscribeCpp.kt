package ly.anoma.hex.speech

/** A Labs model run by transcribe.cpp, in a native library of its own (hextranscribe.cpp, CMakeLists.txt): each object
 * loads its library the first time it is used, so never while its switch is off. */
internal interface TranscribeCpp {
    /** A session, or 0 when it failed ([outOfMemory] says whether memory was why). Its decodes stay on [cores], a bit for
     * each (0: on any). */
    fun load(file: String, threads: Int, cores: Long): Long
    fun outOfMemory(): Boolean
    fun free(handle: Long)
    /** UTF-8 text, or null when it failed or [abort] stopped it. [language] is the one to write in, null for a model with
     * only one; [vocabulary] is the person's own words, in order. */
    fun decode(handle: Long, pcm: ShortArray, count: Int, language: String?, vocabulary: Array<String>?, job: Long): ByteArray?
    fun abort(job: Long)
}

/** Faster English dictation (Labs): NVIDIA's Parakeet TDT-CTC 110M, in libhexenglish.so. [decode]'s text is followed by
 * one "start\tend\tword" line per word (ms). */
internal object Parakeet : TranscribeCpp {
    init { System.loadLibrary("hexenglish") }
    external override fun load(file: String, threads: Int, cores: Long): Long
    external override fun outOfMemory(): Boolean
    external override fun free(handle: Long)
    external override fun decode(handle: Long, pcm: ShortArray, count: Int, language: String?, vocabulary: Array<String>?, job: Long): ByteArray?
    external override fun abort(job: Long)
}

/** Hinglish dictation (Labs): Indic-Transcribe-Flex writing Hindi and English speech in Roman script, in
 * libhexhinglish.so. It runs only where [hinglishSupported]; it takes no [decode] vocabulary. */
internal object Hinglish : TranscribeCpp {
    init { System.loadLibrary("hexhinglish") }
    external override fun load(file: String, threads: Int, cores: Long): Long
    external override fun outOfMemory(): Boolean
    external override fun free(handle: Long)
    external override fun decode(handle: Long, pcm: ShortArray, count: Int, language: String?, vocabulary: Array<String>?, job: Long): ByteArray?
    external override fun abort(job: Long)
}
