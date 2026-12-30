package com.example.stayaccountable

import com.example.stayaccountable.data.Event
import com.example.stayaccountable.data.Item
import com.example.stayaccountable.ui.rejudge
import com.stayaccountable.engine.Sensitivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RejudgeTest {
    private val alone = Event("detection", "picture", 5, "Chrome", "", 1, context = "picture", score = 0.25, supported = true)

    @Test
    fun aPictureCountsOnlyAtALevelThatTakesItsScore() {
        assertNull(rejudge(alone, Sensitivity.MEDIUM))
        assertNull(rejudge(alone.copy(quiet = true), Sensitivity.LOW))
        assertEquals(5, rejudge(alone.copy(quiet = true), Sensitivity.HIGH)?.severity)
    }

    @Test
    fun wordsStayAndAQuietPictureComesBack() {
        val event = Event(
            "detection", "cat", 9, "Chrome", "", 1,
            items = listOf(Item("cat", 9, 1, ""), Item("picture", 5, 1, "", context = "picture", score = 0.25, quiet = true)),
        )
        assertEquals(9, rejudge(event, Sensitivity.LOW)?.severity)
        val back = rejudge(event, Sensitivity.HIGH)!!
        assertEquals(10, back.severity)
        assertEquals(true, back.picture)
    }

    @Test
    fun aFaintPictureWithNoWordsToBackItUpCountsAtNoLevel() {
        Sensitivity.entries.forEach {
            assertNull(rejudge(alone.copy(supported = false), it))
            assertNull(rejudge(alone.copy(supported = null), it))
        }
        assertEquals(9, rejudge(alone.copy(supported = false, score = 0.95), Sensitivity.LOW)?.severity)
    }
}
