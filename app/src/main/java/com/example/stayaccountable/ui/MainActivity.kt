package com.example.stayaccountable.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.widget.LinearLayout
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import com.example.stayaccountable.R
import com.example.stayaccountable.data.Allowed
import com.example.stayaccountable.data.Device
import com.example.stayaccountable.data.Person
import com.example.stayaccountable.data.Repo
import com.example.stayaccountable.monitor.Health
import com.example.stayaccountable.monitor.Tuning
import com.google.android.gms.tasks.Tasks
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.auth.ktx.auth
import com.google.firebase.firestore.ktx.firestore
import com.google.firebase.ktx.Firebase
import com.stayaccountable.engine.MonitorState
import java.util.concurrent.TimeUnit

/**
 * The three tabs: what needs attention, the people you are a partner for, and your account with this
 * phone's own setup. Your own record is left out on purpose: that is for your partner.
 */
class MainActivity : PartnerScreen() {
    private var tab = Tab.HOME
    // "My phone", opened from Home or Account.
    private var myPhonePage = false
    private var partners: List<Person> = emptyList()
    private var watching: List<PersonData> = emptyList()
    private var requests: List<Allowed> = emptyList()
    private var devices: List<Device> = emptyList()
    private var myPhone = ""
    // What has been typed but not sent, kept across the redraws that live data causes.
    private var typedPhone: String? = null
    private var shown = false

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted && askedByTap) openNotificationSettings()
            else render()
        }

    // Asked unprompted once, a refusal is left alone; after a tap it leads to settings.
    private var askedByTap = false

    private val looked by lazy { Looked(this) }

    private val prefs get() = getSharedPreferences("ui", MODE_PRIVATE)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Repo.uid == null) {
            startActivity(Intent(this, SignInActivity::class.java))
            finish()
            return
        }
        val saved = savedInstanceState?.getString(TAB) ?: intent.getStringExtra(TAB)
        tab = Tab.entries.firstOrNull { it.name == saved } ?: Tab.HOME
        myPhonePage = savedInstanceState?.getBoolean(MY_PHONE) == true
        onBackPressedDispatcher.addCallback(this) {
            when {
                myPhonePage -> show(tab)
                tab != Tab.HOME -> show(Tab.HOME)
                else -> finish()
            }
        }
    }

    private fun show(next: Tab, myPhone: Boolean = false) {
        tab = next
        myPhonePage = myPhone
        render()
        scrollTo(0)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(TAB, tab.name)
        outState.putBoolean(MY_PHONE, myPhonePage)
        super.onSaveInstanceState(outState)
    }

    override fun onStart() {
        super.onStart()
        val uid = Repo.uid ?: return
        shown = true
        listen(
            Repo.watchWatching { people ->
                watching.forEach { it.stop() }
                watching = people.map { PersonData(it, ::render) }
                watching.forEach { it.start() }
                // A partner has nothing else to tell them something happened, so ask without being asked to.
                if (people.isNotEmpty()) offerNotifications()
                render()
            },
        )
        listen(Repo.watchPartners { partners = it; it.forEach(::acceptReturn); render() })
        listen(Repo.watchAllowed(uid) { requests = it; render() })
        listen(Repo.watchDevices(uid) { devices = it; render() })
        listen(Repo.watchProfile(uid) { _, phone -> myPhone = phone; render() })
        render()
    }

    override fun onStop() {
        shown = false
        watching.forEach { it.stop() }
        watching = emptyList()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (Repo.uid == null) return
        Health.report(this)
        Repo.registerPush(this)
        Repo.saveProfile()
        render()
    }

    // A partner who linked as mutual sent a code back. Used once, so stopping later stays stopped.
    private fun acceptReturn(person: Person) {
        val code = person.returnCode ?: return
        val used = getSharedPreferences("returns", MODE_PRIVATE)
        if (used.getBoolean(code, false)) return
        Repo.acceptInvite(code, mutual = false).addOnSuccessListener { used.edit().putBoolean(code, true).apply() }
    }

    private fun render() {
        if (!shown) return
        val column = column()
        if (needsRole()) return column.role()
        bottomBar(Tab.entries, tab) { show(it) }
        if (myPhonePage && !Health.watchOnly(this)) return column.phone()
        when (tab) {
            Tab.HOME -> column.home()
            Tab.PEOPLE -> column.people()
            Tab.ACCOUNT -> column.account()
        }
    }

    private fun needsRole() =
        !prefs.getBoolean("role_${Repo.uid}", false) && !Health.watchOnly(this) && !Health.hasAccess(this) && partners.isEmpty()

    private var pickedOnly = false

    private fun LinearLayout.role() {
        title("How will you use this phone?")
        fun option(chosen: Boolean, name: String, about: String, only: Boolean) {
            val card = card(edge = if (chosen) R.color.primary else null)
            card.text(name, 16f, bold = true, top = 0)
            card.muted(about)
            card.setOnClickListener { pickedOnly = only; render() }
        }
        option(!pickedOnly, "We hold each other accountable", "This phone is monitored, and you can see your partner’s record. One code links you both ways.", false)
        option(pickedOnly, "I’m only their accountability partner", "Nothing on this phone is monitored. No screen access is asked for.", true)
        button("Continue", top = 20) {
            prefs.edit().putBoolean("role_${Repo.uid}", true).apply()
            if (pickedOnly) {
                Health.setWatchOnly(this@MainActivity, true)
                offerNotifications()
            } else myPhonePage = true
            render()
        }
        muted("You can change this later under Account.")
    }

    // Home

    private fun LinearLayout.home() {
        title("Home")
        val watchOnly = Health.watchOnly(this@MainActivity)
        val notificationsOff = !Health.notificationsOn(this@MainActivity)
        if (notificationsOff) {
            warning(
                "Alerts are off on this phone",
                if (watching.isEmpty()) "Notifications are turned off for StayAccountable."
                else "You will not hear about flags or $MISSING until you turn them on.",
                "Turn on alerts",
            ) { askForNotifications() }
        }
        val state = Health.current(this@MainActivity)
        if (!watchOnly && (state == MonitorState.ACCESS_LOST || state == MonitorState.SERVICE_STOPPED)) {
            warning("Monitoring is off on this phone", "Your partner sees this as $MISSING.", "Fix it") { show(tab, myPhone = true) }
        }
        if (watching.isEmpty()) {
            val card = card()
            card.text("You are not watching anyone yet", bold = true, top = 0)
            card.muted("Enter a code from someone to see their record, or invite someone to watch you.")
            card.button("People and sharing") { openPhone(PhoneActivity.PARTNER) }
        } else {
            needsYou()
            heading("New since you last looked")
            val fresh = watching.flatMap { data -> looked.newFlags(data).map { data to it } }.sortedByDescending { it.second.at }
            if (fresh.isEmpty()) muted("All caught up.", top = 8)
            for ((data, event) in fresh.take(30)) {
                val tag = Tag.of(event.severity)
                val where = data.deviceName(event.device)?.let { " on $it" }.orEmpty()
                row("${data.name} · ${flagWhat(event)} in ${inApp(event)}", "${dayName(event.at)} ${clock(event.at)}$where", tag) {
                    openPerson(data, flag = event.id)
                }
                feedback(data, event)
            }
            if (fresh.isNotEmpty()) button("Mark all caught up", Kind.QUIET, 4) { looked.caughtUp(watching); render() }
        }
        if (!watchOnly) {
            heading("Your devices")
            val who = partners.firstOrNull()?.let { personName(it.email) }
            row(
                "This phone: ${if (state == MonitorState.OK) "monitoring on" else "needs attention"}",
                if (who == null) "Nobody can see your record yet" else "$who can see your record",
            ) { show(tab, myPhone = true) }
            if (who != null) button("Ask $who for help", Kind.OUTLINED) { openPhone(PhoneActivity.HELP) }
        }
    }

    /** Calls for help, requests waiting for an answer, and devices that have gone quiet. */
    private fun LinearLayout.needsYou() {
        val day = System.currentTimeMillis() - 86_400_000L
        val entries = mutableListOf<() -> Unit>()
        for (data in watching) {
            for (event in data.record.filter { it.status == "help" && it.at > day && !looked.isOpened(it.id) }) {
                entries += { row("${data.name} asked for help", ago(event.at).toString(), Tag.ASK) { openPerson(data, help = event.id) } }
            }
            if (data.waiting.isNotEmpty()) {
                val what = if (data.waiting.size > 1) "some apps" else "an app or site"
                entries += { row("${data.name} wants to skip $what", "Waiting for your yes or no", Tag.ASK) { openPerson(data, requests = true) } }
            }
            for (gap in data.down) {
                entries += {
                    row("${data.name}: ${data.deviceLabel(gap.device)} is $MISSING", "${statusLabel(gap.status)} at ${clock(gap.start)}", Tag.GAP) { openPerson(data) }
                }
            }
        }
        if (entries.isEmpty()) return
        heading("Needs you")
        entries.forEach { it() }
    }

    private fun openPerson(data: PersonData, flag: String? = null, help: String? = null, requests: Boolean = false) {
        startActivity(
            Intent(this, PersonActivity::class.java)
                .putExtra(PersonActivity.UID, data.uid).putExtra(PersonActivity.EMAIL, data.person.email)
                .putExtra(PersonActivity.FROM, tab.label)
                .putExtra(PersonActivity.FLAG, flag).putExtra(PersonActivity.HELP, help).putExtra(PersonActivity.REQUESTS_PAGE, requests),
        )
    }

    // My phone

    private fun LinearLayout.phone() {
        back(tab.label) { show(tab) }
        title("My phone")
        val state = Health.current(this@MainActivity)
        val partner = partners.firstOrNull()?.let { personName(it.email) }
        val (heading, detail, color) = when (state) {
            MonitorState.OK -> Triple("Monitoring is on", if (partner != null) "Your partner is told if this stops." else "Add a partner so someone is told if this stops.", R.color.primary)
            MonitorState.SERVICE_STOPPED -> Triple("Monitoring has stopped", "Turn screen access off and on again in settings.", R.color.bad)
            MonitorState.NOTIFICATIONS_OFF -> Triple("On, but notifications are off", "Your partner is told if this stops.", R.color.warn)
            else -> Triple("Monitoring is off", "StayAccountable does not have screen access yet.", R.color.bad)
        }
        val card = card()
        card.text(heading, 20f, color, bold = true, top = 0)
        card.muted(detail)
        if (!Health.hasAccess(this@MainActivity)) card.button("Turn on screen access") { askForAccess() }
        if (state == MonitorState.SERVICE_STOPPED) card.button("Turn on screen access") { openAccessSettings() }
        if (!Health.notificationsOn(this@MainActivity)) card.button("Allow notifications", Kind.OUTLINED) { askForNotifications() }
        if (!Health.batteryUnrestricted(this@MainActivity)) card.button("Stop Android putting the app to sleep", Kind.OUTLINED) { askToSkipBatteryLimits() }
        if (partners.isEmpty()) card.button("Add your partner", Kind.OUTLINED) { openPhone(PhoneActivity.PARTNER) }

        if (state == MonitorState.OK) {
            val facts = card()
            fun fact(name: String, value: String) = facts.muted("$name: $value", top = 2)
            fact("Screen access", "On")
            fact("Allowed to stay awake", if (Health.batteryUnrestricted(this@MainActivity)) "Yes" else "No")
            devices.firstOrNull { it.id == Repo.deviceId(this@MainActivity) }?.lastSeen?.takeIf { it > 0 }?.let { fact("Last check-in", ago(it).toString()) }
        }
        val who = partner ?: "your partner"
        row("What $who can see", "And what is never captured") { openPhone(PhoneActivity.SEES) }
        val waiting = requests.count { it.approved == null && !it.withdrawn }
        row("Apps and sites not read", if (waiting > 0) "$waiting waiting for $who" else "Banking and password apps, and more") {
            openPhone(PhoneActivity.SKIP)
        }
        row("Who sees my record", if (partners.isEmpty()) "Nobody yet" else partners.joinToString { personName(it.email) }) { openPhone(PhoneActivity.PARTNER) }
        val log = card()
        log.text("Beta text log", bold = true, top = 0)
        log.muted("Screen text is kept on this phone only, newest 20 MB, password boxes skipped. Erased when you sign out. There is no off switch.")
        if (partners.isNotEmpty()) button("I need help right now", top = 20) { openPhone(PhoneActivity.HELP) }
        button("Make this phone partner only", Kind.OUTLINED, 20) {
            confirm("Stop monitoring this phone?", "You stay your partner’s partner. They are told that you are no longer monitored.", "Stop monitoring") {
                Health.setWatchOnly(this@MainActivity, true)
                show(Tab.HOME)
            }
        }
    }

    private fun openPhone(page: String) = startActivity(Intent(this, PhoneActivity::class.java).putExtra(PhoneActivity.PAGE, page))

    // People

    private fun LinearLayout.people() {
        titleWith("People you watch", "+ Add") { openPhone(PhoneActivity.PARTNER) }
        if (watching.isEmpty()) {
            text("Nobody yet.")
            muted("Ask them to invite you, then enter their 8-character code under + Add.")
        }
        val today = midnight(System.currentTimeMillis())
        for (data in watching) {
            val flags = data.record.filter { it.kind == "detection" && it.at >= today }.groupingBy { Tag.of(it.severity) }.eachCount()
            val counts = listOf(Tag.HIGH, Tag.MEDIUM, Tag.LOW).mapNotNull { tag -> flags[tag]?.let { "$it ${tag.label}" } }.joinToString(", ")
            personRow(data, if (counts.isEmpty()) "Nothing flagged today" else "Today: $counts", looked.newFlags(data).size)
        }
    }

    private fun LinearLayout.personRow(data: PersonData, summary: String, fresh: Int) {
        val row = card(top = 8)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = android.view.Gravity.CENTER_VERTICAL
        val initial = android.widget.TextView(context).apply {
            text = data.name.take(1)
            textSize = 17f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = android.view.Gravity.CENTER
            setTextColor(context.color(R.color.text))
            background = context.box(R.color.selected, 21)
            importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        row.addView(initial, LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(12) })
        val words = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        words.text(data.name, bold = true, top = 0)
        words.text(data.status, 14f, if (data.down.isEmpty()) R.color.text_muted else R.color.bad, bold = data.down.isNotEmpty(), top = 1)
        words.muted(summary, top = 1, size = 13f)
        row.addView(words, LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val end = android.widget.TextView(context).apply {
            if (fresh > 0) {
                text = "$fresh new"
                textSize = 12f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(context.color(R.color.on_primary))
                background = context.box(R.color.primary, 12)
                setPadding(dp(9), dp(3), dp(9), dp(3))
            } else {
                text = "›"
                textSize = 22f
                setTextColor(context.color(R.color.text_muted))
            }
        }
        row.addView(end)
        row.setOnClickListener { openPerson(data) }
    }

    // Account

    private fun LinearLayout.account() {
        val email = Repo.user?.email.orEmpty()
        title("Account")
        muted("Signed in as $email")
        val watchOnly = Health.watchOnly(this@MainActivity)
        row("People and sharing", "Who sees whom", top = 12) { openPhone(PhoneActivity.PARTNER) }
        if (!watchOnly) row("My phone", "Monitoring, setup, what is read") { show(tab, myPhone = true) }
        row("Notifications", if (Health.notificationsOn(this@MainActivity)) "On" else "Off") { openNotificationSettings() }
        val phone = field("Phone number (optional)", InputType.TYPE_CLASS_PHONE)
        phone.setText(typedPhone ?: myPhone)
        phone.addTextChangedListener(onText { typedPhone = it })
        muted("The people you are linked with can call or message you with it.")
        button("Save number", Kind.OUTLINED, 4) {
            Repo.setPhone(typedPhone ?: myPhone)?.addOnSuccessListener { typedPhone = null; toast("Saved.") }?.addOnFailureListener(::failed)
        }
        if (watchOnly) {
            val only = card()
            only.text("Partner only", bold = true, top = 0)
            only.muted("This phone is not monitored.")
            button("Also monitor this phone", Kind.OUTLINED, 20) {
                Health.setWatchOnly(this@MainActivity, false)
                Health.report(this@MainActivity)
                show(tab, myPhone = true)
            }
        }
        button("Sign out", Kind.OUTLINED) {
            confirm("Sign out?", "Monitoring stops on this phone and your partner will be told.", "Sign out") { signOut() }
        }
        button("Delete account", Kind.QUIET, 20) {
            confirm("Delete account?", "This erases your record and account for good. Your partner will be told.", "Delete account") {
                Repo.requestAccountDeletion().addOnSuccessListener { leave() }.addOnFailureListener(::failed)
            }
        }
    }

    // The sign-out notice has to reach the server while we are still signed in. If it cannot
    // (offline), the check-ins stop and the server reports the silence instead.
    private fun signOut() {
        Health.report(this, MonitorState.SIGNED_OUT)
        Repo.forgetPush(this)
        val sent = Firebase.firestore.waitForPendingWrites()
        Thread {
            val delivered = runCatching { Tasks.await(sent, 5, TimeUnit.SECONDS) }.isSuccess
            runOnUiThread {
                if (delivered) {
                    leave()
                } else {
                    Repo.registerPush(this)
                    toast(getString(R.string.failed, "no connection, so your partner cannot be told yet"))
                }
            }
        }.start()
    }

    private fun leave() {
        stopListening()
        watching.forEach { it.stop() }
        shown = false
        getSharedPreferences("monitor", MODE_PRIVATE).edit().clear().apply()
        Tuning.clear(this)
        getSharedPreferences("looked", MODE_PRIVATE).edit().clear().apply()
        Firebase.auth.signOut()
        startActivity(Intent(this, SignInActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
    }

    // Permissions

    private fun askForAccess() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.disclosure_title)
            .setMessage(R.string.disclosure)
            .setPositiveButton(R.string.agree) { _, _ -> openAccessSettings() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun openAccessSettings() = startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))

    private fun openNotificationSettings() =
        startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))

    private fun offerNotifications() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || Health.notificationsOn(this)) return
        if (prefs.getBoolean("asked_notifications", false)) return
        prefs.edit().putBoolean("asked_notifications", true).apply()
        askedByTap = false
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun askForNotifications() {
        askedByTap = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            openNotificationSettings()
        }
    }

    // Allowed here because staying awake is the app's whole job.
    @SuppressLint("BatteryLife")
    private fun askToSkipBatteryLimits() {
        startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
    }

    companion object {
        const val TAB = "tab"
        private const val MY_PHONE = "my_phone"
    }
}
