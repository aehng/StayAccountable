package com.example.stayaccountable.ui

import android.content.Intent
import android.os.Bundle
import android.text.InputType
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Repo.uid == null) finish()
    }
}
