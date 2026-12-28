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
 * The four tabs: this phone, the people you are a partner for, their word lists and your account.
 * Your own record is left out on purpose: that is for your partner.
 */
class MainActivity : PartnerScreen() {
    private var tab = Tab.PHONE
    private var partners: List<Person> = emptyList()
    private var watching: List<PersonData> = emptyList()
    private var requests: List<Allowed> = emptyList()
    private var devices: List<Device> = emptyList()
    private var myPhone = ""
    private var wordsOf: String? = null
    private var wordFilter = ""
    // What has been typed but not sent, kept across the redraws that live data causes.
    private var typedCode = ""
    private var typedPhone: String? = null
    private var shown = false

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            else render()
        }

    private val prefs get() = getSharedPreferences("ui", MODE_PRIVATE)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Repo.uid == null) {
            startActivity(Intent(this, SignInActivity::class.java))
            finish()
            return
        }
        val saved = savedInstanceState?.getString(TAB) ?: intent.getStringExtra(TAB)
        tab = saved?.let(Tab::valueOf) ?: if (Health.watchOnly(this)) Tab.PEOPLE else Tab.PHONE
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(TAB, tab.name)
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
        val watchOnly = Health.watchOnly(this)
        if (needsRole()) return column.role()
        if (watchOnly && tab == Tab.PHONE) tab = Tab.PEOPLE
        bottomBar(Tab.entries.filterNot { watchOnly && it == Tab.PHONE }, tab) { tab = it; render() }
        when (tab) {
            Tab.PHONE -> column.phone()
            Tab.PEOPLE -> column.people()
            Tab.WORDS -> column.wordTab()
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
            if (pickedOnly) { Health.setWatchOnly(this@MainActivity, true); tab = Tab.PEOPLE } else tab = Tab.PHONE
            render()
        }
        muted("You can change this later under Account.")
    }

    // My phone

    private fun LinearLayout.phone() {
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
        row("Partner", if (partners.isEmpty()) "Nobody yet" else partners.joinToString { personName(it.email) }) { openPhone(PhoneActivity.PARTNER) }
        if (watching.isNotEmpty()) {
            row("People I watch", watching.joinToString { "${it.name}: ${if (it.missingNow != null) "not covered right now" else "covered"}" }) {
                tab = Tab.PEOPLE
                render()
            }
        }
        if (partners.isNotEmpty()) button("I need help right now", top = 20) { openPhone(PhoneActivity.HELP) }
    }

    private fun openPhone(page: String) = startActivity(Intent(this, PhoneActivity::class.java).putExtra(PhoneActivity.PAGE, page))

    // People

    private fun LinearLayout.people() {
        title("People I watch")
        if (watching.isEmpty()) {
            text("Nobody yet.")
            muted("Ask them to tap Partner, Invite a partner, then enter their 8-character code here.")
        }
        for (data in watching) {
            val missing = data.missingNow
            val week = System.currentTimeMillis() - 7 * 86_400_000L
            val recent = data.record.filter { it.kind == "detection" && it.at > week }
            val counts = listOfNotNull(
                recent.count { it.severity >= 8 }.takeIf { it > 0 }?.let { "$it high" },
                recent.count { it.severity in 5..7 }.takeIf { it > 0 }?.let { "$it medium" },
                data.waiting.size.takeIf { it > 0 }?.let { "$it request${if (it == 1) "" else "s"}" },
            ).joinToString(", ")
            val state = when {
                missing != null -> "Not covered: ${statusLabel(missing.status).lowercase()} since ${clock(missing.start)} (${duration(System.currentTimeMillis() - missing.start)})${data.deviceName(missing.device)?.let { " on $it" }.orEmpty()}"
                data.record.isEmpty() && data.devices.isEmpty() -> "Nothing recorded yet."
                else -> "Covered"
            }
            row(data.name, listOf(state, counts).filter { it.isNotEmpty() }.joinToString("\n"), if (missing != null) Tag.GAP else null) {
                startActivity(
                    Intent(this@MainActivity, PersonActivity::class.java)
                        .putExtra(PersonActivity.UID, data.uid).putExtra(PersonActivity.EMAIL, data.person.email),
                )
            }
        }
        heading("Add someone")
        codeEntry()
    }

    private fun LinearLayout.codeEntry() {
        val code = field("Their 8-character code", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS, 8)
        code.setText(typedCode)
        code.addTextChangedListener(onText { typedCode = it })
        button("Link", Kind.OUTLINED) {
            val entered = typedCode.trim().uppercase()
            if (entered.length != 8) return@button toast("Enter the 8-character code.")
            Repo.acceptInvite(entered, mutual = !Health.watchOnly(this@MainActivity))
                .addOnSuccessListener { email -> typedCode = ""; toast("You are now ${personName(email)}’s partner."); render() }
                .addOnFailureListener(::failed)
        }
    }

    // Words

    private fun LinearLayout.wordTab() {
        title("Words and weights")
        val data = watching.firstOrNull { it.uid == wordsOf } ?: watching.firstOrNull()
            ?: return run { muted("Once you are someone’s partner, you set what counts for them here.") }
        if (watching.size > 1) choices(watching.map { it.name }, watching.indexOf(data)) { wordsOf = watching[it].uid; render() }
        words(data, wordFilter) { wordFilter = it; render() }
    }

    // Account

    private fun LinearLayout.account() {
        val email = Repo.user?.email.orEmpty()
        title("Account")
        muted("Signed in as $email")
        val phone = field("Phone number (optional)", InputType.TYPE_CLASS_PHONE)
        phone.setText(typedPhone ?: myPhone)
        phone.addTextChangedListener(onText { typedPhone = it })
        muted("Your partner can call or message you with it.")
        button("Save number", Kind.OUTLINED, 4) {
            Repo.setPhone(typedPhone ?: myPhone)?.addOnSuccessListener { typedPhone = null; toast("Saved.") }?.addOnFailureListener(::failed)
        }
        val watchOnly = Health.watchOnly(this@MainActivity)
        if (!watchOnly) {
            row("Setup checklist", "Screen access, notifications, sleep") { tab = Tab.PHONE; render() }
            row("What your partner can see", "And what is never captured") { openPhone(PhoneActivity.SEES) }
            val log = card()
            log.text("Beta text log", bold = true, top = 0)
            log.muted("Screen text is kept on this phone only, newest 20 MB, password boxes skipped. Erased when you sign out. There is no off switch.")
            button("Make this phone partner only", Kind.OUTLINED, 20) {
                confirm("Stop monitoring this phone?", "You stay your partner’s partner. They are told that you are no longer monitored.", "Stop monitoring") {
                    Health.setWatchOnly(this@MainActivity, true)
                    tab = Tab.PEOPLE
                    render()
                }
            }
        } else {
            val only = card()
            only.text("Partner only", bold = true, top = 0)
            only.muted("This phone is not monitored.")
            button("Also monitor this phone", Kind.OUTLINED, 20) {
                Health.setWatchOnly(this@MainActivity, false)
                Health.report(this@MainActivity)
                tab = Tab.PHONE
                render()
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

    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
    }

    // Allowed here because staying awake is the app's whole job.
    @SuppressLint("BatteryLife")
    private fun askToSkipBatteryLimits() {
        startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
    }

    companion object {
        const val TAB = "tab"
    }
}
