package com.stayaccountable.engine

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class MatcherTest {
    private val spec = File(System.getProperty("spec.dir"))
    private val matcher = Matcher(WordList.parse(File(spec, "cases-words.csv").readText()))

    @Test
    fun `every spec case matches exactly the expected words`() {
        val failures = File(spec, "matching-cases.tsv").readLines().filter { it.isNotEmpty() }.mapNotNull { line ->
            val (text, expected) = line.split('\t')
            val want = if (expected == "-") emptySet() else expected.split('|').toSet()
            val got = matcher.match(text).map { it.word }.toSet()
            if (got == want) null else "'$text': expected $want, got $got"
        }
        assertEquals("", failures.joinToString("\n"))
    }

    @Test
    fun `results come most severe first`() {
        assertEquals(listOf("cat", "dog"), matcher.match("dog and cat").map { it.word })
    }

    @Test
    fun `word list skips the header and broken rows`() {
        val words = WordList.parse("word,severity\nCat , 3\nbroken\nbad,x\n,4\n")
        assertEquals(listOf(Word("cat", 3)), words)
    }
}
