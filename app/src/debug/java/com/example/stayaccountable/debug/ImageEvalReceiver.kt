package com.example.stayaccountable.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.BatteryManager
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.example.stayaccountable.monitor.ImageJudge
import java.io.File
import kotlin.concurrent.thread
import kotlin.random.Random

/**
 * Debug builds only: speed and battery of the picture model on this device.
 * `adb shell am broadcast -n com.example.stayaccountable/.debug.ImageEvalReceiver`, then `adb logcat -s ImageEval`.
 * Pictures in the app's files/eval-images are scored too, to compare with the same model on a computer.
 */
class ImageEvalReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        val app = context.applicationContext
        val seconds = intent.getIntExtra("seconds", 0)
        val awake = app.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "stayaccountable:eval")
        awake.acquire((seconds * 2 + 120) * 1000L)
        result.finish()
        thread {
            try {
                measure(app, seconds)
            } finally {
                awake.release()
            }
        }
    }

    private fun measure(app: Context, seconds: Int) {
        val judge = ImageJudge(app)
        // A screen-sized picture of noise, so shrinking it costs what a real screen does.
        val random = Random(1)
        val screen = android.graphics.Bitmap.createBitmap(
            IntArray(1080 * 2280) { random.nextInt() or (255 shl 24) }, 1080, 2280, android.graphics.Bitmap.Config.ARGB_8888,
        )
        var started = SystemClock.elapsedRealtime()
        judge.score(screen)
        Log.i(TAG, "first check with load ${SystemClock.elapsedRealtime() - started} ms")
        val times = (1..30).map {
            started = SystemClock.elapsedRealtime()
            judge.score(screen)
            SystemClock.elapsedRealtime() - started
        }.sorted()
        Log.i(TAG, "one screen: median ${times[15]} ms, slowest ${times.last()} ms")

        File(app.filesDir, "eval-images").listFiles()?.sorted()?.forEach { file ->
            val picture = BitmapFactory.decodeFile(file.path) ?: return@forEach
            Log.i(TAG, "score\t${file.name}\t${judge.score(picture)}")
        }

        if (seconds > 0) {
            val battery = app.getSystemService(BatteryManager::class.java)
            // Draws the same length twice, resting and then checking without a pause; the difference is the model.
            fun drain(work: () -> Unit): Pair<Double, Int> {
                val end = SystemClock.elapsedRealtime() + seconds * 1000
                val readings = mutableListOf<Int>()
                var count = 0
                var next = 0L
                while (SystemClock.elapsedRealtime() < end) {
                    work()
                    count++
                    if (SystemClock.elapsedRealtime() >= next) {
                        readings += battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
                        next = SystemClock.elapsedRealtime() + 1000
                    }
                }
                return readings.average() to count
            }
            val (rest, _) = drain { Thread.sleep(200) }
            val (busy, checks) = drain { judge.score(screen) }
            Log.i(TAG, "current resting $rest, checking $busy, $checks checks in $seconds s")
        }
        judge.close()
        Log.i(TAG, "done")
    }

    private companion object {
        const val TAG = "ImageEval"
    }
}
