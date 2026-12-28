package com.stayaccountable.engine

/** Removes what looks like an address, a number or a secret. A secret written as an ordinary word will get through. */
object Redact {
    fun clean(text: String): String {
        var out = EMAIL.replace(text, "[email]")
        out = WEB.replace(out) { it.groupValues[1] }
        out = BARE_PATH.replace(out) { it.groupValues[1] }
        out = NAMED_PASSWORD.replace(out) { "${it.groupValues[1]} [hidden]" }
        out = NAMED_CODE.replace(out) { "${it.groupValues[1]} [hidden]" }
        out = TOKEN.replace(out) { if (looksSecret(it.value)) "[hidden]" else it.value }
        return NUMBER.replace(out, "[number]")
    }

    private fun looksSecret(token: String): Boolean {
        if (token.length < 8) return false
        val letters = token.any(Char::isLetter)
        val digits = token.any(Char::isDigit)
        val symbols = token.any { !it.isLetterOrDigit() && it !in ".,'’-()[]:;!?\"" }
        return (letters && digits && (symbols || token.length >= 12)) || (token.length >= 24 && letters && '.' !in token)
    }

    private val EMAIL = Regex("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")
    private val WEB = Regex("https?://(?:www\\.)?([^/\\s?#]+)\\S*", RegexOption.IGNORE_CASE)
    private val BARE_PATH = Regex("\\b(?:www\\.)?((?:[a-z0-9-]+\\.)+[a-z]{2,})/\\S*", RegexOption.IGNORE_CASE)
    private val NAMED_PASSWORD = Regex("\\b((?:password|passcode|passwd)\\s*(?:is|:|=))\\s*\\S+", RegexOption.IGNORE_CASE)
    private val NAMED_CODE = Regex("\\b((?:pin|code|otp)(?:\\s*(?:is|:|=))?)\\s*(?=\\S*\\d)\\S+", RegexOption.IGNORE_CASE)
    private val TOKEN = Regex("\\S+")
    private val NUMBER = Regex("\\d(?:[ -]?\\d){3,}")
}
