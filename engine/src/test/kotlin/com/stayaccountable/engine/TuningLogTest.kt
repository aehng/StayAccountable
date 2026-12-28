package com.stayaccountable.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TuningLogTest {
    @get:Rule val folder = TemporaryFolder()

    private fun log(maxBytes: Long = 1_000_000) = TuningLog(folder.root, maxBytes)
    private fun lines() = folder.root.listFiles().orEmpty().sortedBy { it.name }.flatMap { it.readLines() }

    @Test fun `one line per screen, with text safely escaped`() {
        log().record(5, "app.a", "say \"hi\"\nnow\\", listOf("hi"), nodes = 3, millis = 7)
        assertEquals(
            listOf("""{"at":5,"app":"app.a","nodes":3,"ms":7,"hits":["hi"],"text":"say \"hi\"\nnow\\"}"""),
            lines(),
        )
    }

    @Test fun `an unchanged screen is written once per app`() {
        val log = log()
        log.record(1, "app.a", "same", emptyList(), 1, 1)
        log.record(2, "app.b", "same", emptyList(), 1, 1)
        log.record(3, "app.a", "same", emptyList(), 1, 1)
        assertEquals(2, lines().size)
    }

    @Test fun `the newest screens are kept within the size limit`() {
        val log = log(maxBytes = 2_000)
        for (i in 1..100) log.record(i.toLong(), "app", "screen number $i", emptyList(), 1, 1)
        assertTrue(folder.root.listFiles().orEmpty().sumOf { it.length() } <= 2_000)
        assertTrue(lines().any { "screen number 100\"" in it })
    }

    @Test fun `clearing removes everything`() {
        val log = log()
        log.record(1, "app", "x", emptyList(), 1, 1)
        log.clear()
        assertEquals(emptyList<String>(), lines())
        log.record(2, "app", "x", emptyList(), 1, 1)
        assertEquals(1, lines().size)
    }
}
