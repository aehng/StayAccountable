package com.example.stayaccountable.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.widget.LinearLayout
import androidx.activity.addCallback
import com.example.stayaccountable.R
import com.example.stayaccountable.data.Allowed
import com.example.stayaccountable.data.Person
import com.example.stayaccountable.data.Repo
import com.example.stayaccountable.monitor.Health
import com.stayaccountable.engine.SensitiveApps
import com.stayaccountable.engine.Sites

/** The pages about this phone: partners, what they see, what is not read, and asking for help. */
class PhoneActivity : PartnerScreen() {
    private var page = PARTNER
    private var start = PARTNER
    private var partners: List<Person> = emptyList()
    private var partnerPhone = ""
    private var watched: List<Person> = emptyList()
    private var requests: List<Allowed> = emptyList()
    private var invite: String? = null
    // What has been typed but not sent, kept across the redraws that live data causes.
    private var typedCode = ""
    private var typed = ""
    private var asking: Triple<String, String, Boolean>? = null
    private var keepMessage = true
    private var sent = false
    private var word = ""
    private var suggested = 0
    private var shown = false

    private val saved get() = getSharedPreferences("ui", MODE_PRIVATE)
    private val suggestions get() = getSharedPreferences("suggested", MODE_PRIVATE)
    private val partnerName get() = partners.firstOrNull()?.let { personName(it.email) } ?: "your partner"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Repo.uid == null) return finish()
        start = intent.getStringExtra(PAGE) ?: PARTNER
        page = savedInstanceState?.getString(PAGE) ?: start
        // Opened from a suggestion: go straight to the reason.
        val target = intent.getStringExtra(SUGGEST_TARGET)
        if (target != null && savedInstanceState == null) {
            start = SKIP
            asking = Triple(target, intent.getStringExtra(SUGGEST_NAME) ?: target, intent.getBooleanExtra(SUGGEST_SITE, false))
            page = REASON
        }
        onBackPressedDispatcher.addCallback(this) { goBack() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        // The steps of asking need what was chosen, so they are not restored on their own.
        outState.putString(PAGE, if (page in listOf(ASK_APP, ASK_SITE, REASON, SENT)) SKIP else page)
        super.onSaveInstanceState(outState)
    }

    override fun onStart() {
        super.onStart()
        val uid = Repo.uid ?: return
        shown = true
        listen(
            Repo.watchPartners { list ->
                partners = list
                list.firstOrNull()?.let { listen(Repo.watchProfile(it.uid) { _, phone -> partnerPhone = phone; if (page == HELP) render() }) }
                render()
            },
        )
        listen(Repo.watchAllowed(uid) { requests = it; if (page != REASON) render() })
        listen(Repo.watchWatching { watched = it; if (page == PARTNER) render() })
        render()
    }

    override fun onStop() {
        shown = false
        super.onStop()
    }

    private fun open(next: String) {
        page = next
        typed = ""
        sent = false
        render()
        scrollTo(0)
    }

    private fun goBack() {
        when (page) {
            start -> finish()
            SUGGEST -> open(SEES)
            ASK_APP, ASK_SITE, REASON, SENT -> open(SKIP)
            else -> finish()
        }
    }

    private fun render() {
        if (!shown) return
        val column = column()
        column.back("Back") { goBack() }
        when (page) {
            SEES -> column.sees()
            SUGGEST -> column.suggestWordPage()
            SKIP -> column.skip()
            ASK_APP -> column.askApp()
            ASK_SITE -> column.askSite()
            REASON -> column.reason()
            SENT -> column.sentPage()
            HELP -> column.help()
            else -> column.partner()
        }
    }

    private fun LinearLayout.input(hint: String, type: Int = InputType.TYPE_CLASS_TEXT, value: String = typed, store: (String) -> Unit = { typed = it }) {
        val field = field(hint, type)
        field.setText(value)
        field.addTextChangedListener(onText(store))
    }

    private fun LinearLayout.partner() {
        title("People and sharing")
        val watchOnly = Health.watchOnly(this@PhoneActivity)
        heading("People I watch")
        if (watched.isEmpty()) muted("Nobody yet.")
        for (person in watched) {
            row(personName(person.email), person.email) {
                startActivity(
                    Intent(this@PhoneActivity, PersonActivity::class.java)
                        .putExtra(PersonActivity.UID, person.uid).putExtra(PersonActivity.EMAIL, person.email)
                        .putExtra(PersonActivity.FROM, "Back"),
                )
            }
        }
        input("Their 8-character code", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS, typedCode) { typedCode = it }
        muted(
            if (watchOnly) "You will see their flags, app use and when monitoring is $MISSING."
            else "This phone is monitored, so this links you both ways: you see their record and they see yours.",
        )
        button("Watch them", Kind.OUTLINED) {
            val entered = typedCode.trim().uppercase()
            if (entered.length != 8) return@button toast("Enter the 8-character code.")
            Repo.acceptInvite(entered, mutual = !watchOnly)
                .addOnSuccessListener { email -> typedCode = ""; toast("You are now ${personName(email)}’s partner."); render() }
                .addOnFailureListener(::failed)
        }
        heading("People who can see my record")
        if (partners.isEmpty()) muted("Nobody.")
        for (person in partners) {
            val card = card()
            card.text(personName(person.email), bold = true, top = 0)
            card.muted(person.email)
            card.button("Remove", Kind.QUIET, 0) {
                confirm("Remove ${personName(person.email)}?", "They are told, and stop seeing your record at once.", "Remove") {
                    Repo.removePartner(person.uid)?.addOnFailureListener(::failed)
                }
            }
        }
        if (watchOnly) {
            muted("This phone is not monitored, so there is nothing here for anyone to see.", top = 8)
            return
        }
        val code = invite
        if (code != null) {
            val card = card()
            card.text(code, 32f, bold = true, top = 0).setTextIsSelectable(true)
            card.muted("Works for 48 hours.")
            card.button("Share") {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, getString(R.string.invite_message, code))
                startActivity(Intent.createChooser(send, null))
            }
        }
        button("Invite someone to watch me") { Repo.createInvite().addOnSuccessListener { invite = it; render() }.addOnFailureListener(::failed) }
    }

    private fun LinearLayout.sees() {
        title("What $partnerName can see")
        row("Flagged words", "The word, how serious, app, time, up to 8 words each side with private text removed, where on the screen it sat, and whether it looks explicit.")
        row(MISSING, "Access off, stopped, signed out, phone off, or no check-in.")
        row("Apps used", "Name, time and how long. Always, including banking.")
        row("Pictures", "Every half minute a picture of the screen is checked on this phone for explicit images and thrown away at once. If one looks explicit, the app and time are recorded.")
        row("Samsung Internet", "It hides its pages from apps, so a picture of the screen is read on this phone and thrown away at once.")
        row("Never", "Saved or sent pictures, photos, password boxes, the screen of banking or password apps, the rest of your screen text (only one short line goes with a flagged picture).")
        muted("This phone shows nothing when a word is recorded, and you do not get a list of your own flags.", top = 16)
        if (partners.isNotEmpty()) button("Suggest a word change to $partnerName", Kind.OUTLINED) { open(SUGGEST) }
    }

    private fun LinearLayout.suggestWordPage() {
        title("Suggest a word change")
        input("Word", value = word) { word = it }
        muted("Suggest:", top = 12)
        choices(listOf("Off", "Low", "Medium", "High"), suggested, 8) { suggested = it; sent = false; render() }
        input("Why? (optional)")
        muted("Nothing changes until $partnerName approves.", top = 12)
        button(if (sent) "Sent to $partnerName" else "Send suggestion") {
            val entry = word.trim().lowercase()
            if (entry.isEmpty() || entry.length > 40 || '/' in entry || ',' in entry) return@button toast("Enter a word or short phrase.")
            Repo.suggestWord(entry, listOf(0, 2, 5, 9)[suggested], typed.trim().take(120))
                ?.addOnSuccessListener { sent = true; render() }?.addOnFailureListener(::failed)
        }
    }

    private val requested get() = requests.filter { it.active }.map { it.target }.toSet()

    private fun LinearLayout.skip() {
        val uid = Repo.uid ?: return
        title("Apps and sites not read")
        muted("Banking and password apps and banking websites are never read. There is no pause. App names and times are still recorded.")
        for ((target, value) in suggestions.all) {
            val entry = value as? String ?: continue
            val (kind, name) = entry.split('|', limit = 2).takeIf { it.size == 2 } ?: continue
            if (requests.any { it.target == target }) continue
            val card = card(R.color.selected)
            card.text("$name looks like a bank", bold = true, top = 0)
            card.muted("Suggested by the app. Skipping it still needs $partnerName’s approval.")
            card.button("Ask $partnerName to skip it") { asking = Triple(target, name, kind == "site"); open(REASON) }
            card.button("Not a bank", Kind.QUIET, 0) { suggestions.edit().putString(target, "no").apply(); render() }
        }
        for (entry in requests.sortedBy { !it.active }) {
            val card = card()
            card.text(entry.name, bold = true, top = 0)
            card.muted(requestState(entry, partnerView = false))
            if (entry.approved == null && !entry.withdrawn) {
                card.button("Withdraw request", Kind.QUIET, 0) { Repo.withdrawRequest(uid, entry.id).addOnFailureListener(::failed) }
            }
            if (entry.approved == true && !entry.ended) {
                card.button("Read it again", Kind.QUIET, 0) { Repo.endAllowed(uid, entry.id).addOnFailureListener(::failed) }
            }
        }
        button("Ask to skip an app") { open(ASK_APP) }
        button("Ask to skip a website", Kind.OUTLINED, 4) { open(ASK_SITE) }
        muted("Websites are recognised in Chrome, Samsung Internet, Firefox, Edge and Brave only.", size = 13f)
    }

    private fun LinearLayout.askApp() {
        title("Pick an app to skip")
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
            .filter { it.first != packageName && it.first !in requested && !SensitiveApps.skip(it.first) && SensitiveApps.mayBeRequested(it.first) }
            .distinctBy { it.first }.sortedBy { it.second.lowercase() }
        for ((target, name) in apps) row(name) { asking = Triple(target, name, false); open(REASON) }
        muted("Browsers and common social apps are not listed. Banking and password apps are already skipped.", top = 16, size = 13f)
    }

    private fun LinearLayout.askSite() {
        title("Pick a website to skip")
        input("Website, such as example.com", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        button("Next") {
            val host = Sites.host(typed)
            when {
                host == null -> toast("Enter a website such as example.com.")
                host in requested || Sites.skip(host) -> toast("That one is already skipped or waiting.")
                else -> { asking = Triple(host, host, true); open(REASON) }
            }
        }
    }

    private fun LinearLayout.reason() {
        val (target, name, site) = asking ?: return run { open(SKIP) }
        title("Why?")
        muted(name)
        input("Reason for $partnerName")
        button("Ask my partner") {
            if (target in requested) return@button toast("That one is already skipped or waiting.")
            Repo.askToSkip(this@PhoneActivity, target, name, typed.trim().take(120), site)?.addOnFailureListener(::failed)
            open(SENT)
        }
    }

    private fun LinearLayout.sentPage() {
        title("Asked $partnerName")
        text("Sent. $partnerName has been notified.")
        muted("Words found there are hidden from $partnerName until they answer, with no time limit. Approved: they are deleted. Declined or withdrawn: $partnerName sees them. App name and time always show.")
        row("Reminders", "$partnerName is reminded the next day, and again 3 days after that.")
        row("A banking app will not open at all?", "A few refuse while screen access is on. Turning access off shows $partnerName you as $MISSING until you turn it back on.")
        button("Done") { open(SKIP) }
    }

    private fun LinearLayout.help() {
        title("You are not on your own")
        muted("Nothing is recorded from opening this.")
        heading("Send $partnerName a notification")
        if (typed.isEmpty() && !sent) typed = saved.getString("help", null) ?: "Rough moment. Can you talk?"
        input("Message")
        button("Save as my message for next time: ${if (keepMessage) "On" else "Off"}", Kind.OUTLINED, 4) { keepMessage = !keepMessage; render() }
        button(if (sent) "Sent to $partnerName" else "Send to $partnerName") {
            val message = typed.trim()
            if (message.isEmpty()) return@button toast("Write a message first.")
            if (keepMessage) saved.edit().putString("help", message).apply()
            Repo.askForHelp(this@PhoneActivity, message)
            sent = true
            render()
        }
        if (partnerPhone.isNotEmpty()) {
            button("Call $partnerName", Kind.OUTLINED) { startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", partnerPhone, null))) }
        }
        muted("Or put the phone in another room for ten minutes.", top = 16)
    }

    companion object {
        const val PAGE = "page"
        const val PARTNER = "partner"
        const val SEES = "sees"
        const val SKIP = "skip"
        const val HELP = "help"
        private const val SUGGEST = "suggest"
        private const val ASK_APP = "askapp"
        private const val ASK_SITE = "asksite"
        private const val REASON = "reason"
        private const val SENT = "sent"
        const val SUGGEST_TARGET = "suggest_target"
        const val SUGGEST_NAME = "suggest_name"
        const val SUGGEST_SITE = "suggest_site"
    }
}
