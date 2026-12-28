package com.example.stayaccountable.monitor

import android.accessibilityservice.AccessibilityService
import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.stayaccountable.App
import com.example.stayaccountable.R
import com.example.stayaccountable.data.Repo
import com.example.stayaccountable.ui.MainActivity
import com.stayaccountable.engine.Excerpt
import com.stayaccountable.engine.Matcher
import com.stayaccountable.engine.RepeatFilter
import com.stayaccountable.engine.SensitiveApps
import com.stayaccountable.engine.Trail
import com.stayaccountable.engine.WordList

/**
 * Reads on-screen text and records words from the list. Only the few words around a match are sent,
 * cleaned by [com.stayaccountable.engine.Redact]. Password, banking and payment apps are not read.
 */
class MonitorService : AccessibilityService() {
    private lateinit var thread: HandlerThread
    private lateinit var worker: Handler
    private lateinit var matcher: Matcher
    private val repeats = RepeatFilter()
    private val judge by lazy { Judge(applicationContext) }

    // One piece of screen text and the kinds of view it sits in.
    private class Seen(val text: String, val path: List<String>, val editable: Boolean)

    // The app whose window is waiting to be read; reads are batched so scrolling stays smooth.
    @Volatile private var pendingApp = ""
    @Volatile private var scheduled = false
    private val read = Runnable {
        scheduled = false
        readScreen()
    }

    override fun onServiceConnected() {
        matcher = Matcher(WordList.parse(assets.open("default.csv").bufferedReader().use { it.readText() }))
        thread = HandlerThread("monitor").apply { start() }
        worker = Handler(thread.looper)
        connected = true
        Health.report(this)
        showStatus()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val app = event.packageName?.toString() ?: return
        if (app == packageName || app == "com.android.systemui") return
        pendingApp = app
        if (!scheduled) {
            scheduled = true
            worker.postDelayed(read, READ_DELAY_MS)
        }
    }

    private fun readScreen() {
        if (Health.isPaused(this) || Repo.uid == null) return
        val app = pendingApp
        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != app) return
        Health.alive(this)
        val label = appLabel(app)
        if (SensitiveApps.skip(app, label)) return
        val started = SystemClock.elapsedRealtime()
        val seen = ArrayList<Seen>()
        val budget = intArrayOf(MAX_NODES)
        collect(root, emptyList(), seen, budget)
        val screen = seen.joinToString("") { it.text + "\n" }
        val found = matcher.match(screen)
        val nodes = MAX_NODES - budget[0]
        val millis = SystemClock.elapsedRealtime() - started
        // Recorded for the partner only. Nothing is shown here: a prompt would tell the person what was caught.
        val judged = ArrayList<String>()
        for (word in found) {
            if (!repeats.allow(word.word, app)) continue
            val detail = describe(word.word, seen)
            judged += "${word.word}:${detail["context"]}:${detail["score"]}"
            Repo.recordDetection(this, word.word, word.severity, label, detail)
                ?.addOnFailureListener { Log.w(TAG, "Could not record a detection", it) }
        }
        Tuning.record(this, label, screen, found.map { it.word } + judged, nodes, millis)
    }

    /** The words around the match, where it sat, and what the on-phone model makes of it. */
    private fun describe(word: String, seen: List<Seen>): Map<String, Any> {
        for (node in seen) {
            val excerpt = Excerpt.around(matcher, word, node.text) ?: continue
            val detail = mutableMapOf<String, Any>("snippet" to excerpt, "where" to Trail.of(node.path, node.editable))
            judge.judge(excerpt)?.let {
                detail["context"] = it.label
                detail["score"] = it.score.toDouble()
            }
            return detail
        }
        return emptyMap()
    }

    private fun collect(node: AccessibilityNodeInfo, above: List<String>, out: MutableList<Seen>, budget: IntArray) {
        if (budget[0]-- <= 0 || !node.isVisibleToUser) return
        if (node.isPassword) return
        val path = above + node.className?.toString().orEmpty()
        node.text?.let { out.add(Seen(it.toString(), path, node.isEditable)) }
        node.contentDescription?.let { out.add(Seen(it.toString(), path, node.isEditable)) }
        for (i in 0 until node.childCount) node.getChild(i)?.let { collect(it, path, out, budget) }
    }

    private fun appLabel(app: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(app, 0)).toString()
    }.getOrDefault(app)

    private fun openApp() =
        PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    private fun showStatus() = post(
        NOTIFICATION_STATUS,
        NotificationCompat.Builder(this, App.CHANNEL_STATUS).setContentTitle(getString(R.string.status_title))
            .setContentText(getString(R.string.status_body)).setOngoing(true),
    )

    private fun post(id: Int, builder: NotificationCompat.Builder) {
        if (!Health.notificationsOn(this)) return
        try {
            NotificationManagerCompat.from(this)
                .notify(id, builder.setSmallIcon(R.drawable.ic_shield).setContentIntent(openApp()).build())
        } catch (e: SecurityException) {
            Log.w(TAG, "Notification permission was withdrawn", e)
        }
    }

    // Called when the user turns the service off, but also when Android only detaches it for a moment
    // (a UI test tool, an app update). Look again shortly, so only a real stop is reported.
    override fun onUnbind(intent: Intent?): Boolean {
        connected = false
        NotificationManagerCompat.from(this).cancel(NOTIFICATION_STATUS)
        val context = applicationContext
        Handler(Looper.getMainLooper()).postDelayed({ Health.report(context) }, RECHECK_DELAY_MS)
        worker.post { judge.close() }
        thread.quitSafely()
        return super.onUnbind(intent)
    }

    override fun onInterrupt() = Unit

    companion object {
        @Volatile var connected = false
            private set
        val processStart = SystemClock.elapsedRealtime()

        private const val TAG = "MonitorService"
        private const val READ_DELAY_MS = 700L
        private const val MAX_NODES = 3000
        private const val RECHECK_DELAY_MS = 4000L
        private const val NOTIFICATION_STATUS = 2
    }
}
