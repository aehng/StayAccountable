package com.example.stayaccountable.monitor

import android.accessibilityservice.AccessibilityService
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Rect
import android.view.WindowManager
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.stayaccountable.App
import com.example.stayaccountable.BuildConfig
import com.example.stayaccountable.R
import com.example.stayaccountable.data.Repo
import com.example.stayaccountable.ui.MainActivity
import com.example.stayaccountable.ui.PhoneActivity
import com.google.firebase.firestore.ListenerRegistration
import com.stayaccountable.engine.AdultSites
import com.stayaccountable.engine.AppSession
import com.stayaccountable.engine.AppSessions
import com.stayaccountable.engine.Box
import com.stayaccountable.engine.Sketch
import com.stayaccountable.engine.BrowserPages
import com.stayaccountable.engine.Excerpt
import com.stayaccountable.engine.Finance
import com.stayaccountable.engine.ImageCheck
import com.stayaccountable.engine.Matcher
import com.stayaccountable.engine.PictureContext
import com.stayaccountable.engine.PictureRead
import com.stayaccountable.engine.RepeatFilter
import com.stayaccountable.engine.ScreenEntry
import com.stayaccountable.engine.SensitiveApps
import com.stayaccountable.engine.Sensitivity
import com.stayaccountable.engine.Sites
import com.stayaccountable.engine.SkipList
import com.stayaccountable.engine.SkipRequest
import com.stayaccountable.engine.Trail
import com.stayaccountable.engine.Visit
import java.util.UUID
import com.stayaccountable.engine.WebApp
import com.stayaccountable.engine.Severity
import com.stayaccountable.engine.Word
import com.stayaccountable.engine.WordList

/**
 * Reads on-screen text and records words from the list. Only the few words around a match are sent,
 * cleaned by [com.stayaccountable.engine.Redact]. Apps in [SensitiveApps] or approved by a partner are not
 * read, nor are banking websites. Which app is in front, and for how long, is recorded either way.
 */
class MonitorService : AccessibilityService() {
    private lateinit var thread: HandlerThread
    private lateinit var worker: Handler
    private lateinit var baseWords: List<Word>
    private val adultSites by lazy { AdultSites(assets.open("adult-sites.bin").use { it.readBytes() }) }
    @Volatile private lateinit var matcher: Matcher
    private var weights: ListenerRegistration? = null
    private var pictureLevel: ListenerRegistration? = null
    @Volatile private var pictureSensitivity = Sensitivity.HIGH
    private val repeats = RepeatFilter()
    private val judge by lazy { Judge(applicationContext) }
    private val sessions = AppSessions()
    private var picture: Picture? = null
    /** The app and text of the screen last read, to go with a picture of it. Kept in memory only. */
    private var lastRead: Pair<String, List<String>>? = null
    private val imageJudge by lazy { ImageJudge(applicationContext) }
    private val pictureRepeats = RepeatFilter(windowMs = 5 * 60_000)

    // The built-in skip list plus this person's requests, kept up to date for whoever is signed in.
    @Volatile private var skips = SkipList(emptyList())
    private val pages = BrowserPages()
    private var approvalsFor: String? = null
    private var approvals: ListenerRegistration? = null

