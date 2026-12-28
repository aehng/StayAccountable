package com.stayaccountable.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SensitiveAppsTest {
    @Test fun `listed password managers banks and wallets are skipped`() {
        for (app in listOf(
            "com.x8bit.bitwarden", "com.lastpass.lpandroid", "com.samsung.android.samsungpass",
            "com.google.android.apps.authenticator2", "com.chase.sig.android", "com.wf.wellsfargomobile", "com.venmo",
            "com.paypal.android.p2pmobile", "com.usbank.mobilebanking", "com.navyfederal.android",
            "com.afcu.mobilebanking",
        )) assertTrue(app, SensitiveApps.skip(app))
    }

    @Test fun `an app cannot earn a skip by having bank or wallet in its name`() {
        assertFalse(SensitiveApps.skip("com.example.photobank"))
        assertFalse(SensitiveApps.skip("com.example.wallet.gallery"))
    }

    @Test fun `an app the partner approved is skipped`() {
        assertFalse(SensitiveApps.skip("com.example.mybank"))
        assertTrue(SensitiveApps.skip("com.example.mybank", approved = setOf("com.example.mybank")))
    }

    @Test fun `browsers and social apps cannot be asked for`() {
        assertFalse(SensitiveApps.mayBeRequested("com.android.chrome"))
        assertFalse(SensitiveApps.mayBeRequested("com.instagram.android"))
        assertTrue(SensitiveApps.mayBeRequested("com.example.mybank"))
    }

    @Test fun `browsers and ordinary apps are read`() {
        for (app in listOf("com.android.chrome", "com.sec.android.app.sbrowser", "com.instagram.android", "com.reddit.frontpage"))
            assertFalse(app, SensitiveApps.skip(app))
    }
}
