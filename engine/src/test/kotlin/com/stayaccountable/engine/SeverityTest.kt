package com.stayaccountable.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class SeverityTest {
    @Test fun `harmless context makes a match low and never removes it`() {
        assertEquals(4, Severity.inContext(9, "harmless"))
        assertEquals(3, Severity.inContext(7, "harmless"))
        assertEquals(2, Severity.inContext(2, "harmless"))
    }

    @Test fun `a kiss in a cartoon or a children's story is not raised`() {
        for (around in listOf("cartoon swans flirt and kiss", "the puppets kiss in the show", "a Disney kiss")) {
            assertEquals(around, 2, Severity.inContext(2, "likely", "kiss", around))
        }
    }

    @Test fun `the same words elsewhere, and other words in a cartoon, are still raised`() {
        for (around in listOf("hot girls kiss and grind", "watch these hotties kiss and strip for you", "step sisters kiss and touch")) {
            assertEquals(around, 8, Severity.inContext(2, "likely", "kiss", around))
        }
        assertEquals(8, Severity.inContext(2, "likely", "bikini", "cartoon bikini"))
        assertEquals(8, Severity.inContext(6, "likely", "lingerie", "animated lingerie"))
    }

    @Test fun `without explicit context nothing is high`() {
        assertEquals(7, Severity.inContext(10, "unclear"))
        assertEquals(5, Severity.inContext(5, "unclear"))
    }

    @Test fun `the list's level stands when the model could not run`() = assertEquals(9, Severity.inContext(9, null))

    @Test fun `a weight the partner chose is not held down`() {
        assertEquals(9, Severity.inContext(9, "unclear", chosen = true))
        assertEquals(5, Severity.inContext(9, "harmless", chosen = true))
    }

    @Test fun `partner weights change, add and remove words`() {
        val base = listOf(Word("kiss", 3), Word("sex", 7), Word("nude", 8))
        val result = WordList.apply(base, mapOf("Kiss" to 0, "sex" to 9, "casino" to 5, " " to 5))
        assertEquals(listOf(Word("sex", 9, chosen = true), Word("nude", 8), Word("casino", 5, chosen = true)), result)
    }

    @Test
    fun explicitContextMakesAMatchHigh() {
        assertEquals(8, Severity.inContext(3, "likely"))
        assertEquals(8, Severity.inContext(6, "likely"))
        assertEquals(10, Severity.inContext(10, "likely"))
    }
}
