package com.example.stayaccountable.ui

import com.example.stayaccountable.R
import android.content.Context
import android.text.format.DateUtils
import com.example.stayaccountable.data.Event

fun ago(time: Long): CharSequence =
    DateUtils.getRelativeTimeSpanString(time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)

fun severityLabel(severity: Int) = when {
    severity >= 8 -> "High"
    severity >= 5 -> "Medium"
    else -> "Low"
}

fun statusLabel(status: String) = when (status) {
    "monitoring", "ok" -> "Monitoring is on"
    "paused" -> "Paused monitoring"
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
    "checking_in" -> "Checking in again"
    else -> status
}

fun eventTitle(event: Event) = when (event.kind) {
    "detection" -> "${severityLabel(event.severity)} word in ${event.app}"
    else -> statusLabel(event.status)
}

fun Context.allowedState(approved: Boolean?): String = getString(
    when (approved) {
        true -> R.string.allowed_yes
        false -> R.string.allowed_no
        null -> R.string.allowed_waiting
    },
)