    // A screensaver is not something anyone is looking at, or time spent in an app.
    @Volatile private var dreaming = false

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != Intent.ACTION_SCREEN_OFF) dreaming = intent.action == Intent.ACTION_DREAMING_STARTED
            if (intent.action == Intent.ACTION_DREAMING_STOPPED) return
            worker.post {
                record()
                sessions.stop(System.currentTimeMillis())?.let(::recordSession)
                // The model holds a couple of hundred megabytes, so it is not kept while nobody is looking.
                judge.close()
                imageJudge.close()
            }
        }
    }

    /** What has been found on the screen in front, waiting a short while for the rest of it. */
    private class Open(val app: String, val site: String?, val label: String, val request: String?) {
        val entry = ScreenEntry()
        val at = System.currentTimeMillis()
        lateinit var visit: String
        // Uses of a word already put to the model, so each is judged once.
        val judged = HashSet<String>()
        /** A health or anatomy page has been seen in this entry. */
        var health = false
        // Words are placed on the sketch only from the first read; later ones may have scrolled.
        var read = false
    }

    private var open: Open? = null
    private val close = Runnable { record() }

    // On a timer rather than on events: a playing video sends none.
    private val look = object : Runnable {
        override fun run() {
            lookAtScreen()
            worker.postDelayed(this, LOOK_EVERY_MS)
        }
    }

    // One piece of screen text and the kinds of view it sits in.
    private class Seen(val text: String, val path: List<String>, val editable: Boolean, val box: Box?)

    // Reads are batched so scrolling stays smooth.
    @Volatile private var scheduled = false
    private val read = Runnable {
        scheduled = false
        readScreen()
    }

    override fun onServiceConnected() {
        baseWords = WordList.parse(assets.open("default.csv").bufferedReader().use { it.readText() })
        matcher = Matcher(baseWords)
        thread = HandlerThread("monitor").apply { start() }
        worker = Handler(thread.looper)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) picture = Picture(this) { worker.post(it) }
        connected = true
        registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
            addAction(Intent.ACTION_DREAMING_STARTED)
            addAction(Intent.ACTION_DREAMING_STOPPED)
        })
        Health.report(this)
        showStatus()
        worker.postDelayed(look, LOOK_EVERY_MS)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val app = event.packageName?.toString() ?: return
        if (app == packageName || app == SYSTEM_UI) return
        if (!scheduled) {
            scheduled = true
            worker.postDelayed(read, READ_DELAY_MS)
        }
    }

    private fun readScreen() {
        if (dreaming) return
        val uid = Repo.uid ?: return
        followApprovals(uid)
        // The window in front decides, not the last event: keyboards and overlays send events too.
        val root = rootInActiveWindow ?: return
        val app = root.packageName?.toString() ?: return
        if (app == packageName || app == SYSTEM_UI) return
        sessions.seen(app, System.currentTimeMillis())?.let(::recordSession)
        Health.alive(this)
        if (Health.watchOnly(this) || skips.skipsApp(app)) return
        if (onSkippedSite(app, root)) return
        val label = appLabel(app)
        suggestSkip(app, label)
        val started = SystemClock.elapsedRealtime()
        val seen = ArrayList<Seen>()
        val budget = intArrayOf(MAX_NODES)
        val boxes = ArrayList<Box>()
        collect(root, emptyList(), seen, budget, boxes)
        val millis = SystemClock.elapsedRealtime() - started
        // A browser read from a picture shows the tree only its toolbar, which is no sketch of the page.
        report(app, label, seen, MAX_NODES - budget[0], millis, if (pictured(app, seen)) emptyList() else boxes)
        readPicture(app, label, seen)
    }

    /**
     * A browser that keeps its page to itself is read from a picture, again every few seconds while it is
     * in front, because scrolling such a page sends no events.
     */
    private fun readPicture(app: String, label: String, tree: List<Seen>) {
        val reader = picture ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        if (!pictured(app, tree) || !getSystemService(PowerManager::class.java).isInteractive) return
        val started = SystemClock.elapsedRealtime()
        reader.read { blocks ->
            val seen = blocks.map { (text, box) -> Seen(text, listOf("android.webkit.WebView"), false, box?.let(::box)) }
            val words = seen.mapNotNull { node ->
                node.box?.let { it.copy(kind = Sketch.text(node.text.length, it.right - it.left, it.bottom - it.top, textLine)) }
            }
            report(app, label, seen, 0, SystemClock.elapsedRealtime() - started, words)
        }
        if (!scheduled) {
            scheduled = true
            worker.postDelayed(read, PICTURE_EVERY_MS)
        }
    }

    private fun pictured(app: String, tree: List<Seen>) =
        PictureRead.wanted(app, tree.any { node -> node.path.any { "WebView" in it } })

    private fun box(rect: Rect) = Box(rect.left, rect.top, rect.right, rect.bottom)

    /** How high a line of ordinary text is, in pixels. */
    private val textLine get() = (20 * resources.displayMetrics.density).toInt()

    private val screen: Pair<Int, Int>
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds.let { it.width() to it.height() }
        } else {
            resources.displayMetrics.let { it.widthPixels to it.heightPixels }
        }

    private fun sketch(boxes: List<Box>) = screen.let { (width, height) -> Sketch.encode(boxes, width, height) }

    /** Checks a picture of the screen for explicit images, in the apps whose text would be read. */
    private fun lookAtScreen() {
        val reader = picture ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || dreaming) return
        val uid = Repo.uid ?: return
        if (!getSystemService(PowerManager::class.java).isInteractive) return
        followApprovals(uid)
        val root = rootInActiveWindow ?: return
        val app = root.packageName?.toString() ?: return
        if (app == packageName || app == SYSTEM_UI) return
        if (Health.watchOnly(this) || skips.skipsApp(app) || onSkippedSite(app, root)) return
        reader.look { picture ->
            val pictures = ArrayList<Box>()
            if (BuildConfig.EACH_PICTURE) rootInActiveWindow?.let { pictureBoxes(it, pictures, intArrayOf(MAX_NODES)) }
            val seen = imageJudge.score(picture, pictures) ?: return@look
            // Anything the most sensitive level would flag is saved, so that changing level can re-judge it.
            if (ImageCheck.severity(seen, Sensitivity.HIGH) == null) return@look
            // A faint match counts only when the screen's own words back it up.
            val texts = lastRead?.takeIf { it.first == app }?.second.orEmpty()
            val words = Excerpt.readable(matcher, matcher.count(texts.joinToString("") { it + "\n" }).keys, texts)
            val supported = ImageCheck.supports(words.map { it.word })
            val score = if (ImageCheck.clothes(words)) ImageCheck.faint(seen) else seen
            val severity = ImageCheck.severity(score, Sensitivity.HIGH) ?: return@look
            val quiet = ImageCheck.severity(score, pictureSensitivity, supported) == null
            val site = siteOf(app, rootInActiveWindow)
            val current = open?.takeIf { it.app == app && it.site == site }
            // Alone, a picture starts an entry only now and then. Kept apart by severity, so a faint match
            // does not hide a sure one that follows it. Only that there was one is kept, never the picture.
            if (current == null && !pictureRepeats.allow("picture$severity$quiet", app, site)) return@look
            val into = current ?: start(app, site, appLabel(app)).also { new ->
                val seen = ArrayList<Seen>()
                val boxes = ArrayList<Box>()
                rootInActiveWindow?.let { collect(it, emptyList(), seen, intArrayOf(MAX_NODES), boxes) }
                if (!pictured(app, seen)) new.entry.sketch = sketch(boxes)
            }
            // The first picture on a screen other than the first keeps that screen's sketch too.
            val first = into.entry.sketch
            if (first != null && !into.entry.has("picture")) {
                val seen = ArrayList<Seen>()
                val boxes = ArrayList<Box>()
                rootInActiveWindow?.let { collect(it, emptyList(), seen, intArrayOf(MAX_NODES), boxes) }
                val here = sketch(boxes)
                if (!pictured(app, seen) && here != null && here != first) into.entry.screen(System.currentTimeMillis(), here, listOf("picture"))
            }
            into.entry.picture(severity, score.toDouble(), quiet, supported, PictureContext.line(texts) { judge.judge(it)?.score })
            keep(into)
        }
    }

    private fun start(app: String, site: String?, label: String): Open {
        record()
        worker.postDelayed(close, ENTRY_OPEN_MS)
        return Open(app, site, label, skips.holding(app, site)).also {
            it.visit = visitId(app, site, it.at)
            open = it
        }
    }

    /**
     * A random ID shared by screens of one visit, so the server can group them without comparing names.
     */
    private fun visitId(app: String, site: String?, at: Long): String {
        val prefs = getSharedPreferences("visits", MODE_PRIVATE)
        val key = "$app ${site.orEmpty()}"
        val saved = prefs.getString(key, null)?.split(' ')?.let { Visit(it[0], it[1].toLong()) }
        val visit = Visit.next(saved, at) { UUID.randomUUID().toString() }
        prefs.edit().apply {
            // Ended visits are dropped, so no list of sites builds up.
            for ((other, value) in prefs.all) if (at - (value as String).substringAfter(' ').toLong() >= Visit.GAP_MS) remove(other)
            putString(key, "${visit.id} ${visit.last}")
        }.apply()
        return visit.id
    }

    // The website is named so a partner can tell one page in a browser from another. Never the full address.
    private fun Open.fields() = entry.fields() + ("visit" to visit) + listOfNotNull(site?.let { "site" to it })

    /** Writes the screen's one entry. Recorded for the partner only: a prompt would tell the person what was caught. */
    private fun record() {
        worker.removeCallbacks(close)
        val done = open ?: return
        open = null
        if (!done.entry.worthRecording) return PendingEntry.clear(this)
        val fields = done.fields()
        val word = fields.getValue("word") as String
        val detail = fields - "word" - "severity"
        Repo.recordDetection(this, word, done.entry.severity, done.label, detail, done.request, done.at)
            ?.addOnFailureListener { Log.w(TAG, "Could not record a flag", it) }
        PendingEntry.clear(this)
    }

    /** An entry waits up to 30 seconds, so it is also kept on disk in case the app is killed first. */
    private fun keep(open: Open) {
        val uid = Repo.uid ?: return
        PendingEntry.save(this, uid, open.label, open.entry.severity, open.fields(), open.request, open.at)
    }

    private fun report(app: String, label: String, seen: List<Seen>, nodes: Int, millis: Long, boxes: List<Box>) {
        lastRead = app to seen.map { it.text }
        val screen = seen.joinToString("") { it.text + "\n" }
        val counted = matcher.count(screen)
        // A word only in a web address path or a random code is not on the page.
        val found = counted.filterKeys { it in Excerpt.readable(matcher, counted.keys, seen.map { node -> node.text }) }
        val site = siteOf(app, rootInActiveWindow)
        var current = open?.takeIf { it.app == app && it.site == site }
        // Every word is noted, so that the same ones do not start another entry for a minute.
        val adult = (site != null && adultSites.contains(site)) || AdultSites.notice(seen.map { it.text })
        val fresh = (found.keys.map { it.word } + listOfNotNull(AdultSites.WORD.takeIf { adult })).count { repeats.allow(it, app, site) } > 0
        if (current == null && fresh) {
            current = start(app, site, label)
            // So that a picture on the same screen lands in the same entry.
            worker.postDelayed({ lookAtScreen() }, FIRST_LOOK_MS)
        }
        val judged = ArrayList<String>()
        if (current != null) {
            val first = !current.read
            current.read = true
            if (current.entry.sketch == null) current.entry.sketch = sketch(boxes)
            // A later screen with something new on it keeps its own sketch, with the words placed on it.
            val here = if (!first && found.keys.any { !current.entry.has(it.word) }) sketch(boxes) else null
            val other = here != null && here != current.entry.sketch
            val added = ArrayList<String>()
            if (adult && !current.entry.has(AdultSites.WORD)) {
                current.entry.add(AdultSites.WORD, AdultSites.SEVERITY, AdultSites.SEVERITY, 1, mapOf("context" to AdultSites.CONTEXT))
            }
            // Scrolled down, an article loses its health words; on one website the entry remembers them.
            val healthScreen = Severity.isHealthPage(screen)
            if (healthScreen) current.health = true
            val health = healthScreen || (site != null && current.health)
            for ((word, times) in found) {
                val known = current.entry.has(word.word)
                if (known) {
                    current.entry.seen(word.word, times)
                    // A harmless first use, or one on a health page, must not speak for a later one.
                    if (!current.entry.opensTo(word.word, health)) continue
                }
                val described = describe(word.word, seen, place = first || (other && !known), current.judged) ?: if (known) continue else emptyMap()
                val detail = if (health) described + ("health" to true) else described
                judged += "${word.word}:${detail["context"]}:${detail["score"]}"
                // Explicit context makes it high and harmless context lowers it.
                val inContext = Severity.inContext(word.severity, detail["context"] as? String, word.word, detail["snippet"] as? String ?: "", word.chosen)
                val severity = Severity.onSite(inContext, site, word.chosen)
                if (known) current.entry.offer(word.word, severity, word.severity, detail)
                else {
                    current.entry.add(word.word, severity, word.severity, times, detail)
                    added += word.word
                }
            }
            if (other) current.entry.screen(System.currentTimeMillis(), here!!, added)
            if (current.entry.worthRecording) keep(current)
        }
        Tuning.record(this, label, screen, found.keys.map { it.word } + judged, nodes, millis)
    }

    private fun followApprovals(uid: String) {
        if (uid == approvalsFor) return
        approvals?.remove()
        skips = SkipList(emptyList())
        weights?.remove()
        weights = null
        pictureLevel?.remove()
        pictureSensitivity = Sensitivity.HIGH
        matcher = Matcher(baseWords)
        approvalsFor = uid
        PendingEntry.recover(this, uid)
        approvals = Repo.watchAllowed(uid) { list ->
            skips = SkipList(list.map { SkipRequest(it.id, it.target, it.site, it.approved, it.ended, it.withdrawn) })
        }
        weights = Repo.watchWords(uid) { matcher = Matcher(WordList.apply(baseWords, it)) }
        pictureLevel = Repo.watchPictureLevel(uid) { pictureSensitivity = it }
    }

    private fun onSkippedSite(app: String, root: AccessibilityNodeInfo): Boolean {
        val id = Sites.addressBar(app) ?: return false
        val bar = root.findAccessibilityNodeInfosByViewId(id).firstOrNull { it.isVisibleToUser }
        pages.see(app, bar?.text?.toString(), typing = bar?.isFocused == true)
        return siteOf(app, root)?.let { skips.skipsSite(it) } == true
    }

    /** The site in front: a home-screen web app's own address, or else what the address bar last showed. */
    private fun siteOf(app: String, root: AccessibilityNodeInfo?): String? {
        val id = Sites.addressBar(app) ?: return null
        val shown = root?.findAccessibilityNodeInfosByViewId(id)?.any { it.isVisibleToUser } == true
        val title = root?.window?.title?.toString()
        return Sites.webApp(title, shown, webApps(app)) ?: pages.site(app)
    }

    // Read again now and then, so one added while monitoring runs is picked up.
    private var installed: List<Pair<String, WebApp>> = emptyList()
    private var installedAt = 0L

    private fun webApps(browser: String): List<WebApp> {
        val now = SystemClock.elapsedRealtime()
        if (installedAt == 0L || now - installedAt > WEB_APPS_FRESH_MS) {
            installedAt = now
            val launchable = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            installed = packageManager.queryIntentActivities(launchable, 0)
                .map { it.activityInfo.packageName }.distinct()
                .filter { ".webapk" in it }
                .mapNotNull { name ->
                    runCatching {
                        val info = packageManager.getApplicationInfo(name, PackageManager.GET_META_DATA)
                        val data = info.metaData ?: return@runCatching null
                        val url = data.getString("org.chromium.webapk.shell_apk.startUrl") ?: return@runCatching null
                        val host = data.getString("org.chromium.webapk.shell_apk.runtimeHost").orEmpty()
                        host to WebApp(packageManager.getApplicationLabel(info).toString(), url)
                    }.getOrNull()
                }
            Log.i(TAG, "Home-screen web apps known: ${installed.size}")
        }
        return installed.filter { it.first == browser }.map { it.second }
    }

    /** Once per app or site that sounds like a bank or wallet, offers to ask the partner to skip it. */
    private fun suggestSkip(app: String, label: String) {
        val site = pages.site(app)
        val target = site ?: app
        val name = site ?: label
        if (!Finance.looksLike(name) && (site != null || !Finance.looksLike(app))) return
        if (skips.holding(app, site) != null || (site == null && !SensitiveApps.mayBeRequested(app))) return
        val seen = getSharedPreferences("suggested", MODE_PRIVATE)
        if (seen.contains(target)) return
        // Kept so the skip screen can offer it too, until it is asked for or dismissed.
        seen.edit().putString(target, "${if (site != null) "site" else "app"}|$name").apply()
        val ask = Intent(this, PhoneActivity::class.java)
            .putExtra(PhoneActivity.SUGGEST_TARGET, target)
            .putExtra(PhoneActivity.SUGGEST_NAME, name)
            .putExtra(PhoneActivity.SUGGEST_SITE, site != null)
        if (!Health.notificationsOn(this)) return
        try {
            NotificationManagerCompat.from(this).notify(
                target.hashCode(),
                NotificationCompat.Builder(this, App.CHANNEL_SUGGEST)
                    .setSmallIcon(R.drawable.ic_shield)
                    .setContentTitle(getString(R.string.suggest_title, name))
                    .setContentText(getString(R.string.suggest_body))
                    .setAutoCancel(true)
                    .setContentIntent(PendingIntent.getActivity(this, target.hashCode(), ask, PendingIntent.FLAG_IMMUTABLE))
                    .build(),
            )
        } catch (e: SecurityException) {
            Log.w(TAG, "Notification permission was withdrawn", e)
        }
    }

    private fun recordSession(session: AppSession) {
        Repo.recordUsage(this, appLabel(session.app), session.from, session.to)
    }

    /**
     * The words around a match, where it sat, and what the on-phone model makes of it: the most explicit
     * of the first few uses not judged yet. Null when there is none.
     */
    private fun describe(word: String, seen: List<Seen>, place: Boolean, done: MutableSet<String>): Map<String, Any>? {
        var best: Map<String, Any>? = null
        var tried = 0
        for (node in seen) {
            val excerpt = Excerpt.around(matcher, word, node.text) ?: continue
            if (!done.add("$word\n$excerpt")) continue
            val detail = mutableMapOf<String, Any>("snippet" to excerpt, "where" to Trail.of(node.path, node.editable))
            val (width, height) = screen
            if (place) node.box?.let { Sketch.spot(it, width, height) }?.let { detail["spot"] = it }
            val judgment = judge.judge(excerpt) ?: return best ?: detail
            detail["context"] = judgment.label
            detail["score"] = judgment.score.toDouble()
            if (best == null || judgment.score > best["score"] as Double) best = detail
            if (judgment.label == "likely" || ++tried == USES_JUDGED) break
        }
        return best
    }

    private fun collect(node: AccessibilityNodeInfo, above: List<String>, out: MutableList<Seen>, budget: IntArray, boxes: MutableList<Box>) {
        if (budget[0]-- <= 0 || !node.isVisibleToUser) return
        if (node.isPassword) return
        val path = above + node.className?.toString().orEmpty()
        val box = box(Rect().also(node::getBoundsInScreen))
        val (width, height) = screen
        Sketch.what(
            path.last(), node.isEditable, node.isClickable, node.childCount == 0, node.text?.length ?: 0,
            !node.contentDescription.isNullOrEmpty(), box, width, height, textLine,
        )?.let { boxes.add(box.copy(kind = it)) }
        node.text?.let { out.add(Seen(it.toString(), path, node.isEditable, box)) }
        // A label that only repeats the text would count every word twice.
        node.contentDescription?.toString()?.let { if (it != node.text?.toString()) out.add(Seen(it, path, node.isEditable, box)) }
        for (i in 0 until node.childCount) node.getChild(i)?.let { collect(it, path, out, budget, boxes) }
    }

    private fun pictureBoxes(node: AccessibilityNodeInfo, out: MutableList<Box>, budget: IntArray) {
        if (budget[0]-- <= 0 || !node.isVisibleToUser) return
        if (node.className?.toString()?.let { it.endsWith("Image") || it.endsWith("ImageView") } == true) {
            out.add(box(Rect().also(node::getBoundsInScreen)))
        }
        for (i in 0 until node.childCount) node.getChild(i)?.let { pictureBoxes(it, out, budget) }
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
        unregisterReceiver(screenOff)
        sessions.stop(System.currentTimeMillis())?.let(::recordSession)
        approvals?.remove()
        approvalsFor = null
        NotificationManagerCompat.from(this).cancel(NOTIFICATION_STATUS)
        val context = applicationContext
        Handler(Looper.getMainLooper()).postDelayed({ Health.report(context) }, RECHECK_DELAY_MS)
        worker.removeCallbacks(look)
        worker.post {
            record()
            judge.close()
            imageJudge.close()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) picture?.close()
        }
        thread.quitSafely()
        return super.onUnbind(intent)
    }

    override fun onInterrupt() = Unit

    companion object {
        @Volatile var connected = false
            private set
        val processStart = SystemClock.elapsedRealtime()

        private const val TAG = "MonitorService"
        private const val SYSTEM_UI = "com.android.systemui"
        private const val READ_DELAY_MS = 700L
        private const val USES_JUDGED = 3
        private const val MAX_NODES = 3000
        private const val PICTURE_EVERY_MS = 4000L
        private const val LOOK_EVERY_MS = 10_000L
        private const val WEB_APPS_FRESH_MS = 60_000L
        private const val ENTRY_OPEN_MS = 30_000L
        private const val FIRST_LOOK_MS = 1500L
        private const val RECHECK_DELAY_MS = 4000L
        private const val NOTIFICATION_STATUS = 2
    }
}
