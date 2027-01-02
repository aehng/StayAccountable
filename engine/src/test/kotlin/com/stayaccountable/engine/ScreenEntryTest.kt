package com.stayaccountable.engine

import org.junit.Assert.assertEquals
import org.junit.Test

/** The worked examples from the scoring options page, option B. */
class ScreenEntryTest {
    private fun ScreenEntry.word(word: String, severity: Int, label: String? = null, count: Int = 1, listed: Int = severity) =
        add(word, severity, listed, count, label?.let { mapOf<String, Any>("context" to it) } ?: emptyMap())

    @Test
    fun `a second and third thing add to the score, within the strongest one's level`() {
        assertEquals(6, ScreenEntry().apply { word("bikini", 2); word("nude", 5) }.severity)
        assertEquals(10, ScreenEntry().apply { word("bikini", 2); word("sex", 8, "likely"); picture(5, 0.5) }.severity)
    }

    @Test
    fun `a lingerie shop is medium however many of its words are listed`() {
        assertEquals(7, ScreenEntry().apply { word("lingerie", 6); word("bra", 5); word("panties", 5); picture(5, 0.5) }.severity)
    }

    @Test
    fun `a medical page repeating a harmless word stays low`() {
        val entry = ScreenEntry().apply { word("sex", 3, "harmless", count = 40, listed = 7) }
        assertEquals(3, entry.severity)
    }

    @Test
    fun `a medium word and a suspicious picture together are high`() {
        val entry = ScreenEntry().apply { word("fetish", 6); picture(5, 0.5) }
        assertEquals(8, entry.severity)
        val parts = listOf(Formula.Part(6, null, word = "fetish"), Formula.Part(5, "picture", word = "picture"))
        assertEquals(8, Formula.score(parts))
        assertEquals("6 + 5÷2 = 8.5, raised to 8 because the words and the picture agree", Formula.arithmetic(parts))
    }

    @Test
    fun `health words, clothes and harmless words do not make a picture high`() {
        assertEquals(7, ScreenEntry().apply { word("vibrator", 6); picture(5, 0.5) }.severity)
        assertEquals(7, ScreenEntry().apply { word("lingerie", 6); picture(5, 0.5) }.severity)
        assertEquals(6, ScreenEntry().apply { word("fetish", 6, "harmless") }.severity)
        assertEquals(6, ScreenEntry().apply { word("fetish", 6); picture(5, 0.5, quiet = true) }.severity)
    }

    @Test
    fun `a sex toy stays high when its context is unclear`() {
        assertEquals(9, Severity.inContext(9, "unclear", "dildo"))
        assertEquals(4, Severity.inContext(9, "harmless", "dildo"))
        assertEquals(7, Severity.inContext(9, "unclear", "porn"))
    }

    @Test
    fun `a swimsuit page is medium`() {
        assertEquals(6, ScreenEntry().apply { word("swimsuit", 2); picture(5, 0.4) }.severity)
    }

    @Test
    fun `an explicit page tops out at ten`() {
        assertEquals(10, ScreenEntry().apply { word("sex", 8, "likely"); picture(9, 0.95) }.severity)
    }

    @Test
    fun `one misread word stays as it was judged`() {
        assertEquals(8, ScreenEntry().apply { word("sex", 8, "likely") }.severity)
    }

    @Test
    fun `items judged harmless add nothing on top of another`() {
        assertEquals(6, ScreenEntry().apply { word("lingerie", 6); word("sex", 5, "harmless"); word("breast", 3, "harmless") }.severity)
    }

    @Test
    fun `low words alone stay low`() {
        assertEquals(4, ScreenEntry().apply { word("a", 4); word("b", 4); word("c", 4); word("d", 4) }.severity)
    }

    @Test
    fun `seeing a word again keeps the most seen at once and adds no points`() {
        val entry = ScreenEntry().apply { word("lingerie", 6, count = 3); seen("lingerie", 2); seen("lingerie", 5) }
        assertEquals(6, entry.severity)
        assertEquals(5, entry.items().single()["count"])
    }

    @Test
    fun `the record leads with the strongest word and lists everything`() {
        val entry = ScreenEntry().apply {
            add("bikini", 2, 2, 2, mapOf("snippet" to "a bikini here", "context" to "unclear"))
            add("lingerie", 6, 6, 1, mapOf("snippet" to "our lingerie range", "context" to "unclear"))
            picture(5, 0.5)
        }
        val fields = entry.fields()
        assertEquals("lingerie", fields["word"])
        assertEquals("our lingerie range", fields["snippet"])
        assertEquals("unclear", fields["context"])
        assertEquals(7, fields["severity"])
        assertEquals(true, fields["picture"])
        assertEquals(listOf("lingerie", "picture", "bikini"), (fields["items"] as List<*>).map { (it as Map<*, *>)["word"] })
    }

