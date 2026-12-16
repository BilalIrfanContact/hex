package ly.anoma.hex.speech

import kotlin.math.sqrt

/** A long dictation cut into pieces at its quietest moments, for a model that loses its way in long audio. The cut is
 * desktop Hex's (quiet_cut in src/transcription/gguf_session.rs). */
internal object SpeechPieces {
    private const val RATE = 16_000
    /** The span a cut goes through the middle of: the quietest 100 ms in a full piece's last five seconds. */
    private const val QUIET = RATE / 10
    private const val SEARCH = RATE * 5
    private const val BLOCK = RATE / 25

    /** The parts of [pcm]'s first [count] samples to decode in order, none longer than [max] samples. One that fits is
     * given whole; the pieces of a longer one are trimmed to their speech as a recording is ([speechSpan]), and a piece
     * with none is left out. */
    fun of(pcm: ShortArray, count: Int, max: Int): List<IntRange> {
        if (count <= max) return listOf(0 until count)
        val pieces = mutableListOf<IntRange>()
        var start = 0
        while (start < count) {
            val end = if (count - start <= max) count else cut(pcm, start, max)
            speech(pcm, start, end)?.let { pieces += it }
            start = end
        }
        return pieces
    }

    /** Where a piece that starts at [start] and goes on past [max] samples ends: its quietest moment. */
    fun cut(pcm: ShortArray, start: Int, max: Int) = quietest(pcm, start + max - minOf(SEARCH, max / 2), start + max)

    /** The middle of the quietest [QUIET] samples in [from, to), the latest on a tie. */
    private fun quietest(pcm: ShortArray, from: Int, to: Int): Int {
        fun energy(at: Int) = pcm[at].toLong() * pcm[at]
        var sum = 0L
        for (i in from until from + QUIET) sum += energy(i)
        var least = sum
        var at = from
        for (i in from + 1..to - QUIET) {
            sum += energy(i + QUIET - 1) - energy(i - 1)
            if (sum <= least) { least = sum; at = i }
        }
        return at + QUIET / 2
    }

    /** The speech in [from, to) with its margins, as a recording's is kept; null for none. */
    fun speech(pcm: ShortArray, from: Int, to: Int): IntRange? {
        val edges = SpeechEdges(RATE)
        for (at in from until to step BLOCK) {
            val n = minOf(BLOCK, to - at)
            var energy = 0.0
            for (i in at until at + n) energy += pcm[i].toDouble() * pcm[i]
            edges.block(at - from, n, sqrt(energy / n) / 32768.0 > VOICED)
        }
        if (edges.first < 0) return null
        return speechSpan(edges.first, edges.last, to - from, RATE).let { it.first + from..it.last + from }
    }
}
