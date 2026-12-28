package com.example.stayaccountable.ui

import android.os.Bundle
import com.example.stayaccountable.R
import com.example.stayaccountable.data.Event
import com.example.stayaccountable.data.Repo

/** What a partner sees about one person. */
class WatchActivity : Screen() {
    override fun onStart() {
        super.onStart()
        val owner = intent.getStringExtra(UID) ?: return finish()
        val email = intent.getStringExtra(EMAIL).orEmpty()
        Repo.markSeen(this, owner)
        val column = column()
        column.text(email, R.style.Title, 8)
        column.section(R.string.unread_apps)
        val unread = column.group()
        column.section(R.string.devices)
        val devices = column.group()
        column.section(R.string.recent_activity)
        val activity = column.group()
        column.section(R.string.app_use)
        val use = column.group()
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
        // The record, plus whatever was held under requests that have since been declined.
        var events = emptyList<Event>()
        val held = mutableMapOf<String, List<Event>>()
        fun showActivity() = activity.showEvents((events + held.values.flatten()).sortedByDescending { it.at }.take(100))
        listen(Repo.watchEvents(owner) { events = it; showActivity() })
        listen(
            Repo.watchAllowed(owner) { list ->
                unread.removeAllViews()
                for (entry in list) {
                    if ((entry.approved == false || entry.withdrawn) && entry.id !in held) {
                        held[entry.id] = emptyList()
                        listen(Repo.watchHeld(owner, entry.id) { held[entry.id] = it; showActivity() })
                    }
                }
                if (list.isEmpty()) unread.text(getString(R.string.no_requests))
                for (entry in list) {
                    val card = unread.card(8)
                    card.text(entry.name, com.google.android.material.R.style.TextAppearance_Material3_BodyLarge, 0)
                    card.text(listOf(allowedState(entry), entry.reason).filter { it.isNotEmpty() }.joinToString(". "))
                    fun decide(approved: Boolean) {
                        Repo.decideAllowed(owner, entry.id, approved).addOnFailureListener(::failed)
                    }
                    if (entry.approved == null && !entry.withdrawn) {
                        card.button(R.string.approve, Kind.OUTLINED, 4) { decide(true) }
                        card.button(R.string.decline, Kind.QUIET, 0) { decide(false) }
                    } else if (entry.approved == true && !entry.ended) {
                        card.button(R.string.stop_allowing, Kind.QUIET, 0) { Repo.endAllowed(owner, entry.id).addOnFailureListener(::failed) }
                    }
                }
            },
        )
        listen(
            Repo.watchUsage(owner) { list ->
                use.removeAllViews()
                if (list.isEmpty()) use.text(getString(R.string.no_activity))
                for (entry in list) {
                    val minutes = ((entry.to - entry.from) / 60_000).coerceAtLeast(1)
                    use.text(getString(R.string.usage_line, entry.app, minutes, ago(entry.from)), top = 6)
                }
            },
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) = super.onCreate(savedInstanceState)

    companion object {
        const val UID = "uid"
        const val EMAIL = "email"
    }
}
