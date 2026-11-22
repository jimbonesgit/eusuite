package com.eumeter.keys.core

/**
 * Finding the phrase someone MEANT, when the vault can confirm it.
 *
 * A vault's key id (eulock.json, and in front of every sealed line) is
 * derived from the phrase, so a candidate phrase either produces that id or
 * it doesn't — a false match is a 1-in-2^64 event. That makes it safe to
 * search for the usual slips:
 *
 *  - one word wrong, misspelt beyond recognition, or left as "?"  (24 × 2048 tries)
 *  - one word missing                                               (24 × 2048 tries)
 *  - two neighbouring words swapped                                 (23 tries)
 *
 * Only the BIP39 checksum survivors (about 1 in 256) are taken through key
 * derivation, so a full search is a fraction of a second. A repair is offered
 * ONLY when exactly one candidate matches one of [keyIds]; otherwise nothing
 * is guessed.
 */
object PhraseRepair {
    sealed interface Result {
        data class Found(val phrase: Phrase, val change: String) : Result
        data object NotFound : Result
    }

    fun repair(text: String, keyIds: Set<String>): Result {
        if (keyIds.isEmpty()) return Result.NotFound
        val tokens = PhraseReader.tokens(text.replace("?", " qqqq "))
        val indexes: List<Int?> = tokens.map { if (it == "qqqq") null else PhraseReader.resolve(it) }
        val found = LinkedHashMap<String, Pair<ByteArray, String>>()

        fun consider(idx: IntArray, change: String) {
            val e = PhraseCodec.fromIndexes(idx) ?: return
            val id = VaultKeys.keyIdOf(e)
            if (id in keyIds) found.putIfAbsent(e.toHex(), e to change) else e.fill(0)
        }

        val unknown = indexes.withIndex().filter { it.value == null }.map { it.index }
        when (indexes.size) {
            Phrase.WORDS -> when (unknown.size) {
                0 -> {
                    val base = IntArray(Phrase.WORDS) { indexes[it]!! }
                    consider(base.copyOf(), "")
                    for (p in 0 until Phrase.WORDS) for (w in 0 until 2048) {
                        if (w == base[p]) continue
                        val c = base.copyOf(); c[p] = w
                        consider(c, "word ${p + 1} is \"${Bip39.words[w]}\", not \"${tokens[p]}\"")
                    }
                    for (p in 0 until Phrase.WORDS - 1) {
                        if (base[p] == base[p + 1]) continue
                        val c = base.copyOf(); c[p] = base[p + 1]; c[p + 1] = base[p]
                        consider(c, "words ${p + 1} and ${p + 2} were the other way round")
                    }
                }
                1 -> {
                    val p = unknown[0]
                    for (w in 0 until 2048) {
                        val c = IntArray(Phrase.WORDS) { if (it == p) w else indexes[it]!! }
                        consider(c, "word ${p + 1} is \"${Bip39.words[w]}\"" +
                            (tokens[p].takeIf { it != "qqqq" }?.let { " (typed \"$it\")" } ?: ""))
                    }
                }
            }
            Phrase.WORDS - 1 -> if (unknown.isEmpty()) {
                val known = IntArray(Phrase.WORDS - 1) { indexes[it]!! }
                for (p in 0 until Phrase.WORDS) for (w in 0 until 2048) {
                    val c = IntArray(Phrase.WORDS) { i -> when { i < p -> known[i]; i == p -> w; else -> known[i - 1] } }
                    consider(c, "a word was missing at position ${p + 1}: \"${Bip39.words[w]}\"")
                }
            }
        }
        val only = found.values.singleOrNull()
        val result = if (only != null) Result.Found(Phrase(only.first), only.second) else Result.NotFound
        found.values.forEach { it.first.fill(0) }
        return result
    }
}
