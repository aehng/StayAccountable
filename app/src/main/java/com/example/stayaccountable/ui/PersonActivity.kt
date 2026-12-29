package com.example.stayaccountable.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import androidx.activity.addCallback
import com.example.stayaccountable.R
import com.example.stayaccountable.data.ALERT_DEFAULTS
import com.example.stayaccountable.data.Event
import com.example.stayaccountable.data.Item
import com.example.stayaccountable.data.Person
import com.example.stayaccountable.data.Repo
import com.stayaccountable.engine.AppSession
import com.stayaccountable.engine.Break
import com.stayaccountable.engine.Formula
import com.stayaccountable.engine.Timeline
import com.stayaccountable.engine.appTotals
import java.util.TimeZone

/** What a partner sees about one person: their week, and the pages that open from it. */
class PersonActivity : PartnerScreen() {
    private lateinit var data: PersonData
    private var page = PERSON
    private var flagId = ""
    private var showWord = false
    private var filter = 0
    private var wordFilter = ""
    private var alerts: Map<String, Int> = ALERT_DEFAULTS
    private var preset = "balanced"
    private val rows = mutableMapOf<String, View>()
    private var shown = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uid = intent.getStringExtra(UID)
        if (uid == null || Repo.uid == null) return finish()
        data = PersonData(Person(uid, intent.getStringExtra(EMAIL).orEmpty()), ::render)
        page = savedInstanceState?.getString("page") ?: PERSON
        flagId = savedInstanceState?.getString("flag").orEmpty()
        onBackPressedDispatcher.addCallback(this) { if (page == PERSON) finish() else open(PERSON) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("page", page)
        outState.putString("flag", flagId)
        super.onSaveInstanceState(outState)
    }

    override fun onStart() {
        super.onStart()
        if (Repo.uid == null || !::data.isInitialized) return
        shown = true
        Repo.markSeen(this, data.uid)
        data.start()
        listen(Repo.watchMyAlerts(data.uid) { name, chosen -> preset = name; alerts = chosen; render() })
        render()
    }

    override fun onStop() {
        shown = false
        if (::data.isInitialized) data.stop()
        super.onStop()
    }

    private fun open(next: String) {
        page = next
        showWord = false
        render()
        scrollTo(0)
    }

    private fun render() {
        if (!shown) return
        val column = column()
        rows.clear()
        when (page) {
            FLAG -> column.flag()
            MISSED -> column.missingAbout()
            REQUESTS -> column.requests()
            APPS -> column.apps()
            DEVICES -> column.devices()
            WORDS -> column.wordPage()
            ALERTS -> column.alertPage()
            else -> column.person()
        }
    }

    private fun LinearLayout.backToPerson() = back(data.name) { open(PERSON) }

