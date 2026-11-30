package com.hisabpro.app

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
import com.google.android.gms.auth.api.signin.GoogleSignIn
import java.io.IOException
import java.util.concurrent.TimeUnit

class DriveAutoBackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        if (GoogleSignIn.getLastSignedInAccount(applicationContext) == null) return Result.success()
        return try {
            val db = HisabDatabase(applicationContext)
            try {
                DriveBackup.upload(applicationContext, db.backupJson())
            } finally {
                db.close()
            }
            Result.success()
        } catch (e: IOException) {
            Result.retry()
        } catch (e: Exception) {
            // Google authorization errors require the user to reconnect the account.
            Result.failure()
        }
    }
}

object DriveBackupScheduler {
    private const val PERIODIC_NAME = "hisabpro-daily-drive-backup"
    private const val CHANGE_NAME = "hisabpro-drive-backup-after-change"

    private fun constraints() = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    fun ensureDailyBackup(context: Context) {
        val request = PeriodicWorkRequestBuilder<DriveAutoBackupWorker>(24, TimeUnit.HOURS)
            .setConstraints(constraints())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_NAME, ExistingPeriodicWorkPolicy.KEEP, request
        )
    }

    fun enqueueAfterChange(context: Context) {
        ensureDailyBackup(context)
        val request = OneTimeWorkRequestBuilder<DriveAutoBackupWorker>()
            .setInitialDelay(30, TimeUnit.SECONDS)
            .setConstraints(constraints())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            CHANGE_NAME, ExistingWorkPolicy.REPLACE, request
        )
    }
}
