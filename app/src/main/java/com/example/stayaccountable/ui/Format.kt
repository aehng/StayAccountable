package com.example.stayaccountable.ui

import android.text.format.DateUtils
import com.example.stayaccountable.data.Allowed
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.text.SimpleDateFormat

// A server time can sit a moment ahead of this clock, which would otherwise read "in 0 minutes".
fun ago(time: Long): CharSequence {
    val now = System.currentTimeMillis()
    if (now - time < DateUtils.MINUTE_IN_MILLIS) return "just now"
    return DateUtils.getRelativeTimeSpanString(time, now, DateUtils.MINUTE_IN_MILLIS)
}

fun clock(time: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(time))

fun midnight(time: Long) = Calendar.getInstance().apply {
    timeInMillis = time
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

/** "Today", "Yesterday", a weekday within the week, otherwise the date. */
fun dayName(time: Long): String {
    val days = Math.round((midnight(System.currentTimeMillis()) - midnight(time)) / 86_400_000.0)
    return when {
        days <= 0L -> "Today"
        days == 1L -> "Yesterday"
        days < 7L -> SimpleDateFormat("EEEE", Locale.getDefault()).format(Date(time))
        else -> DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(time))
    }
}

fun whenText(time: Long) = "${dayName(time)} at ${clock(time)}"

fun duration(millis: Long): String {
    val minutes = (millis / 60_000).coerceAtLeast(1)
    return when {
        minutes < 60 -> "$minutes min"
        minutes < 48 * 60 -> "${minutes / 60} h ${minutes % 60} min"
        else -> "${minutes / (24 * 60)} days"
    }
}

/** A name to show for someone: their Google name, or the start of their email. */
fun personName(email: String, name: String = "") =
    name.takeIf { it.isNotBlank() && '@' !in it } ?: email.substringBefore('@').replaceFirstChar(Char::uppercase)

fun statusLabel(status: String) = when (status) {
    "monitoring", "ok" -> "Monitoring is on"
    "paused" -> "Monitoring was paused"
    "access_lost" -> "Screen access was turned off"
    "service_stopped" -> "Monitoring service stopped"
    "notifications_off" -> "Notifications were turned off"
    "signed_out" -> "Signed out"
    "shut_down" -> "Off or asleep"
    "force_stopped" -> "App was force-stopped"
    "interrupted" -> "Monitoring was interrupted"
    "phone_off" -> "Phone was off"
    "reinstalled" -> "App was reinstalled"
    "no_check_in" -> "Stopped checking in"
    "checking_in" -> "Stopped checking in, then came back"
    "watch_only" -> "Monitoring was turned off"
    "help" -> "Asked for help"
    else -> status
}

fun requestState(entry: Allowed, partnerView: Boolean): String = when {
    entry.withdrawn -> "Withdrawn: screen is read. Held words are in the record."
    entry.approved == null && partnerView -> "Waiting for you. Anything found there is held back until you answer."
    entry.approved == null -> "Waiting, as long as it takes. Words found there are held back."
    entry.approved == false -> "Declined: screen is read. Held words are in the record."
    entry.ended -> "Approval ended: screen is read."
    else -> "Approved: screen not read. Held words deleted."
}

/** Keeps what is typed, so a redraw can put it back. */
fun onText(changed: (String) -> Unit) = object : android.text.TextWatcher {
    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
    override fun afterTextChanged(s: android.text.Editable?) = changed(s.toString())
}
