package com.example.stayaccountable.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import com.example.stayaccountable.monitor.Judge
import kotlin.concurrent.thread

/**
 * Debug builds only: scores spec/eval/context-cases.tsv with the real model on the device.
 * `adb shell am broadcast -n com.example.stayaccountable/.debug.ContextEvalReceiver`, then `adb logcat -s ContextEval`.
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
            Log.i("ContextEval", "done")
            judge.close()
            result.finish()
        }
    }
}
