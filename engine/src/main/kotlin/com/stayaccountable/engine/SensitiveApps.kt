package com.stayaccountable.engine

/**
 * Apps whose screen is never read: a built-in list of password, banking and payment apps, plus those a
 * partner approved. Matched by package name, so an app cannot earn a skip by calling itself a bank.
 */
object SensitiveApps {
    private val PACKAGES = listOf(
        // Passwords and sign-in codes
        "com.x8bit.bitwarden", "com.lastpass.", "com.onepassword.", "com.agilebits.", "com.dashlane", "proton.android.pass",
        "keepass2android.", "com.samsung.android.samsungpass", "com.google.android.apps.authenticator2", "com.azure.authenticator",
        "com.duosecurity.duomobile",
        // Payments and wallets
        "com.google.android.apps.walletnfcrel", "com.samsung.android.spay", "com.venmo", "com.paypal.", "com.squareup.cash",
        "com.zellepay",
        // Banks and money
        "com.chase.", "com.wf.", "com.infonow.bofa", "com.citi.", "com.usbank.", "com.pnc.", "com.capitalone", "com.usaa.",
        "com.afcu.", "com.ally.", "com.navyfederal.", "com.americanexpress.", "com.discoverfinancial", "com.schwab.", "com.fidelity.",
        "com.vanguard", "com.onedebit.chime", "com.sofi.", "com.robinhood.", "com.coinbase.",
    )

    // Skipping a browser would hide every website, and social apps are what the record is for.
    private val NEVER = listOf(
        "com.instagram.", "com.snapchat.", "com.reddit.", "com.twitter.", "com.facebook.", "com.zhiliaoapp.musically",
        "com.discord", "org.telegram.", "com.whatsapp", "com.tumblr", "com.pinterest", "com.google.android.youtube",
        "com.opera.", "com.duckduckgo.", "com.vivaldi.",
    )

    fun mayBeRequested(packageName: String): Boolean =
        Sites.addressBar(packageName) == null && NEVER.none(packageName::startsWith)

    fun skip(packageName: String, approved: Set<String> = emptySet()): Boolean =
        packageName in approved || PACKAGES.any(packageName::startsWith)
}
