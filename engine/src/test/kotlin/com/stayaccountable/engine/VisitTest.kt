package com.stayaccountable.engine

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class VisitTest {
    private var made = 0
    private fun next(previous: Visit?, at: Long) = Visit.next(previous, at) { "v${++made}" }

    @Test
    fun `screens less than five minutes apart are one visit`() {
        val first = next(null, 0)
        val second = next(first, Visit.GAP_MS - 1)
        assertEquals("v1", second.id)
        assertEquals("v1", next(second, 2 * Visit.GAP_MS - 2).id)
    }

    @Test
    fun `five minutes apart or a clock set back starts another`() {
        val first = next(null, 1_000_000)
        assertEquals("v2", next(first, 1_000_000 + Visit.GAP_MS).id)
        assertEquals("v3", next(first, 999_999).id)
    }
}

/** The same cases as the web's formula test, and checked against the entry's own scoring. */
class FormulaTest {
    private val cases = File(System.getProperty("spec.dir"), "formula-cases.tsv").readLines().filter { it.isNotEmpty() }.map { line ->
        val (items, words) = line.split('\t')
        items.split(',').map {
            Formula.Part(it.trimEnd('h', 'm').toInt(), if (it.endsWith("h")) "harmless" else null, health = it.endsWith("m"))
        } to words
    }

    @Test
    fun `the arithmetic shown matches every case`() =
        cases.forEach { (parts, words) -> assertEquals(words, Formula.arithmetic(parts)) }

    @Test
    fun `the score shown is the score recorded`() = cases.forEach { (parts, _) ->
        val entry = ScreenEntry()
        parts.forEachIndexed { i, part ->
            val detail = listOfNotNull(part.context?.let { "context" to it }, ("health" to true).takeIf { part.health }).toMap()
            entry.add(if (part.health) listOf("penis", "vagina", "vulva")[i] else "w$i", part.severity, part.severity, 1, detail)
        }
        assertEquals(entry.severity, Formula.score(parts))
    }

    @Test
    fun `every level from one item up`() = (0..10).forEach { assertEquals(it, Formula.score(listOf(Formula.Part(it, null)))) }
}
