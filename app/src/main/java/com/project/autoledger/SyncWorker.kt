package com.project.autoledger

import android.content.Context
import androidx.work.*

class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result = when (SyncEngine.run(applicationContext)) {
        is SyncResult.Ok -> Result.success()
        is SyncResult.NotSignedIn -> Result.success()   // 로그인하면 다시 실행됨
        is SyncResult.Fail -> if (runAttemptCount >= 5) Result.failure() else Result.retry()
    }

    companion object {
        fun enqueue(ctx: Context) {
            val req = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                ).build()
            WorkManager.getInstance(ctx)
                .enqueueUniqueWork("sync", ExistingWorkPolicy.APPEND_OR_REPLACE, req)
        }
    }
}