package dev.yazin.keyboard.engine.voice

/** A word TinyASR heard, and when, in seconds from the start of the chunk. */
data class SpokenWord(val start: Float, val end: Float, val text: String) {
    companion object {
        /** The native library's reply: a line per word, "start⇥end⇥text". */
        fun parse(lines: String): List<SpokenWord> = lines.lineSequence().filter { it.isNotEmpty() }.map { line ->
            val (start, end, text) = line.split('\t', limit = 3)
            SpokenWord(start.toFloat(), end.toFloat(), text)
        }.toList()

        /**
         * The text of a chunk read once by each language's model. A model mostly hears nothing in the other language.
         * When both heard words, one language after the other is kept in spoken order; over the same stretch, the
         * reading whose words fill more of the time wins, since a wrong one leaves gaps (docs/voice.md).
         */
        fun text(readings: List<List<SpokenWord>>): String {
            val heard = readings.filter { it.isNotEmpty() }.sortedBy { it.first().start }
            val inTurn = heard.zipWithNext().all { (a, b) -> a.last().end <= b.first().start }
            val words = if (inTurn) heard.flatten() else heard.maxBy { r -> r.sumOf { (it.end - it.start).toDouble() } }
            // "..." marks a sentence cut off mid-thought, which a pause in dictation isn't.
            return words.joinToString(" ") { it.text }.removeSuffix("...")
        }
    }
}
