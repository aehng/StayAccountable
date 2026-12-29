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
import com.stayaccountable.engine.Sensitivity
import com.stayaccountable.engine.Timeline
import com.stayaccountable.engine.appTotals
import java.util.TimeZone

/** What a partner sees about one person: their week, and the pages that open from it. */
class PersonActivity : PartnerScreen() {
    private lateinit var data: PersonData
    private var page = PERSON
    private var tab = ACTIVITY
    private var flagId = ""
    private var from = "Back"
    // Where the person page was scrolled to, so coming back from an entry keeps the place.
    private var place = 0
    private var openGroup: Int? = null
    private var find = ""
    private var word = ""
    private var choice: Int? = null
    // The level a word had before the last save, to take it back.
    private var saved: Pair<String, Int>? = null
    private val looked by lazy { Looked(this) }
    private var showWord = false
    private var filter = 0
    private var alerts: Map<String, Int> = ALERT_DEFAULTS
    private var preset = "balanced"
    private val rows = mutableMapOf<String, View>()
    private var shown = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uid = intent.getStringExtra(UID)
        if (uid == null || Repo.uid == null) return finish()
        data = PersonData(Person(uid, intent.getStringExtra(EMAIL).orEmpty()), ::render)
        from = intent.getStringExtra(FROM) ?: "Back"
        val flag = intent.getStringExtra(FLAG)
        val help = intent.getStringExtra(HELP)
        page = savedInstanceState?.getString("page") ?: when {
            flag != null -> FLAG_PAGE
            help != null -> HELP_PAGE
            intent.getBooleanExtra(REQUESTS_PAGE, false) -> REQUESTS
            else -> PERSON
        }
        flagId = savedInstanceState?.getString("flag") ?: flag ?: help.orEmpty()
        tab = savedInstanceState?.getInt("tab") ?: ACTIVITY
        word = savedInstanceState?.getString("word").orEmpty()
        onBackPressedDispatcher.addCallback(this) { if (page == PERSON) finish() else open(parent()) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("page", page)
        outState.putString("flag", flagId)
        outState.putInt("tab", tab)
        outState.putString("word", word)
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

    private fun parent() = if (page == WORD) WORDS else PERSON

    private fun open(next: String) {
        if (page == PERSON) place = scrolled
        if (next != WORDS) saved = null
        page = next
        showWord = false
        choice = null
        render()
        scrollTo(if (next == PERSON) place else 0)
    }

    private fun render() {
        if (!shown) return
        val column = column()
        rows.clear()
        when (page) {
            FLAG_PAGE -> column.flag()
            HELP_PAGE -> column.helpAsked()
            MISSED -> column.missingAbout()
            REQUESTS -> column.requests()
            DEVICES -> column.devices()
            WORDS -> column.wordsPage()
            WORD -> column.wordEditor()
            ALERTS -> column.alertPage()
            else -> column.person()
        }
    }

    private fun LinearLayout.backToPerson() = back(data.name) { open(PERSON) }

    private fun LinearLayout.person() {
        back(from) { finish() }
        title(data.name)
        val now = System.currentTimeMillis()
        val seen = data.devices.joinToString("") { " · ${it.name} ${ago(it.lastSeen)}" }
        text(data.status + seen, 14f, if (data.down.isEmpty()) R.color.text_muted else R.color.bad, bold = data.down.isNotEmpty(), top = 2)
        for (gap in data.down) {
            val card = card(R.color.missing_card, edge = R.color.missing_edge)
            card.text("$MISSING for ${duration(now - gap.start)}", 18f, bold = true, top = 0)
            card.muted("${statusLabel(gap.status)} at ${clock(gap.start)}${data.deviceName(gap.device)?.let { " on $it" }.orEmpty()}.")
            card.muted("You could ask: \"I saw it went off. What happened?\"")
        }
        if (data.phone.isNotEmpty()) callButtons()
        if (data.waiting.isNotEmpty()) row("${data.name} asks to skip an app", "Needs your yes or no", Tag.ASK) { open(REQUESTS) }

        choices(listOf("Activity", "App use", "Settings"), tab) { tab = it; render() }
        when (tab) {
            APPS_TAB -> appUse()
            SETTINGS_TAB -> settings()
            else -> {
                val week = card()
                week.add(WeekView(context, Timeline.week(data.moments, now, TimeZone.getDefault()), ::jump), 0)
                week.key()
                week.muted("Tap a $MISSING spell or a dot to jump to it.", size = 12f)
                choices(listOf("Everything", "High", MISSING), filter) { filter = it; render() }
                timeline()
            }
        }
    }

    private fun LinearLayout.callButtons() {
        button("Call ${data.name}", Kind.OUTLINED) { startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", data.phone, null))) }
        button("Message ${data.name}", Kind.OUTLINED, 4) { startActivity(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", data.phone, null))) }
    }

    private fun LinearLayout.appUse() {
        val totals = appTotals(data.usage.map { AppSession(it.app, it.from, it.to) }, midnight(System.currentTimeMillis()))
        if (totals.isEmpty()) muted("Nothing recorded today.", top = 12)
        else {
            val card = card()
            card.text("Today", bold = true, top = 0)
            val longest = totals.first().second.coerceAtLeast(1)
            for ((app, time) in totals) {
                val line = card.add(LinearLayout(context), 10)
                line.addView(label(app, R.color.text), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                line.addView(label(duration(time), R.color.text_muted))
                val meter = card.add(LinearLayout(context).apply { background = box(R.color.mark_low, 3) }, 3)
                val share = (time.toFloat() / longest).coerceIn(0.02f, 1f)
                meter.addView(View(context).apply { background = box(R.color.primary, 3) }, LinearLayout.LayoutParams(0, dp(6), share))
                meter.addView(View(context), LinearLayout.LayoutParams(0, dp(6), 1f - share))
            }
        }
        muted("Recorded whenever monitoring is on. App names only, not websites. Uses under 5 seconds are left out.", top = 16, size = 13f)
    }

    private fun LinearLayout.label(value: CharSequence, color: Int) = android.widget.TextView(context).apply {
        text = value
        textSize = 15f
        setTextColor(context.color(color))
    }

    private fun LinearLayout.settings() {
        val count = data.suggestions.size
        row("Words and weights", if (count > 0) "$count suggestion${if (count == 1) "" else "s"} waiting" else "Change what counts", top = 12) {
            find = ""
            openGroup = null
            open(WORDS)
        }
        val pictures = card()
        pictures.text("Picture checking", bold = true, top = 0)
        for (level in Sensitivity.entries) {
            val (name, about) = when (level) {
                Sensitivity.HIGH -> "Most sensitive" to "Flags most swimwear being worn and much underwear. Wrong more often."
                Sensitivity.MEDIUM -> "Middle" to "Fewer false alarms. Misses some swimwear and revealing pictures."
                Sensitivity.LOW -> "Least sensitive" to "Only what the phone is very sure of. Misses the most."
            }
            val chosen = level == data.pictureSensitivity
            pictures.option(name, about, chosen) { if (!chosen) Repo.setPictureLevel(data.uid, level).addOnFailureListener(::failed) }
        }
        row("Alerts to me", "What notifies you, and when") { open(ALERTS) }
        row("Skipped apps and sites", if (data.waiting.isNotEmpty()) "Waiting for you" else "Apps and sites not read") { open(REQUESTS) }
        row("Devices", data.devices.joinToString { it.name }.ifEmpty { "None yet" }) { open(DEVICES) }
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
        val what = flagWhat(event)
        rows[event.id] = row("${tag.label} $what in ${event.app}", context, tag) { flagId = event.id; open(FLAG_PAGE) }
    }

    private fun LinearLayout.gapRow(gap: Break) {
        val end = gap.end
        val span = if (end == null) "${clock(gap.start)}, still going" else "${clock(gap.start)} to ${if (dayName(end) == dayName(gap.start)) "" else dayName(end) + " "}${clock(end)}"
        rows[gap.id] = row(statusLabel(gap.status), listOfNotNull(span, data.deviceName(gap.device)).joinToString(", "), Tag.GAP) { open(MISSED) }
    }

    private fun LinearLayout.helpRow(event: Event) {
        rows[event.id] = row("${data.name} asked for help", clock(event.at), Tag.ASK) { flagId = event.id; open(HELP_PAGE) }
    }

    private fun LinearLayout.helpAsked() {
        backToPerson()
        val event = data.record.firstOrNull { it.id == flagId } ?: return run { muted("This entry is no longer in the record.") }
        looked.open(event.id)
        title("${data.name} asked for help")
        val card = card()
        card.text(event.message.ifEmpty { "No message." }, 18f, bold = true, top = 0)
        card.muted(whenText(event.at))
        if (data.phone.isNotEmpty()) callButtons()
        else muted("${data.name} has not added a phone number. Reach them the way you usually would.", top = 12)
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
        looked.open(event.id)
        val tag = Tag.of(event.severity)
        if (event.context == "picture") return pictureFlag(event, tag)
        title("${tag.label} ${flagWhat(event)} in ${event.app}")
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

    private fun severityOf(value: String, defaults: Map<String, Int>) = data.words[value] ?: defaults[value] ?: 0

    private fun edit(value: String) {
        word = value
        saved = null
        open(WORD)
    }

    // The list is explicit, so no word shows until the partner searches for it or opens its group.
    private fun LinearLayout.wordsPage() {
        backToPerson()
        title("Words and weights")
        saved?.let { (value, before) ->
            val card = card()
            card.text("Saved", bold = true, top = 0)
            card.button("Undo", Kind.QUIET, 0) {
                saved = null
                Repo.setWord(data.uid, value, before).addOnFailureListener(::failed)
                render()
            }
        }
        data.suggestions.forEachIndexed { i, suggestion ->
            val card = card()
            val count = if (data.suggestions.size > 1) " (${i + 1} of ${data.suggestions.size})" else ""
            card.text("${data.name} suggests a change$count", bold = true, top = 0)
            card.muted("The word stays hidden until you open it.")
            card.button("Review") { edit(suggestion.word) }
        }
        val input = field("Find a word")
        input.setText(find)
        val list = group()
        input.addTextChangedListener(onText { find = it.trim().lowercase(); list.fillWords() })
        list.fillWords()
        button("Add a word", Kind.OUTLINED) {
            ask("Add a word", "Word or short phrase", "", "Add") {
                val value = it.trim().lowercase()
                // A slash or a comma cannot be stored as a word.
                if (value.isEmpty() || value.length > 40 || '/' in value || ',' in value) toast("Enter a word or short phrase.")
                else edit(value)
            }
        }
    }

    private fun LinearLayout.fillWords() {
        removeAllViews()
        val defaults = defaultWords().associate { it.word to it.severity }
        val all = (data.words.keys + defaults.keys).toList()
        if (find.isNotEmpty()) {
            val found = all.filter { find in it }
            for (value in found) wordRow(value, level(severityOf(value, defaults)))
            if (found.isEmpty()) muted("No word matches.", top = 12)
            return
        }
        muted("Words stay hidden until you open a group.", top = 12)
        for (n in 3 downTo 0) {
            val group = all.filter { level(severityOf(it, defaults)) == n }
            if (group.isEmpty()) continue
            val shown = openGroup == n
            row("${LEVELS[n]} · ${group.size} word${if (group.size == 1) "" else "s"}", if (shown) "Tap to hide" else "Tap to show") {
                openGroup = if (shown) null else n
                fillWords()
            }
            if (shown) for (value in group) wordRow(value, n)
        }
    }

    private fun LinearLayout.wordRow(value: String, n: Int) {
        val tag = when (n) {
            3 -> Tag.HIGH
            2 -> Tag.MEDIUM
            1 -> Tag.LOW
            else -> null
        }
        row(value, if (n == 0) "Off" else "", tag, top = 6) { edit(value) }
    }

    /** One word. Nothing changes until it is saved. */
    private fun LinearLayout.wordEditor() {
        back("Words") { open(WORDS) }
        val defaults = defaultWords().associate { it.word to it.severity }
        val suggestion = data.suggestions.firstOrNull { it.word == word }
        val known = word in data.words || word in defaults
        val before = severityOf(word, defaults)
        val now = if (known) level(before) else null
        val chosen = choice ?: suggestion?.let { level(it.severity) } ?: now ?: 2
        title(if (known) "Change a word" else "Add a word")
        val about = card()
        about.text(word, 18f, bold = true, top = 0)
        val facts = listOfNotNull(now?.let { "Now: ${LEVELS[it]}." }, suggestion?.let { "${data.name} suggests: ${LEVELS[level(it.severity)]}." })
        if (facts.isNotEmpty()) about.muted(facts.joinToString(" "))
        suggestion?.reason?.takeIf(String::isNotEmpty)?.let { about.muted("\"$it\"") }
        val options = card()
        for (n in 3 downTo 0) options.option(LEVELS[n], "", n == chosen) { choice = n; render() }
        muted("Nothing changes until you save.")
        fun dismiss() {
            if (suggestion != null) Repo.dismissSuggestion(data.uid, word).addOnFailureListener(::failed)
        }
        button("Save") {
            // The same level keeps the exact weight it had.
            val severity = if (known && chosen == now) before else LEVEL_SEVERITY[chosen]
            val value = word
            Repo.setWord(data.uid, value, severity).addOnSuccessListener { dismiss() }.addOnFailureListener(::failed)
            open(WORDS)
            if (known) saved = value to before
            render()
        }
        if (suggestion != null) button("Keep it as it is", Kind.OUTLINED, 4) { dismiss(); open(WORDS) }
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
        const val FROM = "from"
        const val FLAG = "flag_id"
        const val HELP = "help_id"
        const val REQUESTS_PAGE = "open_requests"
        private const val PERSON = "person"
        private const val ACTIVITY = 0
        private const val APPS_TAB = 1
        private const val SETTINGS_TAB = 2
        private const val FLAG_PAGE = "flag"
        private const val HELP_PAGE = "help"
        private const val MISSED = "missing"
        private const val REQUESTS = "requests"
        private const val DEVICES = "devices"
        private const val WORDS = "words"
        private const val WORD = "word"
        private const val ALERTS = "alerts"
    }
}
