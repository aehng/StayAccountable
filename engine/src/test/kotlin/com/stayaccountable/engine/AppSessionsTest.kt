package com.stayaccountable.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppSessionsTest {
    private val sessions = AppSessions()
    private val minute = 60_000L

    @Test fun `a session ends when another app comes to the front`() {
        assertNull(sessions.seen("chrome", 0))
        assertNull(sessions.seen("chrome", minute))
        assertEquals(AppSession("chrome", 0, 2 * minute), sessions.seen("mail", 2 * minute))
    }

    @Test fun `screen off ends the session`() {
        sessions.seen("chrome", 0)
        assertEquals(AppSession("chrome", 0, minute), sessions.stop(minute))
        assertNull(sessions.stop(2 * minute))
    }

    @Test fun `a flicker is not a session`() {
        sessions.seen("chrome", 0)
        assertEquals(AppSession("chrome", 0, minute), sessions.seen("dialog", minute))
        assertNull(sessions.seen("mail", minute + 3_000))
    }

    @Test fun `a long session is written in pieces so the partner sees it while it runs`() {
        sessions.seen("video", 0)
        assertEquals(AppSession("video", 0, 10 * minute), sessions.seen("video", 10 * minute))
        assertEquals(AppSession("video", 10 * minute, 12 * minute), sessions.stop(12 * minute))
    }
}
