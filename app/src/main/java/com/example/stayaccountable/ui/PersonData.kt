package com.example.stayaccountable.ui

import com.stayaccountable.engine.Sensitivity
import com.example.stayaccountable.data.Allowed
import com.example.stayaccountable.data.Device
import com.example.stayaccountable.data.Event
import com.example.stayaccountable.data.Person
import com.example.stayaccountable.data.Repo
import com.example.stayaccountable.data.Suggestion
import com.example.stayaccountable.data.Usage
import com.google.firebase.firestore.ListenerRegistration
import com.stayaccountable.engine.Break
import com.stayaccountable.engine.Moment
import com.stayaccountable.engine.Timeline

// A stretch of use is written at least every 10 minutes, so one crossing midnight starts within this.
private const val HOUR = 3_600_000L

/** Everything a partner can see about one person, kept live while a screen shows it. */
class PersonData(val person: Person, private val changed: () -> Unit) {
    private var profileName = ""
    var phone = ""
        private set
    private var events: List<Event> = emptyList()
    private val held = mutableMapOf<String, List<Event>>()
    private var allDevices: List<Device> = emptyList()

    /** Without the ones a partner removed. */
    val devices get() = allDevices.filter { it.removedAt == null }
    var allowed: List<Allowed> = emptyList()
        private set
    var usage: List<Usage> = emptyList()
        private set
    var words: Map<String, Int> = emptyMap()
    var pictureSensitivity = Sensitivity.HIGH
        private set
    var suggestions: List<Suggestion> = emptyList()
        private set
    private val listeners = mutableListOf<ListenerRegistration>()

    val uid get() = person.uid
    val name get() = personName(person.email, profileName)

    /** The record, plus whatever was held under requests since declined or withdrawn. Newest first. */
    val record get() = (events + held.values.flatten()).mapNotNull { rejudge(it, pictureSensitivity) }.sortedByDescending { it.at }

    val moments get() = record.map {
        Moment(it.id, it.at, it.severity.takeIf { _ -> it.kind == "detection" }, it.status, it.from, it.device)
    } + allDevices.mapNotNull { device ->
        // Removing a device ends the spell it left open.
        device.removedAt?.let { Moment("removed-${device.id}", it, status = "removed", device = device.id) }
    }

    val breaks: List<Break> get() = Timeline.breaks(moments)

    /** The spell without monitoring that is still going on, if any. */
    val missingNow: Break? get() = breaks.lastOrNull { it.end == null }

    fun deviceLabel(id: String) = allDevices.firstOrNull { it.id == id }?.name ?: "a device"

    /** The spells without monitoring that are still going on, one for each device that has one. */
    val down: List<Break> get() = breaks.filter { it.end == null }

    /** Whether every device is checking in, in a few words. */
    val status: String get() {
        val gaps = down
        if (gaps.isNotEmpty()) {
            val count = maxOf(devices.size, gaps.size)
            return if (count > 1) "${gaps.size} of $count devices $MISSING" else MISSING
        }
        return when {
            devices.isEmpty() -> if (record.isEmpty()) "No check-in yet" else "Checking in"
            devices.size == 1 -> "Checking in"
            devices.size == 2 -> "Both devices checking in"
            else -> "All ${devices.size} devices checking in"
        }
    }

    /** Which device something came from, when there is more than one to tell apart. */
    fun deviceName(id: String) = allDevices.takeIf { it.size > 1 }?.firstOrNull { it.id == id }?.name

    val waiting get() = allowed.filter { it.approved == null && !it.withdrawn }

    fun start() {
        listeners += Repo.watchProfile(uid) { name, number -> profileName = name; phone = number; changed() }
        listeners += Repo.watchEvents(uid) { events = it; changed() }
        listeners += Repo.watchDevices(uid) { allDevices = it; changed() }
        listeners += Repo.watchUsage(uid, midnight(System.currentTimeMillis()) - HOUR) { usage = it; changed() }
        listeners += Repo.watchWords(uid) { words = it; changed() }
        listeners += Repo.watchPictureLevel(uid) { pictureSensitivity = it; changed() }
        listeners += Repo.watchSuggestions(uid) { suggestions = it; changed() }
        listeners += Repo.watchAllowed(uid) { list ->
            allowed = list
            for (entry in list) {
                if ((entry.approved == false || entry.withdrawn) && entry.id !in held) {
                    held[entry.id] = emptyList()
                    listeners += Repo.watchHeld(uid, entry.id) { held[entry.id] = it; changed() }
                }
            }
            changed()
        }
    }

    fun stop() {
        listeners.forEach { it.remove() }
        listeners.clear()
        held.clear()
    }
}
