package com.stayaccountable.engine

/** Password, banking and payment apps, which are never read. */
object SensitiveApps {
    private val PACKAGES = listOf(
        "com.x8bit.bitwarden", "com.lastpass.", "com.onepassword.", "com.agilebits.", "com.dashlane", "proton.android.pass",
        "com.samsung.android.samsungpass", "com.samsung.android.spay", "com.google.android.apps.authenticator2",
        "com.azure.authenticator", "com.google.android.apps.walletnfcrel", "com.chase.", "com.wf.", "com.infonow.bofa",
        "com.capitalone", "com.usaa.", "com.americanexpress.", "com.discoverfinancial", "com.zellepay", "com.venmo",
        "com.paypal.", "com.squareup.cash",
    )
    private val PACKAGE_WORDS = Regex("bank|wallet|keepass|password|passwd|authenticator")
    private val LABEL_WORDS = Regex("\\bbank\\b|banking|credit union|password|wallet|authenticator")

    fun skip(packageName: String, label: String): Boolean =
        PACKAGES.any(packageName::startsWith) || PACKAGE_WORDS.containsMatchIn(packageName.lowercase()) ||
            LABEL_WORDS.containsMatchIn(label.lowercase())
}
