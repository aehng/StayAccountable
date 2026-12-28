package com.stayaccountable.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class ContextJudgeTest {
    // A stand-in model that answers with the number it is given.
    private val judge = ContextJudge { it.toFloat() }

    private fun label(margin: Float) = judge.judge(margin.toString()).label

    @Test fun `a model that is very sure says likely`() = assertEquals("likely", label(9f))

    @Test fun `a model that leans safe says harmless`() = assertEquals("harmless", label(-0.1f))

    @Test fun `leaning explicit without being very sure is unclear`() {
        assertEquals("unclear", label(0f))
        assertEquals("unclear", label(7f))
    }

    @Test fun `the model's answer is kept as the score`() = assertEquals(3.5f, judge.judge("3.5").score, 0f)
}
