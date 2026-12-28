package com.stayaccountable.engine

/** How context changes a match. Explicit context makes it high; harmless context lowers it one level. It never hides it. */
object Severity {
    private const val HIGH = 8

    fun inContext(severity: Int, label: String?): Int = when {
        label == "likely" -> maxOf(severity, HIGH)
        label != "harmless" -> severity
        severity >= 8 -> 5
        severity >= 5 -> 3
        else -> severity
    }
}
