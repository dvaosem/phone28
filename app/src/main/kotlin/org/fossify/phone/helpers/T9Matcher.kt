package org.fossify.phone.helpers

import java.text.Normalizer

/** T9 search: digits typed on the dialpad are matched against contact names and phone numbers. */
object T9Matcher {
    private const val KEYS = "22233344455566677778889999" // a..z

    class Match(val rank: Int, val nameRange: IntRange?, val numberRange: IntRange?)

    const val RANK_NAME_START = 0
    const val RANK_WORD_START = 1
    const val RANK_NUMBER_START = 2
    const val RANK_NUMBER_INSIDE = 3
    const val RANK_NAME_INSIDE = 4

    private fun digitOf(char: Char): Char? {
        if (char in '0'..'9') return char
        val base = Normalizer.normalize(char.toString(), Normalizer.Form.NFD).firstOrNull()?.lowercaseChar() ?: return null
        return if (base in 'a'..'z') KEYS[base - 'a'] else null
    }

    private fun isWordStart(text: String, index: Int) = index == 0 || !text[index - 1].isLetterOrDigit()

    /** Name match: "628" finds "Marek", "4787" finds the second word in "Martin Hruška", spaces are skipped. */
    fun matchName(name: String, query: String): Match? {
        if (query.isEmpty() || query.any { it !in '0'..'9' }) return null
        val digits = StringBuilder()
        val positions = ArrayList<Int>()
        name.forEachIndexed { index, char ->
            digitOf(char)?.let {
                digits.append(it)
                positions.add(index)
            }
        }

        var inside: Match? = null
        var from = digits.indexOf(query)
        while (from >= 0) {
            val range = positions[from]..positions[from + query.length - 1]
            if (from == 0) return Match(RANK_NAME_START, range, null)
            if (isWordStart(name, range.first)) return Match(RANK_WORD_START, range, null)
            if (inside == null) inside = Match(RANK_NAME_INSIDE, range, null)
            from = digits.indexOf(query, from + 1)
        }

        // single letters inside a word are only noise
        return inside?.takeIf { query.length >= 3 }
    }

    /** Number match that treats 0903..., +421903... and 00421903... as the same number. */
    fun matchNumber(number: String, query: String): Match? {
        val wanted = query.filter { it.isDigit() }
        if (wanted.isEmpty() || query.any { it == '*' || it == '#' }) return null
        val digits = StringBuilder()
        val positions = ArrayList<Int>()
        number.forEachIndexed { index, char ->
            if (char in '0'..'9') {
                digits.append(char)
                positions.add(index)
            }
        }

        fun find(text: String): Match? {
            if (text.isEmpty()) return null
            val at = digits.indexOf(text)
            if (at < 0) return null
            val rank = if (at == 0) RANK_NUMBER_START else RANK_NUMBER_INSIDE
            return Match(rank, null, positions[at]..positions[at + text.length - 1])
        }

        find(wanted)?.let { return it }
        if (wanted.startsWith("00")) return if (wanted.length > 4) find(wanted.drop(2)) ?: find(wanted.drop(5)) else null
        // typed 0903, saved as +421 903
        if (wanted.startsWith("0") && wanted.length >= 3) {
            return find(wanted.drop(1))?.let { Match(RANK_NUMBER_START, null, it.numberRange) }
        }

        // typed +421903, saved as 0903
        if (query.startsWith("+") && wanted.length >= 6 && digits.startsWith("0")) {
            val local = find(wanted.drop(3))
            if (local != null && local.numberRange!!.first == positions[1]) return Match(RANK_NUMBER_START, null, local.numberRange)
        }

        return null
    }
}
