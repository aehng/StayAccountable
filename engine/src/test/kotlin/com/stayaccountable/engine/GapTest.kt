package com.stayaccountable.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GapTest {
    private val minute = 60_000L

    private fun cause(minutes: Long, rebooted: Boolean = false, updated: Boolean = false, userStopped: Boolean = false) =
        Gap.cause(lastAlive = 1_000, now = 1_000 + minutes * minute, rebooted, updated, userStopped)

    @Test fun `nothing to report before the app was ever alive`() {
        assertNull(Gap.cause(lastAlive = 0, now = 99 * minute, rebooted = false, updated = false, userStopped = true))
    }

    @Test fun `a short restart is not a break`() = assertNull(cause(9))

    @Test fun `a long unexplained stop is an interruption`() = assertEquals("interrupted", cause(10))

    @Test fun `a force stop counts however short`() = assertEquals("force_stopped", cause(1, userStopped = true))

    @Test fun `time with the phone off is named as that`() {
        assertEquals("phone_off", cause(30, rebooted = true, userStopped = true))
        assertNull(cause(2, rebooted = true))
    }

    @Test fun `updating the app is not a break`() = assertNull(cause(30, updated = true, userStopped = true))
}
