package com.example.stayaccountable.data

import com.stayaccountable.engine.Formula
import com.stayaccountable.engine.Sensitivity
import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.ktx.auth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.ktx.firestore
import com.google.firebase.ktx.Firebase
import com.google.firebase.messaging.ktx.messaging
import java.security.SecureRandom
import java.util.UUID

/** A detection or status change, as stored under `users/{uid}/events`. */
data class Event(
    val kind: String, val word: String, val severity: Int, val app: String, val status: String, val at: Long,
    val snippet: String = "", val where: String = "", val context: String = "",
    val id: String = "", val from: Long? = null, val listed: Int? = null, val fine: Boolean = false, val held: Boolean = false, val device: String = "", val health: Boolean = false,
    val items: List<Item> = emptyList(), val picture: Boolean = false,
    val sketch: String = "", val spot: String = "", val score: Double? = null,
    val told: Told? = null,
    /** What was written with a call for help. */
    val message: String = "",
    /** Nothing but a picture that scored under the partner's level when it was saved. */
    val quiet: Boolean = false,
    /** A line of text on the screen with a flagged picture, when the picture is all there is. */
    val nearby: String = "",
    /** Whether words on the screen backed its picture. Null on records made before that was kept. */
    val supported: Boolean? = null,
    /** The website, when the app was a browser. */
    val site: String = "",
    /** Later screens in the same entry. The first screen's sketch is [sketch]. */
    val screens: List<Shot> = emptyList(),
    /** Whether I said this flag was right or wrong. Null without an answer. */
    val answer: Boolean? = null,
)

/** A later screen of an entry: its sketch, and the words first seen on it. */
data class Shot(val at: Long, val sketch: String, val words: List<String>)

/** What the server noted this partner was told about a flag, and why. */
data class Told(val what: String, val preset: String, val why: String?)

/** One of the things found on a screen. */
data class Item(
    val word: String, val severity: Int, val count: Int, val snippet: String, val spot: String = "",
    val context: String? = null, val listed: Int? = null, val health: Boolean = false, val score: Double? = null,
    val quiet: Boolean = false,
    val nearby: String = "",
    val supported: Boolean? = null,
)

/** A request to leave [target] unread. [approved] is null until a partner decides. */
data class Allowed(
    val id: String, val target: String, val name: String, val reason: String,
    val approved: Boolean?, val site: Boolean, val ended: Boolean, val withdrawn: Boolean,
) {
    val active get() = !withdrawn && (approved == null || (approved && !ended))
}

data class Suggestion(val word: String, val severity: Int, val reason: String)

/** The alert choices a partner starts with: 0 right away, 1 daily summary, 2 never. The worker shares them. */
val ALERT_DEFAULTS = mapOf("high" to 0, "medium" to 1, "low" to 2, "breaks" to 0)

data class Usage(val app: String, val from: Long, val to: Long)

data class Device(val id: String, val name: String, val state: String, val lastSeen: Long, val removedAt: Long? = null)

/** A person on either end of a partner link. */
data class Person(val uid: String, val email: String, val returnCode: String? = null)

/**
 * All cloud data. Firestore keeps writes made offline and sends them when the phone reconnects,
 * so there is no separate local queue.
 */
object Repo {
    private val db get() = Firebase.firestore
    val user get() = Firebase.auth.currentUser
    val uid get() = user?.uid

    private fun userDoc(uid: String): DocumentReference = db.collection("users").document(uid)
    private fun me() = uid?.let(::userDoc)

    private fun devicePrefs(context: Context) = context.getSharedPreferences("device", Context.MODE_PRIVATE)

