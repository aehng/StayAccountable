package com.example.stayaccountable.ui

import android.content.Context
import com.example.stayaccountable.data.Event

/**
 * What this partner has opened or cleared, kept on this phone only. It has nothing to do with when
 * records are deleted.
 */
class Looked(context: Context) {
    private val prefs = context.getSharedPreferences("looked", Context.MODE_PRIVATE)
    private val opened get() = prefs.getString("opened", "").orEmpty().split(',').filter(String::isNotEmpty)

    fun open(id: String) {
        if (id !in opened) prefs.edit().putString("opened", (opened + id).takeLast(200).joinToString(",")).apply()
    }

    fun isOpened(id: String) = id in opened

    /** Flags recorded since this partner last cleared the list, leaving out any already opened. */
    fun newFlags(data: PersonData): List<Event> {
        val since = prefs.getLong("at_${data.uid}", System.currentTimeMillis() - 7 * 86_400_000L)
        return data.record.filter { it.kind == "detection" && it.at > since && !it.fine && !isOpened(it.id) }
    }

    fun caughtUp(people: List<PersonData>) {
        val edit = prefs.edit()
        people.forEach { edit.putLong("at_${it.uid}", System.currentTimeMillis()) }
        edit.apply()
    }
}
