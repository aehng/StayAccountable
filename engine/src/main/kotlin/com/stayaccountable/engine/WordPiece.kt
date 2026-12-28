package com.stayaccountable.engine

import java.text.Normalizer

/**
 * BERT's uncased tokenizer, as the context model was trained with: lower case, accents off, punctuation
 * apart, then each word cut into the longest pieces in the model's vocabulary. A token's id is its position.
 */
class WordPiece(vocab: List<String>, private val maxTokens: Int = 128) {
    private val ids = HashMap<String, Long>(vocab.size * 2).apply { vocab.forEachIndexed { i, t -> put(t, i.toLong()) } }
    private val unknown = ids.getValue("[UNK]")
    private val start = ids.getValue("[CLS]")
    private val end = ids.getValue("[SEP]")

    fun encode(text: String): LongArray {
        val out = ArrayList<Long>(maxTokens)
        out.add(start)
        for (word in words(text)) {
            if (out.size >= maxTokens - 1) break
            out.addAll(pieces(word))
        }
        while (out.size > maxTokens - 1) out.removeAt(out.size - 1)
        out.add(end)
        return out.toLongArray()
    }

    private fun words(text: String): List<String> {
        val spaced = StringBuilder()
        val plain = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        var i = 0
        while (i < plain.length) {
            val c = plain.codePointAt(i)
            i += Character.charCount(c)
            val type = Character.getType(c).toByte()
            when {
                c == ' '.code || c == '\t'.code || c == '\n'.code || c == '\r'.code || type == Character.SPACE_SEPARATOR -> spaced.append(' ')
                c == 0 || c == 0xFFFD || type == Character.CONTROL || type == Character.FORMAT ||
                    type == Character.PRIVATE_USE || type == Character.SURROGATE -> Unit
                type == Character.NON_SPACING_MARK -> Unit
                isPunctuation(c) || isHan(c) -> spaced.append(' ').appendCodePoint(c).append(' ')
                else -> spaced.appendCodePoint(c)
            }
        }
        return spaced.split(' ').filter { it.isNotEmpty() }
    }

    private fun pieces(word: String): List<Long> {
        if (word.length > 100) return listOf(unknown)
        val found = ArrayList<Long>()
        var from = 0
        while (from < word.length) {
            var to = word.length
            var id: Long? = null
            while (to > from) {
                id = ids[if (from == 0) word.substring(from, to) else "##" + word.substring(from, to)]
                if (id != null) break
                to--
            }
            if (id == null) return listOf(unknown)
            found.add(id)
            from = to
        }
        return found
    }

    // BERT counts every ASCII symbol as punctuation, including $ + < = > ^ ` | ~.
    private fun isPunctuation(c: Int): Boolean =
        c in 33..47 || c in 58..64 || c in 91..96 || c in 123..126 || when (Character.getType(c).toByte()) {
            Character.CONNECTOR_PUNCTUATION, Character.DASH_PUNCTUATION, Character.START_PUNCTUATION,
            Character.END_PUNCTUATION, Character.INITIAL_QUOTE_PUNCTUATION, Character.FINAL_QUOTE_PUNCTUATION,
            Character.OTHER_PUNCTUATION,
            -> true
            else -> false
        }

    private fun isHan(c: Int): Boolean =
        c in 0x4E00..0x9FFF || c in 0x3400..0x4DBF || c in 0x20000..0x2A6DF || c in 0x2A700..0x2CEAF ||
            c in 0xF900..0xFAFF || c in 0x2F800..0x2FA1F
}
