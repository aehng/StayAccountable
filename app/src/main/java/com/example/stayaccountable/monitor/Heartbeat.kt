package com.example.stayaccountable.monitor

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** Checks in with the backend. When these stop, the server tells the partner. */
class Heartbeat(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        Health.report(applicationContext)
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "heartbeat",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<Heartbeat>(15, TimeUnit.MINUTES).build(),
            )
        }
    }
}
