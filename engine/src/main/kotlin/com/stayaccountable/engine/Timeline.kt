package com.stayaccountable.engine

import java.util.Calendar
import java.util.TimeZone

/** One entry of a record: a flag when [severity] is set, otherwise a status change. */
data class Moment(val id: String, val at: Long, val severity: Int? = null, val status: String = "", val from: Long? = null, val device: String = "")

/** A spell without monitoring. [end] is null while it is still going on. */
data class Break(val id: String, val status: String, val start: Long, val end: Long?, val device: String = "")

/** A place on one day's bar, as fractions of the day. A flag has a [severity] and no width. */
data class Mark(val id: String, val from: Float, val to: Float, val severity: Int?)

data class Day(val start: Long, val marks: List<Mark>)

object Timeline {
    private val BREAKS = setOf(
        "paused", "access_lost", "signed_out", "service_stopped", "notifications_off", "force_stopped",
        "interrupted", "reinstalled", "phone_off", "no_check_in", "watch_only",
    )
    private val BACK = setOf("monitoring", "ok", "checking_in", "removed")

    /** Each device has its own spells: activity on one says nothing about another. */
    fun breaks(moments: List<Moment>): List<Break> =
        moments.groupBy { it.device }.values.flatMap(::deviceBreaks).sortedBy { it.start }

    private fun deviceBreaks(moments: List<Moment>): List<Break> {
        val done = mutableListOf<Break>()
        var open: Break? = null
        fun close(at: Long) {
            open?.let { done += it.copy(end = at) }
            open = null
        }
        for (moment in moments.sortedBy { it.at }) {
            when {
                moment.severity != null -> close(moment.at)
                moment.status == "checking_in" && moment.from != null -> {
                    // The whole quiet spell, so the open entry for it is dropped.
                    if (open?.status == "no_check_in") open = null
                    done += Break(moment.id, moment.status, moment.from, moment.at, moment.device)
                }
                moment.status in BACK -> close(moment.at)
                moment.status !in BREAKS -> {}
                // Reported while it goes on: it has a start but no end yet.
                moment.status == "no_check_in" -> open = Break(moment.id, moment.status, moment.from ?: moment.at, null, moment.device)
                moment.from != null -> done += Break(moment.id, moment.status, moment.from, moment.at, moment.device)
                open == null -> open = Break(moment.id, moment.status, moment.at, null, moment.device)
            }
        }
        open?.let { done += it }
        return done
    }

    fun week(moments: List<Moment>, now: Long, zone: TimeZone): List<Day> {
        val breaks = breaks(moments)
        val calendar = Calendar.getInstance(zone)
        fun midnight(daysBack: Int): Long {
            calendar.timeInMillis = now
            calendar.set(Calendar.HOUR_OF_DAY, 0)
            calendar.set(Calendar.MINUTE, 0)
            calendar.set(Calendar.SECOND, 0)
            calendar.set(Calendar.MILLISECOND, 0)
            calendar.add(Calendar.DAY_OF_MONTH, -daysBack)
            return calendar.timeInMillis
        }
        return (6 downTo 0).map { back ->
            val start = midnight(back)
            val end = midnight(back - 1)
            fun part(time: Long) = (time - start).toFloat() / (end - start)
            val gaps = breaks.mapNotNull {
                val from = maxOf(it.start, start)
                val to = minOf(it.end ?: now, end)
                if (from < to) Mark(it.id, part(from), part(to), null) else null
            }
            val flags = moments.filter { it.severity != null && it.at >= start && it.at < end }
                .map { Mark(it.id, part(it.at), part(it.at), it.severity) }
            Day(start, gaps + flags.sortedBy { it.from })
        }
    }
}
