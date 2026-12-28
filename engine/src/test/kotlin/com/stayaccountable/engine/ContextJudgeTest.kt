package com.stayaccountable.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class ContextJudgeTest {
    // A stand-in model: one axis for how explicit a sentence is, one for how clinical.
    private var calls = 0
    private val judge = ContextJudge(
        embed = { text ->
            calls++
            floatArrayOf(if ("hot" in text) 1f else 0.1f, if ("form" in text) 1f else 0.1f)
        },
        explicit = listOf("hot"),
        innocent = listOf("form"),
    )

    @Test fun `text near the explicit examples is likely`() = assertEquals("likely", judge.judge("hot video").label)

    @Test fun `text near the innocent examples is harmless`() = assertEquals("harmless", judge.judge("intake form").label)

    @Test fun `text near neither is unclear`() = assertEquals("unclear", judge.judge("hello").label)

    @Test fun `examples are embedded only once`() {
        judge.judge("a")
        judge.judge("b")
        assertEquals(4, calls)
    }
}
