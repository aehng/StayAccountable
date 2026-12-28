package com.stayaccountable.engine

/** Explains a stretch in which the app was not running, noticed when it starts again. */
object Gap {
    private const val SHORT_MS = 10 * 60_000L

    /**
     * The status to record, or null when there is nothing worth recording. [lastAlive] is 0 before
     * the app ever ran; [userStopped] means Android says the user ended it (force stop).
     */
    fun cause(lastAlive: Long, now: Long, rebooted: Boolean, updated: Boolean, userStopped: Boolean): String? {
        val short = now - lastAlive < SHORT_MS
        return when {
            lastAlive == 0L || updated -> null
            rebooted -> "phone_off".takeUnless { short }
            userStopped -> "force_stopped"
            else -> "interrupted".takeUnless { short }
        }
    }
}
