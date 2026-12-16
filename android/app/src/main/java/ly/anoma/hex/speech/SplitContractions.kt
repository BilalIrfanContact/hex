package ly.anoma.hex.speech

/** Hinglish dictation's model writes English contractions without their apostrophe, in two words ("I ll", "Let s", "don t",
 * "nau o clock"). They are joined again only where one of the English words listed here comes before a lone lowercase ending,
 * which Roman-script Hindi never writes, so Hindi stays as it is ("arre re"). */
internal object SplitContractions {
    private val split = Regex("(?<![\\p{L}\\p{N}'’])(?:" + listOf(
        "i" to "m|ll|ve|d", "you|we|they" to "re|ll|ve|d", "he|she|it" to "s|ll|d", "that|there|who|what" to "s|ll",
        "let|here|where|how" to "s", "could|should|would|might|must" to "ve",
        "don|can|won|didn|doesn|isn|aren|wasn|weren|haven|hasn|hadn|couldn|shouldn|wouldn|ain" to "t", "o" to "clock",
    ).joinToString("|") { (word, ending) -> "(?i:$word) (?:$ending)" } + ")(?![\\p{L}\\p{N}'’])")

    fun joined(text: String) = split.replace(text) { match -> match.value.replace(' ', '\'') }
}