    private fun LinearLayout.person() {
        back("People")
        title(data.name)
        val now = System.currentTimeMillis()
        data.missingNow?.let { gap ->
            val card = card(R.color.missing_card, edge = R.color.missing_edge)
            card.text("Not covered for ${duration(now - gap.start)}", 18f, bold = true, top = 0)
            card.muted("${statusLabel(gap.status)} at ${clock(gap.start)}${data.deviceName(gap.device)?.let { " on $it" }.orEmpty()}.")
            card.muted("You could ask: \"I saw it went off. What happened?\"")
        }
        if (data.phone.isNotEmpty()) {
            button("Call ${data.name}", Kind.OUTLINED) { startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", data.phone, null))) }
            button("Message ${data.name}", Kind.OUTLINED, 4) { startActivity(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", data.phone, null))) }
        }
        if (data.waiting.isNotEmpty()) row("${data.name} asks to skip an app", "Needs your yes or no", Tag.ASK) { open(REQUESTS) }

        heading("Last 7 days")
        val week = card()
        week.add(WeekView(context, Timeline.week(data.moments, now, TimeZone.getDefault()), ::jump), 0)
        week.key()
        week.muted("Tap a $MISSING spell or a dot to jump to it.", size = 12f)

        choices(listOf("Everything", "Serious", MISSING), filter) { filter = it; render() }
        timeline()

        row("App use", "Every app, with how long") { open(APPS) }
        row("Devices", data.devices.joinToString { it.name }.ifEmpty { "None yet" }) { open(DEVICES) }
        row("Skip requests", "Apps and sites not read") { open(REQUESTS) }
        row("Words and weights", "Change what counts") { open(WORDS) }
        row("Alerts to me", "What notifies you, and when") { open(ALERTS) }
        row("What the $MISSING spells mean", "And when you are alerted") { open(MISSED) }
        button("Stop being ${data.name}’s partner", Kind.QUIET, 16) {
            confirm("Stop being ${data.name}’s partner?", "You will no longer see ${data.name}’s record or get alerts.", "Remove") {
                data.stop()
                Repo.stopWatching(data.uid)?.addOnSuccessListener { finish() }?.addOnFailureListener(::failed)
            }
        }
    }

    private fun LinearLayout.key() {
        val row = add(LinearLayout(context), 4)
        fun entry(label: String, swatch: android.graphics.drawable.Drawable) {
            val item = android.widget.TextView(context).apply {
                text = label
                textSize = 11f
                setTextColor(context.color(R.color.text_muted))
                swatch.setBounds(0, 0, dp(if (label == MISSING) 14 else 8), dp(8))
                setCompoundDrawables(swatch, null, null, null)
                compoundDrawablePadding = dp(3)
            }
            row.addView(item, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        entry("Covered", box(R.color.covered, 4))
        entry(MISSING, box(R.color.missing_fill, 2, R.color.missing_edge, 1))
        entry("High", box(R.color.mark_high, 4))
        entry("Medium", box(R.color.mark_medium, 4))
        entry("Low", box(R.color.mark_low, 4, R.color.text_muted))
    }

    private fun LinearLayout.timeline() {
        val record = data.record
        val flags = record.filter { it.kind == "detection" && (filter == 0 || (filter == 1 && it.severity >= 8)) }
        val gaps = if (filter == 1) emptyList() else data.breaks
        val help = if (filter == 0) record.filter { it.status == "help" } else emptyList()
        val entries: List<Pair<Long, () -> Unit>> =
            flags.map { it.at to { flagRow(it) } } + gaps.map { it.start to { gapRow(it) } } + help.map { it.at to { helpRow(it) } }
        if (entries.isEmpty()) {
            muted(if (record.isEmpty()) "Nothing recorded yet." else "Nothing of this kind.", top = 12)
            return
        }
        var day = ""
        for ((at, draw) in entries.sortedByDescending { it.first }.take(60)) {
            val name = dayName(at)
            if (name != day) heading(name, 14).also { day = name }
            draw()
        }
    }

    private fun LinearLayout.flagRow(event: Event) {
        val tag = Tag.of(event.severity)
        val context = listOfNotNull(
            clock(event.at),
            data.deviceName(event.device),
            when (event.context) {
                "likely" -> "context looks explicit"
                "harmless" -> "looks harmless"
                "unclear" -> "context is unclear"
                else -> null
            },
            "marked fine".takeIf { event.fine },
        ).joinToString(", ")
        val what = what(event)
        rows[event.id] = row("${tag.label} $what in ${event.app}", context, tag) { flagId = event.id; open(FLAG) }
    }

    private fun what(event: Event) = when {
        event.context == "picture" -> "picture"
        event.picture -> "words and picture"
        event.items.size > 1 -> "words"
        else -> "word"
    }

    private fun LinearLayout.gapRow(gap: Break) {
        val end = gap.end
        val span = if (end == null) "${clock(gap.start)}, still going" else "${clock(gap.start)} to ${if (dayName(end) == dayName(gap.start)) "" else dayName(end) + " "}${clock(end)}"
        rows[gap.id] = row(statusLabel(gap.status), listOfNotNull(span, data.deviceName(gap.device)).joinToString(", "), Tag.GAP) { open(MISSED) }
    }

    private fun LinearLayout.helpRow(event: Event) {
        rows[event.id] = row("${data.name} asked for help", clock(event.at), Tag.ASK)
    }

    private fun jump(id: String) {
        filter = 0
        render()
        val view = rows[id] ?: return
        view.background = box(R.color.card, 16, R.color.covered, 3)
        view.post { scrollTo(view.top - dp(120)) }
    }

    private fun LinearLayout.flag() {
        backToPerson()
        val event = data.record.firstOrNull { it.id == flagId } ?: return run { muted("This entry is no longer in the record.") }
        val tag = Tag.of(event.severity)
        if (event.context == "picture") return pictureFlag(event, tag)
        title("${tag.label} ${what(event)} in ${event.app}")
        muted("${whenText(event.at)}${data.deviceName(event.device)?.let { " on $it" }.orEmpty()}. A word on screen does not show intent.")
        val guess = card()
        guess.text(
            when (event.context) {
                "likely" -> "Context looks explicit"
                "harmless" -> "Context may be harmless"
                "unclear" -> "Context is unclear"
                else -> "Context was not judged"
            },
            bold = true,
            top = 0,
        )
        guess.muted(
            if (event.listed != null && Tag.of(event.listed) != tag) "Counted as ${tag.label}, not ${Tag.of(event.listed).label}. It still shows here."
            else "The phone’s own guess. It never hides a match, but it can count it higher or lower.",
        )
        if (showWord) {
            val shownWord = card()
            if (event.items.isEmpty()) {
                shownWord.text(event.word, 18f, bold = true, top = 0)
                if (event.snippet.isNotEmpty()) shownWord.text(event.snippet)
            }
            for ((index, item) in event.items.withIndex()) {
                val times = if (item.count > 1 && item.word != "picture") " ×${item.count}" else ""
                shownWord.text("${item.word}$times · ${Tag.of(item.severity).label}", 18f, bold = true, top = if (index == 0) 0 else 12)
                if (item.snippet.isNotEmpty()) shownWord.text(item.snippet)
            }
            if (event.where.isNotEmpty()) shownWord.muted("On screen: ${event.where}")
            // A computer records no snippet, so the word itself marks the place.
            val spots = if (event.items.isEmpty()) listOf(event.spot to event.snippet.ifEmpty { event.word })
                else event.items.map { it.spot to it.snippet.ifEmpty { it.word } }
            sketchCard(event.sketch, spots)
        } else {
            button(if (event.items.size > 1) "Tap to show what was found" else "Tap to show the word", Kind.OUTLINED) { showWord = true; render() }
        }
        formulaCards(event, showWord)
        if (event.fine) muted("Marked as fine. It stays in the record.", top = 12)
        else button("This was fine", Kind.OUTLINED) { Repo.markFine(data.uid, event).addOnFailureListener(::failed) }
        muted("At most 8 words each side. Numbers, email addresses and password-like text show as [number], [email] or [hidden]. Pictures of the screen are only checked on the device, never stored or sent.", top = 16, size = 13f)
    }

    private fun LinearLayout.pictureFlag(event: Event, tag: Tag) {
        title("${tag.label} picture in ${event.app}")
        muted("${whenText(event.at)}${data.deviceName(event.device)?.let { " on $it" }.orEmpty()}. The phone judged what was on screen to be revealing or explicit. Swimwear and underwear, such as in a shop, can set this off.")
        card().text("No picture was saved or sent. ${if (event.sketch.isEmpty()) "There is nothing to show beyond the app and the time." else "The sketch below shows only where things sat."}", top = 0)
        formulaCards(event, false)
        sketchCard(event.sketch, emptyList())
        if (event.fine) muted("Marked as fine. It stays in the record.", top = 12)
        else button("This was fine", Kind.OUTLINED) { Repo.markFine(data.uid, event).addOnFailureListener(::failed) }
    }

    /**
     * What made up the score and, when the server noted it, why I was or was not alerted. Words are
     * named only once [shown].
     */
    private fun LinearLayout.formulaCards(event: Event, shown: Boolean) {
        val recorded = event.items.ifEmpty {
            listOf(Item(event.word, event.severity, 1, "", context = event.context.ifEmpty { null }, listed = event.listed, health = event.health))
        }
        val parts = recorded.map { Formula.Part(it.severity, it.context, it.health) to it }
        val left = parts.toMutableList()
        val made = card()
        made.text("What made up the score: ${event.severity} of 10", bold = true, top = 0)
        for ((part, role) in Formula.roles(parts.map { it.first })) {
            val item = left.removeAt(left.indexOfFirst { it.first == part }).second
            val name = if (part.context == "picture") "A picture" else if (shown) "“${item.word}”" else "A listed word"
            val listed = item.listed?.takeIf { it != item.severity }?.let { ", listed as $it" }.orEmpty()
            made.text("$name: ${part.severity}, $role.", top = 8)
            made.muted("${Formula.context(part.context)}$listed.", top = 1, size = 13f)
        }
        made.muted(Formula.arithmetic(parts.map { it.first }), top = 8)
        made.muted("High is 8 or more, Medium 5 to 7, Low under 5.")
        val told = event.told ?: return
        val why = card()
        why.text(if (told.what == "now") "Why you were alerted" else "Why you were not alerted", bold = true, top = 0)
        why.muted(Formula.why(told.what, told.preset, told.why))
    }

    private fun LinearLayout.sketchCard(sketch: String, spots: List<Pair<String, String>>) {
        if (sketch.isEmpty()) return
        val card = card()
        card.muted("The screen at the first find. Lines are text, hills are pictures, round blocks are buttons. None of what they held is kept.", top = 0)
        card.addView(SketchView(context, sketch, spots))
        (card.getChildAt(card.childCount - 1).layoutParams as LinearLayout.LayoutParams).gravity = Gravity.CENTER_HORIZONTAL
    }

    private fun LinearLayout.missingAbout() {
        backToPerson()
        title(MISSING)
        muted("What the app can know, with the words it uses.")
        row("Screen access was turned off", "Reported at once. You get an alert.")
        row("Monitoring service stopped, notifications turned off, or signed out", "Reported at once. You get an alert.")
        row("Stopped checking in, then Checking in again", "Alert after 3 hours of silence. Uninstalling, deep sleep, no signal or a flat battery all look like this.")
        row("App was force-stopped, reinstalled, or monitoring interrupted", "Known only when the app runs again, with start and end. You get an alert then.")
        row("Phone was off, or Off or asleep", "Listed, no alert.")
    }

    private fun LinearLayout.requests() {
        backToPerson()
        title("Not read for ${data.name}")
        if (data.allowed.isEmpty()) muted("No requests.")
        for (entry in data.allowed.sortedBy { it.approved != null || it.withdrawn }) requestCard(data, entry)
        muted("Approve: words are not read there, and anything held back is deleted. Decline: you see what was held back. You always see that it was open and for how long.", top = 16, size = 13f)
    }

    private fun LinearLayout.apps() {
        backToPerson()
        title("App use")
        val totals = appTotals(data.usage.map { AppSession(it.app, it.from, it.to) }, midnight(System.currentTimeMillis()))
        if (totals.isEmpty()) muted("Nothing recorded today.")
        else heading("Today", 14)
        for ((app, time) in totals) row(app, duration(time))
        muted("Recorded whenever monitoring is on. App names only, not websites. Uses under 5 seconds are left out.", top = 16, size = 13f)
    }

    private fun LinearLayout.devices() {
        backToPerson()
        title("Devices")
        if (data.devices.isEmpty()) muted("No device has checked in.")
        for (device in data.devices) {
            row(device.name, "${statusLabel(device.state)} · checked in ${ago(device.lastSeen)}")
            button("Remove ${device.name}", Kind.QUIET, 4) {
                confirm(
                    "Remove ${device.name}?",
                    "Do this only if it was wiped or replaced. It comes back if it checks in again.",
                    "Remove",
                ) { Repo.removeDevice(data.uid, device.id).addOnFailureListener(::failed) }
            }
        }
        if (data.devices.isNotEmpty()) {
            muted("Only a partner can remove a device, and it comes back if it checks in again.", top = 16, size = 13f)
        }
    }

    private fun LinearLayout.wordPage() {
        backToPerson()
        title("Words and weights")
        words(data, wordFilter) { wordFilter = it; render() }
    }

    private fun LinearLayout.alertPage() {
        backToPerson()
        title("Alerts to you")
        val flags = card()
        flags.text("Flags", bold = true, top = 0)
        flags.choices(Formula.PRESETS.map { it.second }, Formula.PRESETS.indexOfFirst { it.first == preset }, 8) {
            Repo.setPreset(data.uid, Formula.PRESETS[it].first).addOnFailureListener(::failed)
        }
        flags.text(Formula.rule(preset), top = 10)
        if (preset != "off") flags.muted(Formula.VISITS)
        val breaks = card()
        breaks.text("Any $MISSING spell", bold = true, top = 0)
        breaks.choices(listOf("Right away", "Daily summary", "Never"), alerts["breaks"] ?: 0, 8) {
            Repo.setAlerts(data.uid, alerts + ("breaks" to it)).addOnFailureListener(::failed)
        }
        muted("Skip requests and calls for help always notify you.", top = 16)
    }

    companion object {
        const val UID = "uid"
        const val EMAIL = "email"
        private const val PERSON = "person"
        private const val FLAG = "flag"
        private const val MISSED = "missing"
        private const val REQUESTS = "requests"
        private const val APPS = "apps"
        private const val DEVICES = "devices"
        private const val WORDS = "words"
        private const val ALERTS = "alerts"
    }
}
