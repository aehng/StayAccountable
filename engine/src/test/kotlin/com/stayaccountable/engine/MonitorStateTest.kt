package com.stayaccountable.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MonitorStateTest {
    private fun state(access: Boolean = true, running: Boolean = true, paused: Boolean = false, notifications: Boolean = true) =
        MonitorState.of(access, running, paused, notifications)

    @Test
    fun `the most serious problem wins`() {
        assertEquals(MonitorState.OK, state())
        assertEquals(MonitorState.ACCESS_LOST, state(access = false, paused = true))
        assertEquals(MonitorState.SERVICE_STOPPED, state(running = false, paused = true))
        assertEquals(MonitorState.PAUSED, state(paused = true, notifications = false))
        assertEquals(MonitorState.NOTIFICATIONS_OFF, state(notifications = false))
    }

    @Test
    fun `only changes are reported, and recovery reads as monitoring`() {
        assertNull(MonitorState.OK.changeFrom(MonitorState.OK))
        assertEquals("paused", MonitorState.PAUSED.changeFrom(MonitorState.OK))
        assertEquals("monitoring", MonitorState.OK.changeFrom(MonitorState.PAUSED))
    }

    @Test
    fun `a device never set up does not report that it is missing access`() {
        assertNull(MonitorState.ACCESS_LOST.changeFrom(null))
        assertEquals("monitoring", MonitorState.OK.changeFrom(null))
    }
}
