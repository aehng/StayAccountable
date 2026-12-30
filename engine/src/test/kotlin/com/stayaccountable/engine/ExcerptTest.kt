package com.stayaccountable.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExcerptTest {
    private val matcher = Matcher(listOf(Word("sex", 6), Word("sex toy", 8), Word("porn", 10)))
    private fun around(text: String, word: String = "sex") = Excerpt.around(matcher, word, text)

    @Test fun `keeps eight words each side of the match`() {
        val text = (1..12).joinToString(" ") { "a$it" } + " sex " + (1..12).joinToString(" ") { "b$it" }
        assertEquals(
            "… " + (5..12).joinToString(" ") { "a$it" } + " sex " + (1..8).joinToString(" ") { "b$it" } + " …",
            around(text),
        )
    }

    @Test fun `short text is kept whole on one line`() = assertEquals("Sex: male female", around("Sex:\n male   female"))

    @Test fun `finds a phrase and a disguised word`() {
        assertEquals("buy a sex toy now", around("buy a sex toy now", "sex toy"))
        assertEquals("watch p0rn here", around("watch p0rn here", "porn"))
    }

    @Test fun `points at the use that counts, not the one in an everyday name`() {
        val judged = Matcher(listOf(Word("cum", 9)))
        val text = "She graduated magna cum laude last May and then " + "x ".repeat(20) + "watch cum now"
        assert("watch cum now" in Excerpt.around(judged, "cum", text)!!)
    }

    @Test fun `returns nothing when the word is not there`() = assertNull(around("nothing to see"))

    @Test fun `removes emails numbers and secrets`() {
        assertEquals(
            "[email] card [number] tel [number] sex code [hidden] key [hidden]",
            around("jo.doe@mail.com card 4111 1111 1111 1111 tel 555-0199 sex code 482913 key Xk9#mQ2vLp8z"),
        )
        assertEquals("sex password: [hidden] ok", around("sex password: hunter2 ok"))
    }

    @Test fun `cuts a web address down to its site`() =
        assertEquals("sex at example.com today", around("sex at https://www.example.com/reset?token=abc123 today"))

    @Test fun `keeps a match that is only inside a web address`() =
        assertEquals("go to porn.example now", around("go to https://porn.example/x now", "porn"))

    @Test fun `is never longer than the limit and keeps the word`() {
        val long = List(8) { "abcdefghijklmnopqrs" }.joinToString(" ")
        val excerpt = around("$long sex $long")!!
        assert(excerpt.length <= 160 && " sex " in excerpt) { excerpt }
    }

    @Test fun `a word that is only in a web address path or a random code is not readable`() {
        val address = "shop.example/item?id=Xq_bj_kLm2abc9&ref=abcdefgh12345"
        val short = Matcher(listOf(Word("bj", 8), Word("porn", 10)))
        assertEquals(setOf("bj"), short.count(address).keys.map { it.word }.toSet())
        assertEquals(emptySet<String>(), Excerpt.readable(short, short.count(address).keys, listOf(address)).map { it.word }.toSet())
    }

    @Test fun `a word on the page or in an address's site name stays readable`() {
        val short = Matcher(listOf(Word("porn", 10)))
        val found = short.count("go to https://porn.example/x").keys
        assertEquals(found.toList(), Excerpt.readable(short, found, listOf("go to https://porn.example/x")))
    }

    @Test fun `a phrase split over two pieces of the screen is kept`() {
        val split = Matcher(listOf(Word("sex toy", 8)))
        val found = split.count("sex\ntoy").keys
        assertEquals(found.toList(), Excerpt.readable(split, found, listOf("sex", "toy")))
    }
}
