package ly.anoma.hex.speech

/** A recording divided, as it grows, into stretches that can be written before it ends (Labs › Hinglish dictation,
 * [EarlyText]), fed its blocks in order. [finished] ones never change. [paused] is the rest while the person pauses: all
 * there is to write unless they go on.
 *
 * A pause is [PAUSE_MS] without voice, where voice also stands out from the room: louder than [OVER_ROOM] times the level
 * a tenth of the blocks so far stay under. In a quiet room that is below [VOICED], so a pause starts where today's speech
 * ends and [paused] is exactly what a recording stopped then would keep; where the room itself is louder than [VOICED]
 * (a fan at -43 dBFS), [VOICED] alone never hears one. Anything louder than [ALWAYS_VOICE] is voice whatever the room, so
 * somebody trailing off isn't taken for a pause; in a room that loud there are none, and nothing is written early.
 *
 * Speech that goes on after a pause finishes the stretch before it once that held [MIN_SPEECH_MS] of it. On 190 s of one
 * person's Hinglish and English with pauses of up to a second, 2 to 3% of words differed from each sentence written alone
 * with stretches of at least 5, 6 or 8 s, against 5% for pieces of up to 20 s; with at least 3 or 4 s, 4 to 5% did. */
internal class SpeechStretches(private val pcm: ShortArray, private val rate: Int = 16_000) {
    val finished = mutableListOf<IntRange>()
    var paused: IntRange? = null
        private set
    /** [paused] once it is worth decoding early: immediately at [PAUSE_MS] when the stretch already holds [MIN_SPEECH_MS]
     * (so continuing speech keeps it as [finished] rather than discarding it), else after [SHORT_PAUSE_MS] so brief
     * mid-sentence breaths don't burn CPU on decodes that get aborted moments later. */
    var readyPaused: IntRange? = null
        private set
    /** Where the rest starts: -1 before any speech, its speech's lead included after. */
    private var start = -1
    /** Where the rest's speech starts. */
    private var speech = 0
    private val voice = SpeechEdges(rate)
    /** The blocks' levels so far, sorted. */
    private val levels = ArrayList<Double>()

    /** The block [at, at + n) was recorded, at the level [rms]; today's speech starts at [first] ([SpeechEdges], -1: none yet). */
    fun block(at: Int, n: Int, rms: Double, first: Int) {
        // Not the start sound's zeroed head (Labs › Dictation sounds), which says nothing about the room.
        if (rms > 0) levels.add(levels.binarySearch(rms).let { if (it < 0) -it - 1 else it }, rms)
        val room = levels.getOrElse(levels.size / 10) { 0.0 }
        val before = voice.last
        voice.block(at, n, rms > (OVER_ROOM * room).coerceIn(VOICED, ALWAYS_VOICE))
        if (first < 0 || voice.first < 0) return
        if (start < 0) { start = lead(first); speech = voice.first }
        val count = at + n
        paused?.let { pause ->
            if (voice.last == before) {
                val quietFor = count - voice.last
                if (readyPaused == null && (before - speech >= rate * MIN_SPEECH_MS / 1000 || quietFor >= rate * SHORT_PAUSE_MS / 1000)) {
                    readyPaused = pause
                }
                return
            }
            if (before - speech >= rate * MIN_SPEECH_MS / 1000) {
                finished += pause
                speech = voice.start
                start = maxOf(pause.last + 1, lead(speech))
            }
            paused = null
            readyPaused = null
        }
        val quiet = count - voice.last >= rate * PAUSE_MS / 1000
        if (quiet && voice.last > speech) {
            val pause = start until voice.last + rate * SPEECH_TAIL_MS / 1000
            paused = pause
            if (voice.last - speech >= rate * MIN_SPEECH_MS / 1000 || count - voice.last >= rate * SHORT_PAUSE_MS / 1000) {
                readyPaused = pause
            }
        } else if (count - start > MAX) {
            // Nobody talks this long without a pause: the rest is cut where a whole recording would be.
            val cut = SpeechPieces.cut(pcm, start, MAX)
            SpeechPieces.speech(pcm, start, cut)?.let(finished::add)
            start = cut; speech = cut
        }
    }

    /** What to write, in order, now that recording stopped and today's rule keeps [span] of it. */
    fun all(span: IntRange): List<IntRange> = when {
        paused != null -> finished + listOf(paused!!)
        finished.isEmpty() -> listOf(span)
        else -> finished + listOfNotNull(SpeechPieces.speech(pcm, start, span.last + 1))
    }

    private fun lead(first: Int) = maxOf(0, first - rate * SPEECH_LEAD_MS / 1000)

    companion object {
        /** As long as the audio kept after speech, so a pause holds all of it. */
        const val PAUSE_MS = SPEECH_TAIL_MS
        /** How long a quiet pause must last before a short (< [MIN_SPEECH_MS]) stretch starts decoding speculatively. */
        const val SHORT_PAUSE_MS = 900
        const val MIN_SPEECH_MS = 6000
        private const val OVER_ROOM = 2.5
        /** -30 dBFS; speech near the phone is about -20. */
        private const val ALWAYS_VOICE = .03
        private const val MAX = HinglishModel.MAX_SAMPLES
    }
}
