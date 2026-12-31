package com.stayaccountable.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class ContextJudgeTest {
    // A stand-in model that answers with the numbers it is given: ordinary, between, explicit.
    private fun judge(vararg said: Float) = ContextJudge { said }.judge("x")

    @Test fun `more explicit than anything else is likely`() = assertEquals("likely", judge(0f, 0f, 3f).label)

    @Test fun `explicit must outweigh the other two together`() = assertEquals("unclear", judge(1f, 1f, 1f).label)

    @Test fun `ordinary is harmless`() = assertEquals("harmless", judge(3f, 0f, 0f).label)

    @Test fun `about the body without being explicit is unclear`() = assertEquals("unclear", judge(0f, 3f, 0f).label)

    @Test fun `ordinary but nearly explicit is unclear`() = assertEquals("unclear", judge(2f, -3f, 1.5f).label)

    @Test fun `the score is the log-odds of explicit`() {
        assertEquals(3f - 0.693f, judge(0f, 0f, 3f).score, 0.001f)
        assertEquals(-100f, judge(100f, -100f, 0f).score, 0.001f)
    }
}
