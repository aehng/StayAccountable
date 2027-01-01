package com.stayaccountable.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FeedbackTest {
    @Test
    fun anAnswerCanBeGivenChangedAndCleared() {
        assertEquals(true, Feedback.press(null, true))
        assertEquals(false, Feedback.press(true, false))
        assertNull(Feedback.press(false, false))
    }
}