    // ANDROID_ID survives a reinstall, which is how one is noticed. It differs for every app.
    @SuppressLint("HardwareIds")
    fun deviceId(context: Context): String {
        val prefs = devicePrefs(context)
        return prefs.getString("id", null) ?: (
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) ?: UUID.randomUUID().toString()
            ).also { prefs.edit().putString("id", it).putBoolean("fresh", true).apply() }
    }

    private var checkingReinstall = false

    /**
     * On a new install, looks for an earlier record of this phone and, if there is one, records the
     * reinstall. Returns true while that is under way; [then] runs when it is done.
     */
    fun checkReinstall(context: Context, then: () -> Unit): Boolean {
        val device = me()?.collection("devices")?.document(deviceId(context)) ?: return false
        val prefs = devicePrefs(context)
        if (!prefs.getBoolean("fresh", false)) return false
        if (checkingReinstall) return true
        checkingReinstall = true
        device.get(Source.SERVER).addOnCompleteListener { task ->
            checkingReinstall = false
            val seen = task.takeIf { it.isSuccessful }?.result?.getTimestamp("lastSeen")
            if (seen != null) recordBreak(context, "reinstalled", seen.toDate().time)
            prefs.edit().putBoolean("fresh", false).apply()
            then()
        }
        return true
    }

    /** A break in monitoring that ran from [from] until now. */
    fun recordBreak(context: Context, status: String, from: Long) =
        record(context, mapOf("kind" to "status", "status" to status, "from" to from))

    private fun deviceName() = "${Build.MANUFACTURER.replaceFirstChar(Char::uppercase)} ${Build.MODEL}"

    fun saveProfile() {
        val current = user ?: return
        val profile = mutableMapOf<String, Any?>("email" to current.email, "name" to (current.displayName ?: current.email))
        // Remembered so that signing in with Google, which can drop the password, can offer to keep it.
        if (hasPassword()) profile["hasPassword"] = true
        me()?.set(profile, SetOptions.merge())
    }

    fun hasPassword() = user?.providerData?.any { it.providerId == "password" } == true

    /** Calls back with true if this account signed in with a password before and no longer can. */
    fun passwordWasDropped(then: (Boolean) -> Unit) {
        val doc = me() ?: return then(false)
        if (hasPassword()) return then(false)
        doc.get().addOnCompleteListener { then(it.isSuccessful && it.result.getBoolean("hasPassword") == true) }
    }

    fun forgetPassword() {
        me()?.set(mapOf("hasPassword" to false), SetOptions.merge())
    }

    fun heartbeat(context: Context, state: String) {
        me()?.collection("devices")?.document(deviceId(context))?.set(
            mapOf(
                "name" to deviceName(),
                "platform" to "android",
                "state" to state,
                "silent" to false,
                "lastSeen" to FieldValue.serverTimestamp(),
            ),
        )
    }

    // Where partner alerts are sent. One entry per signed-in phone.

    fun registerPush(context: Context) {
        Firebase.messaging.token.addOnSuccessListener { savePushToken(context, it) }
    }

    fun savePushToken(context: Context, token: String) {
        me()?.collection("pushTokens")?.document(deviceId(context))
            ?.set(mapOf("token" to token, "updatedAt" to FieldValue.serverTimestamp()))
    }

    fun forgetPush(context: Context) {
        me()?.collection("pushTokens")?.document(deviceId(context))?.delete()
    }

    /**
     * [detail] holds the snippet, where it sat and the model's label, when there are any. With [request],
     * the match is held for that waiting skip request instead of shown.
     */
    fun recordDetection(
        context: Context, word: String, severity: Int, app: String, detail: Map<String, Any>, request: String?,
        at: Long = System.currentTimeMillis(),
    ) = record(
        context,
        mapOf("kind" to "detection", "word" to word, "severity" to severity, "app" to app) + detail +
            (request?.let { mapOf("request" to it) } ?: emptyMap()),
        into = if (request == null) "events" else "held",
        at = at,
    )

    fun recordUsage(context: Context, app: String, from: Long, to: Long) =
        me()?.collection("usage")?.add(
            mapOf("app" to app, "from" to from, "to" to to, "deviceId" to deviceId(context), "createdAt" to FieldValue.serverTimestamp()),
        )

    /** Every stretch that started at [since] or later, so a day's totals are whole. */
    fun watchUsage(owner: String, since: Long, onChange: (List<Usage>) -> Unit): ListenerRegistration =
        userDoc(owner).collection("usage").whereGreaterThanOrEqualTo("from", since)
            .addSnapshotListener { snapshot, _ ->
                snapshot?.let { s ->
                    onChange(s.documents.map { Usage(it.getString("app").orEmpty(), it.getLong("from") ?: 0, it.getLong("to") ?: 0) })
                }
            }

    fun watchAllowed(owner: String, onChange: (List<Allowed>) -> Unit): ListenerRegistration =
        userDoc(owner).collection("allowed").addSnapshotListener { snapshot, _ ->
            snapshot?.let { s ->
                onChange(
                    s.documents.map {
                        Allowed(
                            id = it.id,
                            target = it.getString("target") ?: it.id,
                            name = it.getString("name").orEmpty(),
                            reason = it.getString("reason").orEmpty(),
                            approved = it.getBoolean("approved"),
                            site = it.getString("kind") == "site",
                            ended = it.contains("endedAt"),
                            withdrawn = it.contains("withdrawnAt"),
                        )
                    },
                )
            }
        }

    /**
     * Asks the partner to approve leaving [target] unread. Until they answer it is still read, and what is
     * found there is held where the partner cannot see it. Requests are never removed or replaced.
     */
    fun askToSkip(context: Context, target: String, name: String, reason: String, site: Boolean = false): Task<Void>? {
        val request = me()?.collection("allowed")?.document() ?: return null
        record(context, mapOf("kind" to "status", "status" to "allow_requested", "app" to name, "reason" to reason, "site" to site, "request" to request.id))
        return request.set(
            mapOf(
                "target" to target, "name" to name, "kind" to if (site) "site" else "app",
                "reason" to reason, "requestedAt" to FieldValue.serverTimestamp(),
            ),
        )
    }

    /** Takes back a request that is still waiting, which shows the partner what was held. */
    fun withdrawRequest(owner: String, id: String) =
        userDoc(owner).collection("allowed").document(id).update("withdrawnAt", FieldValue.serverTimestamp())

    fun decideAllowed(owner: String, id: String, approved: Boolean) = userDoc(owner).collection("allowed").document(id)
        .update(mapOf("approved" to approved, "decidedBy" to uid, "decidedAt" to FieldValue.serverTimestamp()))

    /** A partner's word weights. 0 turns a word off. */
    fun watchWords(owner: String, onChange: (Map<String, Int>) -> Unit): ListenerRegistration =
        userDoc(owner).collection("words").addSnapshotListener { snapshot, _ ->
            snapshot?.let { s -> onChange(s.documents.associate { it.id to (it.getLong("severity")?.toInt() ?: 0) }) }
        }

    fun setWord(owner: String, word: String, severity: Int) = userDoc(owner).collection("words").document(word)
        .set(mapOf("severity" to severity, "by" to uid, "updatedAt" to FieldValue.serverTimestamp()))

    /** How sensitively pictures are checked: the most, unless a partner says otherwise. */
    fun watchPictureLevel(owner: String, onChange: (Sensitivity) -> Unit): ListenerRegistration =
        userDoc(owner).collection("settings").document("pictures")
            .addSnapshotListener { doc, _ -> doc?.let { onChange(Sensitivity.of(it.getString("level"))) } }

    fun setPictureLevel(owner: String, level: Sensitivity) = userDoc(owner).collection("settings").document("pictures")
        .set(mapOf("level" to level.key, "by" to uid, "updatedAt" to FieldValue.serverTimestamp()))

    fun suggestWord(word: String, severity: Int, reason: String) = me()?.collection("suggestions")?.document(word)
        ?.set(mapOf("severity" to severity, "reason" to reason, "createdAt" to FieldValue.serverTimestamp()))

    fun dismissSuggestion(owner: String, word: String) = userDoc(owner).collection("suggestions").document(word).delete()

    /** A partner says a flag was fine. The record keeps it. */
    fun markFine(owner: String, event: Event) = userDoc(owner).collection(if (event.held) "held" else "events").document(event.id)
        .update(mapOf("fineAt" to FieldValue.serverTimestamp(), "fineBy" to uid))

    /** A partner's right or wrong on a flag, kept on the flag itself. Null clears it. */
    fun setAnswer(owner: String, event: Event, right: Boolean?) = userDoc(owner).collection(if (event.held) "held" else "events").document(event.id)
        .update(
            FieldPath.of("labels", uid.orEmpty()),
            right?.let { mapOf("right" to it, "at" to FieldValue.serverTimestamp()) } ?: FieldValue.delete(),
        )

    /** Their name and, if they added one, the number to call or text. */
    fun watchProfile(owner: String, onChange: (name: String, phone: String) -> Unit): ListenerRegistration =
        userDoc(owner).addSnapshotListener { doc, _ -> doc?.let { onChange(it.getString("name").orEmpty(), it.getString("phone").orEmpty()) } }

    /** My own choices about [owner]'s alerts: the preset for flags, and the older per-kind choices. */
    fun watchMyAlerts(owner: String, onChange: (preset: String, alerts: Map<String, Int>) -> Unit): ListenerRegistration =
        userDoc(owner).collection("partners").document(uid.orEmpty()).addSnapshotListener { doc, _ ->
            val saved = doc?.get("alerts") as? Map<*, *>
            val alerts = ALERT_DEFAULTS.mapValues { (kind, fallback) -> (saved?.get(kind) as? Number)?.toInt() ?: fallback }
            // As the server reads it: every level set to never, before presets, means off.
            val off = listOf("high", "medium", "low").all { alerts[it] == 2 }
            val preset = doc?.getString("preset")?.takeIf { name -> Formula.PRESETS.any { it.first == name } }
            onChange(preset ?: if (off) "off" else "relaxed", alerts)
        }

    fun watchSuggestions(owner: String, onChange: (List<Suggestion>) -> Unit): ListenerRegistration =
        userDoc(owner).collection("suggestions").addSnapshotListener { snapshot, _ ->
            snapshot?.let { s ->
                onChange(s.documents.map { Suggestion(it.id, it.getLong("severity")?.toInt() ?: 0, it.getString("reason").orEmpty()) })
            }
        }

    /** Notes that this partner looked, at most once a day. The record's 14 days start from it. */
    fun markSeen(context: Context, owner: String) {
        val prefs = context.getSharedPreferences("seen", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong(owner, 0) < 24 * 60 * 60 * 1000) return
        userDoc(owner).collection("partners").document(uid.orEmpty()).update("seenAt", FieldValue.serverTimestamp())
            .addOnSuccessListener { prefs.edit().putLong(owner, now).apply() }
    }

    fun setPreset(owner: String, preset: String) =
        userDoc(owner).collection("partners").document(uid.orEmpty()).update("preset", preset)

    /** What notifies me about [owner]: per kind, 0 right away, 1 daily summary, 2 never. */
    fun setAlerts(owner: String, alerts: Map<String, Int>) =
        userDoc(owner).collection("partners").document(uid.orEmpty()).update("alerts", alerts)

    /** Shown to partners so they can call or text. Blank removes it. */
    fun setPhone(number: String) = me()?.set(mapOf("phone" to number.trim()), SetOptions.merge())

    /** "I need help right now": the partner is pushed the message. */
    fun askForHelp(context: Context, message: String) =
        record(context, mapOf("kind" to "status", "status" to "help", "message" to message.trim().take(200)))

    /** Ends an approved skip, so it is read again. */
    fun endAllowed(owner: String, id: String) =
        userDoc(owner).collection("allowed").document(id).update("endedAt", FieldValue.serverTimestamp())

    /** Matches held under a declined request. The rules hide them while it is waiting or approved. */
    fun watchHeld(owner: String, request: String, onChange: (List<Event>) -> Unit): ListenerRegistration =
        userDoc(owner).collection("held").whereEqualTo("request", request)
            .addSnapshotListener { snapshot, _ -> snapshot?.let { s -> onChange(s.documents.map(::toEvent)) } }

    fun recordStatus(context: Context, status: String) = record(context, mapOf("kind" to "status", "status" to status))

    private fun record(
        context: Context, fields: Map<String, Any>, into: String = "events", at: Long = System.currentTimeMillis(),
    ): Task<DocumentReference>? =
        me()?.collection(into)?.add(
            fields + mapOf(
                "deviceId" to deviceId(context),
                "at" to at,
                "createdAt" to FieldValue.serverTimestamp(),
            ),
        )

    fun watchEvents(owner: String, onChange: (List<Event>) -> Unit): ListenerRegistration =
        userDoc(owner).collection("events").orderBy("at", Query.Direction.DESCENDING).limit(200)
            .addSnapshotListener { snapshot, _ -> snapshot?.let { s -> onChange(s.documents.map(::toEvent)) } }

    private fun toEvent(doc: DocumentSnapshot) = Event(
        kind = doc.getString("kind").orEmpty(),
        word = doc.getString("word").orEmpty(),
        severity = doc.getLong("severity")?.toInt() ?: 0,
        app = doc.getString("app").orEmpty(),
        status = doc.getString("status").orEmpty(),
        at = doc.getLong("at") ?: 0,
        snippet = doc.getString("snippet").orEmpty(),
        where = doc.getString("where").orEmpty(),
        context = doc.getString("context").orEmpty(),
        id = doc.id,
        from = doc.getLong("from"),
        listed = doc.getLong("listed")?.toInt(),
        fine = doc.contains("fineAt"),
        held = doc.reference.parent.id == "held",
        device = doc.getString("deviceId").orEmpty(),
        health = doc.getBoolean("health") == true,
        items = (doc.get("items") as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().map {
            Item(
                it["word"] as? String ?: "", (it["severity"] as? Number)?.toInt() ?: 0,
                (it["count"] as? Number)?.toInt() ?: 1, it["snippet"] as? String ?: "", it["spot"] as? String ?: "",
                it["context"] as? String, (it["listed"] as? Number)?.toInt(), it["health"] == true, (it["score"] as? Number)?.toDouble(), it["quiet"] == true, it["nearby"] as? String ?: "", it["supported"] as? Boolean,
            )
        },
        message = doc.getString("message").orEmpty(),
        site = doc.getString("site").orEmpty(),
        nearby = doc.getString("nearby").orEmpty(),
        score = doc.getDouble("score"),
        quiet = doc.getBoolean("quiet") == true,
        supported = doc.getBoolean("supported"),
        screens = (doc.get("screens") as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().map {
            Shot(
                (it["at"] as? Number)?.toLong() ?: 0, it["sketch"] as? String ?: "",
                (it["words"] as? List<*>).orEmpty().filterIsInstance<String>(),
            )
        },
        picture = doc.getBoolean("picture") == true,
        answer = ((doc.get("labels") as? Map<*, *>)?.get(uid) as? Map<*, *>)?.get("right") as? Boolean,
        sketch = doc.getString("sketch").orEmpty(),
        spot = doc.getString("spot").orEmpty(),
        told = ((doc.get("alerts") as? Map<*, *>)?.get(uid) as? Map<*, *>)?.let {
            Told(it["what"] as? String ?: "", it["preset"] as? String ?: "relaxed", it["why"] as? String)
        },
    )

    fun watchDevices(owner: String, onChange: (List<Device>) -> Unit): ListenerRegistration =
        userDoc(owner).collection("devices").addSnapshotListener { snapshot, _ ->
            snapshot?.let { s ->
                onChange(
                    s.documents.map {
                        Device(
                            it.id,
                            it.getString("name").orEmpty(),
                            it.getString("state").orEmpty(),
                            it.getTimestamp("lastSeen", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: 0,
                            it.getTimestamp("removedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time,
                        )
                    },
                )
            }
        }

    /** A partner takes a wiped or replaced device off the list. It returns if it checks in again. */
    fun removeDevice(owner: String, id: String) = userDoc(owner).collection("devices").document(id)
        .update(mapOf("removedAt" to FieldValue.serverTimestamp(), "removedBy" to uid, "silent" to true))

    // Partner linking: I create a code, my partner enters it.

    fun createInvite(): Task<String> {
        val random = SecureRandom()
        val code = (1..8).map { CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)] }.joinToString("")
        val current = checkNotNull(user)
        return db.collection("invites").document(code)
            .set(mapOf("ownerUid" to current.uid, "ownerEmail" to current.email, "createdAt" to FieldValue.serverTimestamp()))
            .continueWith { it.result; code }
    }

    /** Becomes the partner of whoever made [code]. Resolves to their email. */
    fun acceptInvite(code: String, mutual: Boolean): Task<String> {
        val current = checkNotNull(user)
        return db.collection("invites").document(code).get().continueWithTask { task ->
            val invite = task.result
            val owner = invite.getString("ownerUid") ?: throw IllegalArgumentException("That code does not exist.")
            require(owner != current.uid) { "That is your own code. Your partner needs to enter it." }
            val email = invite.getString("ownerEmail").orEmpty()
            // With [mutual], a code of our own goes back on the link so their app can make us accountable to them too.
            val back = if (mutual) createInvite() else Tasks.forResult<String>(null)
            back.continueWithTask { made ->
                    val link = mapOf("email" to current.email, "code" to code, "createdAt" to FieldValue.serverTimestamp())
                    userDoc(owner).collection("partners").document(current.uid)
                        .set(made.result?.let { link + ("returnCode" to it) } ?: link)
                }
                .continueWithTask { linked ->
                    linked.result
                    userDoc(current.uid).collection("watching").document(owner).set(mapOf("email" to email))
                }
                .continueWith { it.result; email }
        }
    }

    fun watchPartners(onChange: (List<Person>) -> Unit): ListenerRegistration? = watchPeople("partners", onChange)

    fun watchWatching(onChange: (List<Person>) -> Unit): ListenerRegistration? = watchPeople("watching", onChange)

    private fun watchPeople(collection: String, onChange: (List<Person>) -> Unit): ListenerRegistration? =
        me()?.collection(collection)?.addSnapshotListener { snapshot, _ ->
            snapshot?.let { s ->
                onChange(s.documents.filterNot { it.contains("removedAt") }.map { Person(it.id, it.getString("email").orEmpty(), it.getString("returnCode")) })
            }
        }

    // Only marked here. The alert worker tells them and then deletes the link.
    fun removePartner(partner: String): Task<Void>? =
        me()?.collection("partners")?.document(partner)?.update("removedAt", FieldValue.serverTimestamp())

    fun stopWatching(owner: String): Task<Void>? {
        val mine = uid ?: return null
        return Tasks.whenAll(
            userDoc(owner).collection("partners").document(mine).delete(),
            userDoc(mine).collection("watching").document(owner).delete(),
        )
    }

    /**
     * Asks the alert worker to tell the partners and erase the account. A transaction, so that it
     * fails when offline instead of queueing and erasing the account at some later time.
     */
    fun requestAccountDeletion(): Task<Void> {
        val account = checkNotNull(me())
        return db.runTransaction { it.update(account, "deleteRequested", FieldValue.serverTimestamp()); null }
    }

    // Letters and digits that are hard to confuse when read aloud or typed.
    private const val CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
}
