package org.fossify.phone.helpers

/** Letters beside the list of contacts. */
object LetterIndex {
    /**
     * One contact in the wrong place would put its letter into the middle of the alphabet and hide the real one,
     * so the few that break the order take the letter of their neighbour.
     */
    fun tidy(letters: List<String>): List<String> {
        val kept = longestOrdered(letters.map { rank(it) })
        // another sorting, the letters say nothing about the order then
        if (kept.size < letters.size * 0.8f) return letters
        var last = kept.firstOrNull()?.let { letters[it] } ?: return letters
        val keptSet = kept.toHashSet()
        return letters.mapIndexed { index, letter -> if (index in keptSet) letter.also { last = it } else last }
    }

    // names without a letter are at the end of the list
    private fun rank(letter: String) = letter.firstOrNull()?.takeIf { it.isLetter() }?.code ?: Int.MAX_VALUE

    /** Positions of the longest part that never goes back. */
    private fun longestOrdered(ranks: List<Int>): List<Int> {
        val ends = ArrayList<Int>()
        val previous = IntArray(ranks.size) { -1 }
        ranks.forEachIndexed { index, rank ->
            var low = 0
            var high = ends.size
            while (low < high) {
                val middle = (low + high) / 2
                if (ranks[ends[middle]] <= rank) low = middle + 1 else high = middle
            }
            if (low > 0) previous[index] = ends[low - 1]
            if (low == ends.size) ends += index else ends[low] = index
        }
        return generateSequence(ends.lastOrNull()) { previous[it].takeIf { at -> at >= 0 } }.toList().reversed()
    }
}
