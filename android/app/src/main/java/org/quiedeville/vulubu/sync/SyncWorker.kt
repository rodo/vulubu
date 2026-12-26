package org.quiedeville.vulubu.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.IOException
import java.util.concurrent.TimeUnit
import org.quiedeville.vulubu.VulubuApp

/** Runs a [Syncer] when the network is there (FIC-6). */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as VulubuApp).container
        if (!container.tokens.isLoggedIn.value) return Result.success()
        return try {
            container.syncer.sync()
            Result.success()
        } catch (e: IOException) {
            Result.retry()
        } catch (e: retrofit2.HttpException) {
            if (e.code() == 401) Result.failure() else Result.retry()
        }
    }
}

object SyncScheduler {
    private const val NOW = "sync-now"
    private const val PERIODIC = "sync-periodic"

    private val network = Constraints.Builder().setRequiredNetworkType(
        NetworkType.CONNECTED
    ).build()

    /** After a local write, or when the user pulls to refresh. */
    fun requestNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(network)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, request)
    }

    /** Pulls the changes made on the user's other devices. */
    fun schedulePeriodic(context: Context) {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(
            6,
            TimeUnit.HOURS
        ).setConstraints(network).build()
        WorkManager.getInstance(
            context
        ).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(NOW)
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
    }
}
