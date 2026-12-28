package com.example.stayaccountable.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import com.example.stayaccountable.monitor.Judge
import com.stayaccountable.engine.Severity
import java.io.File
import kotlin.concurrent.thread

/**
 * Debug builds only: scores spec/eval/context-cases.tsv with the real model on the device.
 * `adb shell am broadcast -n com.example.stayaccountable/.debug.ContextEvalReceiver`, then `adb logcat -s ContextEval`.
 * If the app's files folder holds `eval-private.tsv` (group, listed level, text), only counts are printed
 * for it, never the text.
 */
class ContextEvalReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        val app = context.applicationContext
        thread {
            val judge = Judge(app)
            val started = SystemClock.elapsedRealtime()
            judge.judge("warm up")
            Log.i("ContextEval", "load ${SystemClock.elapsedRealtime() - started} ms")
            for (line in app.assets.open("context-cases.tsv").bufferedReader().readLines()) {
                val (expected, text) = line.split('\t')
                val before = SystemClock.elapsedRealtime()
                val judgment = judge.judge(text)
                Log.i("ContextEval", "$expected\t${judgment?.label}\t${judgment?.score}\t${SystemClock.elapsedRealtime() - before}\t$text")
            }
            val private = File(app.filesDir, "eval-private.tsv")
            if (private.exists()) counts(judge, private)
            Log.i("ContextEval", "done")
            judge.close()
            result.finish()
        }
    }

    private fun counts(judge: Judge, file: File) {
        val labels = sortedMapOf<String, Int>()
        val started = SystemClock.elapsedRealtime()
        var lines = 0
        for (line in file.readLines()) {
            val (group, listed, text) = line.split('\t', limit = 3)
            val label = judge.judge(text)?.label
            val level = Severity.inContext(listed.toInt(), label)
            for (key in listOf("$group total", "$group $label", "$group high before".takeIf { listed.toInt() >= 8 },
                "$group high after".takeIf { level >= 8 })) {
                if (key != null) labels[key] = (labels[key] ?: 0) + 1
            }
            lines++
        }
        Log.i("ContextEval", "private $labels, ${(SystemClock.elapsedRealtime() - started) / maxOf(1, lines)} ms each")
    }
}
