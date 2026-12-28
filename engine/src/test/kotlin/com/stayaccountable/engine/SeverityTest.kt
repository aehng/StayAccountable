package com.stayaccountable.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class SeverityTest {
    @Test fun `harmless context lowers a match one level and never removes it`() {
        assertEquals(5, Severity.inContext(9, "harmless"))
        assertEquals(3, Severity.inContext(7, "harmless"))
        assertEquals(2, Severity.inContext(2, "harmless"))
    }

    @Test fun `any other label leaves it alone`() {
        for (label in listOf("likely", "unclear", null)) assertEquals(9, Severity.inContext(9, label))
    }

    @Test fun `partner weights change, add and remove words`() {
        val base = listOf(Word("kiss", 3), Word("sex", 7), Word("nude", 8))
        val result = WordList.apply(base, mapOf("Kiss" to 0, "sex" to 9, "casino" to 5, " " to 5))
        assertEquals(listOf(Word("sex", 9), Word("nude", 8), Word("casino", 5)), result)
    }
}
