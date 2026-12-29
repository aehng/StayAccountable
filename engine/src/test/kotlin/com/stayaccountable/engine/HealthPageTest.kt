package com.stayaccountable.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Made-up text only. A health or anatomy page is held at Medium; the same words elsewhere are not. */
class HealthPageTest {
    private val anatomy = listOf(
        "Anatomy of the penis and testicles - symptoms and treatment",
        "Vulva and vagina anatomy: nerve endings, glands and tissue",
        "Breast health: nipple changes and when a diagnosis is needed",
        "Clitoris - Wikipedia. The anatomy of an organ that has only this purpose: orgasm.",
    )
    private val explicit = listOf(
        "she sucked on her nipples while he stroked his penis",
        "rubbing her clitoris until the orgasm hit",
        "I want your penis in my vagina tonight",
        "her breasts bounced as they had sex on the couch",
        "good for your health, she said, and grabbed his testicles",
    )

    /** A screen on which the context model calls every listed word explicit, as it did on real anatomy pages. */
    private fun screen(text: String, vararg words: Pair<String, Int>): ScreenEntry {
        val entry = ScreenEntry()
        val health = Severity.isHealthPage(text)
        for ((word, listed) in words) {
            val detail = mapOf<String, Any>("context" to "likely") + if (health) mapOf("health" to true) else emptyMap()
            entry.add(word, Severity.inContext(listed, "likely"), listed, 1, detail)
        }
        return entry
    }

    @Test fun `health and anatomy wording is recognised`() = anatomy.forEach { assertTrue(it, Severity.isHealthPage(it)) }

    @Test fun `explicit sentences using the same words are not`() = explicit.forEach { assertFalse(it, Severity.isHealthPage(it)) }

    @Test fun `an anatomy page is Medium, however many words it has`() {
        val entry = screen(anatomy[0], "penis" to 7, "testicles" to 6, "erection" to 7)
        assertEquals(7, entry.severity)
        assertTrue(entry.items().all { it["severity"] == 7 && it["health"] == true })
    }

    @Test fun `a single anatomy word on one is Medium and keeps its listed level`() {
        val fields = screen(anatomy[2], "nipple" to 6).fields()
        assertEquals(7, fields["severity"])
        assertEquals(6, fields["listed"])
        assertEquals(true, fields["health"])
    }

    @Test fun `the same words in explicit text stay High`() = explicit.forEach {
        assertEquals(it, 10, screen(it, "nipples" to 6, "penis" to 7).severity)
    }

    @Test fun `any crude word on the page keeps it High`() {
        val entry = screen(anatomy[0], "penis" to 7, "porn" to 10)
        assertEquals(10, entry.severity)
        assertTrue(entry.items().none { "health" in it })
        assertEquals(10, screen(anatomy[1], "vagina" to 7, "lingerie" to 6).severity)
    }

    @Test fun `a picture on the page keeps it High`() {
        val entry = screen(anatomy[0], "penis" to 7)
        entry.picture(8, 0.9)
        assertEquals(10, entry.severity)
    }

    @Test fun `a mild word does not lift the hold`() {
        val entry = screen(anatomy[1], "vagina" to 7, "vulva" to 7)
        entry.add("sexy", 4, 4, 1, mapOf("context" to "unclear", "health" to true))
        assertEquals(7, entry.severity)
    }

    @Test fun `a word seen again off the health page counts in full`() {
        val entry = screen(anatomy[0], "penis" to 7)
        assertTrue(entry.opensTo("penis", health = false))
        assertFalse(entry.opensTo("penis", health = true))
        entry.offer("penis", 8, 7, mapOf("context" to "likely"))
        assertEquals(8, entry.severity)
    }
}
