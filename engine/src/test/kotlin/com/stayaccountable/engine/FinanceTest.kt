package com.stayaccountable.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FinanceTest {
    @Test fun `names that sound like money are suggested`() {
        for (name in listOf("Mountain West Bank", "Utah Community Credit Union", "goldenwestfcu.com", "com.example.mobilebanking", "My Wallet"))
            assertTrue(name, Finance.looksLike(name))
    }

    @Test fun `other names are not`() {
        for (name in listOf("Instagram", "example.com", "Riverbank Photos game", "com.android.chrome"))
            assertFalse(name, Finance.looksLike(name))
    }
}
