package com.stayaccountable.engine

import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val H = 3_600_000L
private const val DAY = 24 * H

class TimelineTest {
    private val now = 10 * DAY + 21 * H
    private fun status(id: String, status: String, at: Long, from: Long? = null) = Moment(id, at, status = status, from = from)

    @Test fun `a break with a start and end is taken as reported`() {
        assertEquals(listOf(Break("a", "force_stopped", 5 * H, 6 * H)), Timeline.breaks(listOf(status("a", "force_stopped", 6 * H, 5 * H))))
    }

    @Test fun `an instant break lasts until monitoring is seen again`() {
        val breaks = Timeline.breaks(listOf(status("a", "access_lost", H), status("b", "monitoring", 3 * H), status("c", "access_lost", 8 * H)))
        assertEquals(listOf(Break("a", "access_lost", H, 3 * H), Break("c", "access_lost", 8 * H, null)), breaks)
    }

    @Test fun `a flag also shows monitoring is back`() {
        val breaks = Timeline.breaks(listOf(status("a", "service_stopped", H), Moment("f", 2 * H, severity = 8)))
        assertEquals(2 * H, breaks.single().end)
    }

    @Test fun `checking in again replaces the open silence with the whole spell`() {
        val breaks = Timeline.breaks(listOf(status("a", "no_check_in", 4 * H, H), status("b", "checking_in", 7 * H, H)))
        assertEquals(listOf(Break("b", "checking_in", H, 7 * H)), breaks)
    }

    @Test fun `a silence with no return is still open`() {
        assertNull(Timeline.breaks(listOf(status("a", "no_check_in", 4 * H, H))).single().end)
    }

    @Test fun `one device being active does not end another's spell`() {
        val breaks = Timeline.breaks(
            listOf(
                Moment("a", H, status = "access_lost", device = "phone"),
                Moment("f", 2 * H, severity = 8, device = "pc"),
                Moment("m", 3 * H, status = "monitoring", device = "pc"),
            ),
        )
        assertEquals(listOf(Break("a", "access_lost", H, null, "phone")), breaks)
    }

    @Test fun `each device can have its own spell at the same time`() {
        val breaks = Timeline.breaks(
            listOf(
                Moment("a", H, status = "access_lost", device = "phone"),
                Moment("b", 2 * H, status = "service_stopped", device = "pc"),
                Moment("m", 3 * H, status = "monitoring", device = "phone"),
            ),
        )
        assertEquals(listOf(Break("a", "access_lost", H, 3 * H, "phone"), Break("b", "service_stopped", 2 * H, null, "pc")), breaks)
    }

    @Test fun `help and requests are not breaks`() {
        assertEquals(emptyList<Break>(), Timeline.breaks(listOf(status("a", "help", H), status("b", "allow_requested", H))))
    }

    @Test fun `the week is seven days, oldest first, with breaks cut at midnight`() {
        val moments = listOf(status("g", "interrupted", 10 * DAY + 2 * H, 9 * DAY + 18 * H), Moment("f", 10 * DAY + 12 * H, severity = 5))
        val week = Timeline.week(moments, now, TimeZone.getTimeZone("UTC"))
        assertEquals(7, week.size)
        assertEquals(4 * DAY, week.first().start)
        assertEquals(listOf(Mark("g", 0.75f, 1f, null)), week[5].marks)
        assertEquals(listOf(Mark("g", 0f, 2f / 24, null), Mark("f", 0.5f, 0.5f, 5)), week[6].marks)
    }

    @Test fun `an open break runs up to now`() {
        val week = Timeline.week(listOf(status("a", "access_lost", 10 * DAY + 12 * H)), now, TimeZone.getTimeZone("UTC"))
        assertEquals(Mark("a", 0.5f, 21f / 24, null), week.last().marks.single())
    }

    @Test fun `time still to come is not drawn as covered`() {
        val week = Timeline.week(listOf(status("m", "interrupted", 5 * DAY, 5 * DAY - H)), now, TimeZone.getTimeZone("UTC"))
        assertEquals(0f to 1f, week[5].from to week[5].to)
        assertEquals(0f to 21f / 24, week.last().from to week.last().to)
    }

    @Test fun `days before monitoring first started are blank`() {
        val week = Timeline.week(listOf(status("m", "monitoring", 9 * DAY + 12 * H)), now, TimeZone.getTimeZone("UTC"))
        assertEquals(week[4].from, week[4].to)
        assertEquals(0.5f to 1f, week[5].from to week[5].to)
        assertEquals(0f to 21f / 24, week[6].from to week[6].to)
    }

    @Test fun `an empty record covers nothing`() {
        val week = Timeline.week(emptyList(), now, TimeZone.getTimeZone("UTC"))
        assertEquals(true, week.all { it.from == it.to })
    }
}
