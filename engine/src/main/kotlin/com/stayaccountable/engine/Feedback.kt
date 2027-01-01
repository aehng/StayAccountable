package com.stayaccountable.engine

/** A partner's right or wrong on a flag. Kept the same as backend/web/feedback.js. */
object Feedback {
    /** The answer after pressing Right (true) or Wrong (false). Pressing the chosen one clears it. */
    fun press(current: Boolean?, right: Boolean): Boolean? = right.takeIf { it != current }
}
