package com.example.stayaccountable.ui

import android.os.Bundle
import com.example.stayaccountable.R
import com.example.stayaccountable.data.Repo

/** What a partner sees about one person. */
class WatchActivity : Screen() {
    override fun onStart() {
        super.onStart()
        val owner = intent.getStringExtra(UID) ?: return finish()
        val email = intent.getStringExtra(EMAIL).orEmpty()
        val column = column()
        column.text(email, R.style.Title, 8)
        column.section(R.string.devices)
        val devices = column.group()
        column.section(R.string.recent_activity)
        val activity = column.group()
        column.button(R.string.remove, Kind.QUIET, 24) {
            confirm(getString(R.string.stop_watching, email), R.string.remove) {
                Repo.stopWatching(owner)?.addOnSuccessListener { finish() }?.addOnFailureListener(::failed)
            }
        }
        listen(
            Repo.watchDevices(owner) { list ->
                devices.removeAllViews()
                if (list.isEmpty()) devices.text(getString(R.string.no_devices))
                for (device in list) {
                    val card = devices.card(8)
                    card.text(device.name, com.google.android.material.R.style.TextAppearance_Material3_BodyLarge, 0)
                    card.text(getString(R.string.last_check_in, statusLabel(device.state), ago(device.lastSeen)))
                }
            },
        )
        listen(Repo.watchEvents(owner) { activity.showEvents(it) })
    }

    override fun onCreate(savedInstanceState: Bundle?) = super.onCreate(savedInstanceState)

    companion object {
        const val UID = "uid"
        const val EMAIL = "email"
    }
}