    @Test
    fun `a picture alone is recorded as before`() {
        val fields = ScreenEntry().apply { picture(9, 0.95) }.fields()
        assertEquals("picture", fields["word"])
        assertEquals("picture", fields["context"])
        assertEquals(0.95, fields["score"])
        assertEquals(9, fields["severity"])
        assertEquals(null, fields["items"])
    }

    @Test
    fun `a later explicit use outranks a harmless first one`() {
        val entry = ScreenEntry().apply { word("porn", 5, "harmless", count = 3, listed = 10) }
        entry.offer("porn", 10, 10, mapOf("context" to "likely"))
        assertEquals(10, entry.severity)
        assertEquals(3, entry.items().single()["count"])
        entry.offer("porn", 5, 10, mapOf("context" to "harmless"))
        assertEquals(10, entry.severity)
    }

    @Test
    fun `an unclear use of a mild word stops it being set aside as harmless`() {
        val entry = ScreenEntry().apply { word("lingerie", 6); word("kiss", 2, "harmless") }
        entry.offer("kiss", 2, 2, mapOf("context" to "unclear"))
        assertEquals(7, entry.severity)
    }

    @Test
    fun `counting finds every time a word is there`() {
        val matcher = Matcher(listOf(Word("lingerie", 6), Word("bikini", 2)))
        assertEquals(
            mapOf("lingerie" to 3, "bikini" to 1),
            matcher.count("Lingerie, lingerie and l1ngerie. Bikini.").map { it.key.word to it.value }.toMap(),
        )
    }

    @Test
    fun `a later screen with something new keeps its own sketch`() {
        val entry = ScreenEntry().apply {
            sketch = "~first"
            word("lingerie", 6)
            word("bikini", 2)
            screen(7, "~later", listOf("bikini"))
            screen(8, "~nothing", emptyList())
        }
        val fields = entry.fields()
        assertEquals("~first", fields["sketch"])
        assertEquals(listOf(mapOf("at" to 7L, "sketch" to "~later", "words" to listOf("bikini"))), fields["screens"])
    }

    @Test
    fun `an entry of one screen lists no others`() {
        assertEquals(null, ScreenEntry().apply { word("lingerie", 6) }.fields()["screens"])
    }

    private fun entry(vararg items: Pair<String, Int>) = ScreenEntry().apply {
        items.forEach { (word, severity) -> add(word, severity, severity, 1, mapOf("context" to "unclear")) }
    }

    @Test fun `mild words alone are not worth recording`() {
        assert(!entry("romance" to 2).worthRecording)
        assert(!entry("romance" to 2, "kiss" to 2, "flirt" to 2).worthRecording)
        // A medium word the model judged harmless drops to 3.
        assert(!entry("lingerie" to 3).worthRecording)
    }

    @Test fun `anything scoring four or more is recorded`() {
        assert(entry("nude" to 5).worthRecording)
        assert(entry("lingerie" to 3, "nude" to 3).worthRecording)
        assert(entry("romance" to 8).worthRecording)
        assert(!ScreenEntry().worthRecording)
    }

    @Test
    fun aPictureUnderThePartnersLevelIsKeptButAddsNothing() {
        val entry = ScreenEntry()
        entry.add("cat", 9, 9, 1, emptyMap())
        entry.picture(5, 0.25, quiet = true)
        assertEquals(9, entry.severity)
        assertEquals(null, entry.fields()["picture"])
        entry.picture(9, 0.95)
        assertEquals(10, entry.severity)
        assertEquals(true, entry.fields()["picture"])
    }

    @Test
    fun aQuietPictureAloneSaysSo() {
        val entry = ScreenEntry()
        entry.picture(5, 0.25, quiet = true)
        assertEquals(5, entry.severity)
        assertEquals(true, entry.fields()["quiet"])
        assertEquals(0.25, entry.fields()["score"])
    }

    @Test
    fun aFaintUncountedPictureNeverReplacesOneThatCounts() {
        val entry = ScreenEntry()
        entry.picture(5, 0.3, supported = true, nearby = "a line")
        entry.picture(5, 0.8, quiet = true, supported = false)
        assertEquals(0.3, entry.fields()["score"])
        assertEquals(true, entry.fields()["supported"])
        assertEquals("a line", entry.fields()["nearby"])
    }
}
