package com.stayaccountable.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class WordPieceTest {
    // id is the position, as in the model's vocab.txt.
    private val vocab = listOf("[PAD]", "[UNK]", "[CLS]", "[SEP]", "play", "##ing", "##s", "cafe", "!", "-", "game", "中")
    private val tokens = WordPiece(vocab, maxTokens = 8)

    private fun check(text: String, vararg ids: Long) = assertArrayEquals(ids, tokens.encode(text))

    @Test fun `words are split into known pieces`() = check("playing games", 2, 4, 5, 10, 6, 3)

    @Test fun `case and accents are ignored`() = check("Café PLAY", 2, 7, 4, 3)

    @Test fun `punctuation stands alone`() = check("play-game!", 2, 4, 9, 10, 8, 3)

    @Test fun `a word with an unknown part is unknown as a whole`() = check("playxyz game", 2, 1, 10, 3)

    @Test fun `han characters are words of their own`() = check("play中game", 2, 4, 11, 10, 3)

    @Test fun `long text is cut and still closed`() = check("play play play play play play play play", 2, 4, 4, 4, 4, 4, 4, 3)

    @Test fun `control characters and odd spaces are cleaned`() = check("play game\u0000", 2, 4, 10, 3)

    // Newer than this Java knows, so it must not be mistaken for junk and dropped.
    @Test fun `an emoji it has never heard of is still a word`() = check("play \uD83E\uDEE6 game", 2, 4, 1, 10, 3)
}
