package com.stayaccountable.engine

/** How context changes a match. It can only lower one, by one level, and never hides it. */
object Severity {
    fun inContext(severity: Int, label: String?): Int = when {
        label != "harmless" -> severity
        severity >= 8 -> 5
        severity >= 5 -> 3
        else -> severity
    }
}
