package com.stayaccountable.engine

import org.junit.Assert.assertEquals
import org.junit.Test

private const val M = 60_000L

class SessionsTest {
    @Test fun `screens under 10 minutes apart are one session`() {
        assertEquals(listOf(listOf(0L, 9 * M), listOf(19 * M, 20 * M)), Sessions.group(listOf(0L, 9 * M, 19 * M, 20 * M)) { it })
        assertEquals(emptyList<List<Long>>(), Sessions.group(emptyList<Long>()) { it })
    }
}
