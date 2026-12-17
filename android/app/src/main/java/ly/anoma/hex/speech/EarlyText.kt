package ly.anoma.hex.speech

import java.util.concurrent.Executor

/** A Hinglish dictation written while the person talks, so little or nothing is left to write when they stop: what
 * [SpeechStretches] finds is decoded on [worker], the thread that writes every dictation. Anything that turns out not to
 * belong in the text is stopped or thrown away. One per recording; [pcm] is the recording, filled before each [block]. */
internal class EarlyText(private val pcm: ShortArray, private val recognizer: Recognizer, private val worker: Executor,
                         private val newJob: () -> Long) {
    private class Piece(val range: IntRange, val options: SpeechOptions, val job: Long) {
        var dropped = false
        var running = false
        var heard: Heard? = null
        val written get() = heard?.text != null
    }
    private val stretches = SpeechStretches(pcm)
    /** What is written or to be written, in order. Guarded by this, never held while decoding. */
    private var pieces = emptyList<Piece>()
    private var cancelled = false
    /** The last decode's times, for Labs › Diagnostics. */
    @Volatile var spent: SpeechModel.Spent? = null
        private set

    /** How much was written when recording stopped. */
    enum class Ready { All, Partly, None }

    /** Whether an early decode is currently running on [worker]. */
    val isDecoding @Synchronized get() = pieces.any { it.running }

    /** The recorder read a block ([SpeechStretches.block]). [options] are what a text started now is written with, or null
     * while its language is still being heard: nothing new starts until that is known. */
    fun block(at: Int, n: Int, rms: Double, first: Int, options: SpeechOptions?) {
        stretches.block(at, n, rms, first)
        synchronized(this) {
            val wanted = stretches.finished + listOfNotNull(stretches.readyPaused)
            keep(wanted, options)
            if (options != null && !cancelled) for (range in wanted) if (pieces.none { it.range == range }) {
                val piece = Piece(range, options, newJob())
                pieces += piece
                worker.execute { try { write(piece) } catch (_: Throwable) {} }
            }
        }
    }

    /** Recording stopped, its speech at [span] and its language settled in [options]: whatever isn't part of the text
     * stops now, so it never holds up the rest. Returns how much is ready. */
    @Synchronized fun stop(span: IntRange, options: SpeechOptions): Ready {
        val wanted = stretches.all(span)
        keep(wanted, options)
        val ready = when {
            pieces.size == wanted.size && pieces.all { it.written } -> Ready.All
            pieces.any { it.written || it.running } -> Ready.Partly
            else -> Ready.None
        }
        pieces = wanted.map { range -> pieces.find { it.range == range } ?: Piece(range, options, newJob()) }
        return ready
    }

    /** Samples in the text, and stretches they are written in, once stopped. */
    val kept @Synchronized get() = pieces.sumOf { it.range.count() }
    val count @Synchronized get() = pieces.size

    /** The whole text once stopped, on [worker]: what isn't written yet is written now, and what failed is tried again. */
    fun text(): Heard {
        val heard = synchronized(this) { pieces }.map { piece -> write(piece)?.takeIf { it.text != null } ?: return Heard(null) }
        return heard.singleOrNull()
            ?: Heard(SplitContractions.joined(heard.mapNotNull { it.text }.filter(String::isNotEmpty).joinToString(" ")))
    }

    /** The dictation was discarded: stops everything, for good. */
    @Synchronized fun cancel() { cancelled = true; keep(emptyList(), null) }

    /** Drops every piece outside [wanted], or written with other options than [options] (null: not known yet). */
    private fun keep(wanted: List<IntRange>, options: SpeechOptions?) {
        val (kept, gone) = pieces.partition { it.range in wanted && (options == null || it.options == options) }
        for (piece in gone) {
            piece.dropped = true
            // Only the one running: the recognizer remembers a single job to stop.
            if (piece.running) recognizer.abort(piece.job)
        }
        pieces = kept
    }

    /** Writes [piece] unless it is written already; null when it was dropped. */
    private fun write(piece: Piece): Heard? {
        synchronized(this) {
            if (cancelled || piece.dropped) return null
            if (piece.written) return piece.heard
            piece.running = true
        }
        try {
            val audio = padded(pcm, piece.range)
            val heard = recognizer.decode(audio, audio.size, piece.options, piece.job)
            spent = recognizer.spent(piece.job)
            synchronized(this) { piece.heard = heard }
            return heard
        } finally {
            synchronized(this) { piece.running = false }
        }
    }
}
