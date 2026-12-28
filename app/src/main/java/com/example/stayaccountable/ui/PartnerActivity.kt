package com.example.stayaccountable.ui

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.stayaccountable.engine.SensitiveApps
import com.stayaccountable.engine.Sites
import com.example.stayaccountable.R
import com.example.stayaccountable.data.Repo

class PartnerActivity : Screen() {
    override fun onStart() {
        super.onStart()
        val column = column()
        column.title(R.string.partner)

        column.section(R.string.your_partners)
        val partners = column.group()
        val invite = column.group()
        column.button(R.string.invite) {
            Repo.createInvite().addOnSuccessListener { code ->
                invite.removeAllViews()
                val card = invite.card()
                card.text(code, com.google.android.material.R.style.TextAppearance_Material3_DisplaySmall, 0).setTextIsSelectable(true)
                card.button(R.string.share) {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, getString(R.string.invite_message, code))
                    startActivity(Intent.createChooser(send, null))
                }
            }.addOnFailureListener(::failed)
        }
        listen(
            Repo.watchPartners { people ->
                partners.removeAllViews()
                if (people.isEmpty()) partners.text(getString(R.string.no_partners))
                for (person in people) {
                    val card = partners.card(8)
                    card.text(person.email, com.google.android.material.R.style.TextAppearance_Material3_BodyLarge, 0)
                    card.button(R.string.remove, Kind.QUIET, 0) {
                        confirm(getString(R.string.remove_partner, person.email), R.string.remove) {
                            Repo.removePartner(person.uid)?.addOnFailureListener(::failed)
                        }
                    }
                }
            },
        )

        column.section(R.string.you_watch)
        val watching = column.group()
        listen(
            Repo.watchWatching { people ->
                watching.removeAllViews()
                if (people.isEmpty()) watching.text(getString(R.string.watch_nobody))
                for (person in people) {
                    watching.card(8).apply {
                        text(person.email, com.google.android.material.R.style.TextAppearance_Material3_BodyLarge, 0)
                        (parent as android.view.View).setOnClickListener {
                            startActivity(
                                Intent(this@PartnerActivity, WatchActivity::class.java)
                                    .putExtra(WatchActivity.UID, person.uid).putExtra(WatchActivity.EMAIL, person.email),
                            )
                        }
                    }
                }
            },
        )

        column.section(R.string.unread_apps)
        column.text(getString(R.string.unread_apps_about))
        val unread = column.group()
        column.button(R.string.ask_skip, Kind.OUTLINED) { pickApp() }
        column.button(R.string.ask_skip_site, Kind.OUTLINED, 4) { askSite() }
        Repo.uid?.let { uid ->
            listen(
                Repo.watchAllowed(uid) { list ->
                    unread.removeAllViews()
                    for (entry in list) {
                        val card = unread.card(8)
                        card.text(entry.name, com.google.android.material.R.style.TextAppearance_Material3_BodyLarge, 0)
                        card.text(allowedState(entry.approved))
                        card.button(R.string.remove, Kind.QUIET, 0) { Repo.removeAllowed(uid, entry.app).addOnFailureListener(::failed) }
                    }
                },
            )
        }

        column.section(R.string.enter_code)
        val code = column.field(R.string.code, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS, 8)
        column.button(R.string.link, Kind.OUTLINED) {
            val entered = code.text.toString().trim().uppercase()
            if (entered.length != 8) return@button toast(getString(R.string.code))
            Repo.acceptInvite(entered)
                .addOnSuccessListener { email -> code.text?.clear(); toast(getString(R.string.linked, email)) }
                .addOnFailureListener(::failed)
        }
    }

    private fun pickApp() {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
            .filter { it.first != packageName && !SensitiveApps.skip(it.first) && SensitiveApps.mayBeRequested(it.first) }
            .distinctBy { it.first }.sortedBy { it.second.lowercase() }
        MaterialAlertDialogBuilder(this).setTitle(R.string.ask_skip)
            .setItems(apps.map { it.second }.toTypedArray()) { _, i -> askReason(apps[i].first, apps[i].second) }
            .setNegativeButton(R.string.cancel, null).show()
    }

    private fun askSite() {
        val input = EditText(this).apply { setHint(R.string.site_hint); inputType = InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_CLASS_TEXT }
        MaterialAlertDialogBuilder(this).setTitle(R.string.ask_skip_site).setView(input)
            .setPositiveButton(R.string.send_request) { _, _ ->
                val host = Sites.host(input.text.toString())
                if (host == null) toast(getString(R.string.not_a_site)) else askReason(host, host, site = true)
            }
            .setNegativeButton(R.string.cancel, null).show()
    }

    private fun askReason(app: String, name: String, site: Boolean = false) {
        val input = EditText(this).apply { setHint(R.string.reason) }
        MaterialAlertDialogBuilder(this).setTitle(name).setView(input)
            .setPositiveButton(R.string.send_request) { _, _ ->
                Repo.askToSkip(this, app, name, input.text.toString().trim().take(120), site)?.addOnFailureListener(::failed)
                toast(getString(R.string.request_sent))
            }
            .setNegativeButton(R.string.cancel, null).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Repo.uid == null) finish()
    }
}
