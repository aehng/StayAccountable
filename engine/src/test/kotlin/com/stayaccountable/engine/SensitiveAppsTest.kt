package com.stayaccountable.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SensitiveAppsTest {
    @Test fun `password managers banks and wallets are skipped`() {
        for (app in listOf(
            "com.x8bit.bitwarden", "com.lastpass.lpandroid", "com.onepassword.android", "com.samsung.android.samsungpass",
            "com.google.android.apps.authenticator2", "com.chase.sig.android", "com.wf.wellsfargomobile", "com.venmo",
            "com.paypal.android.p2pmobile", "com.example.mybank",
        )) assertTrue(app, SensitiveApps.skip(app, "App"))
        assertTrue(SensitiveApps.skip("com.acme.app", "Mountain America Credit Union"))
    }

    @Test fun `browsers and ordinary apps are read`() {
        for (app in listOf("com.android.chrome", "com.sec.android.app.sbrowser", "com.instagram.android", "com.reddit.frontpage"))
            assertFalse(app, SensitiveApps.skip(app, "App"))
    }
}
