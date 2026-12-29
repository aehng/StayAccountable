package com.stayaccountable.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class AppTotalsTest {
    @Test
    fun oneTotalPerAppLongestFirst() {
        val uses = listOf(AppSession("Chrome", 100, 110), AppSession("Messages", 110, 150), AppSession("Chrome", 150, 190))
        assertEquals(listOf("Chrome" to 50L, "Messages" to 40L), appTotals(uses, 0))
    }

    @Test
    fun onlyTimeSinceTheStartCounts() {
        val uses = listOf(AppSession("Chrome", 10, 50), AppSession("Maps", 90, 130))
        assertEquals(listOf("Maps" to 30L), appTotals(uses, 100))
    }
}
