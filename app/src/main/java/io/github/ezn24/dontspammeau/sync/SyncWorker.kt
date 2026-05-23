package io.github.ezn24.dontspammeau.sync

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import io.github.ezn24.dontspammeau.data.CallRepository

class SyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        Log.d("SyncWorker", "Periodic background sync started...")
        val repository = CallRepository(applicationContext)
        
        return try {
            val count = repository.syncLatestSpamData()
            Log.d("SyncWorker", "Background sync completed successfully. Cached $count spam numbers.")
            Result.success()
        } catch (e: Exception) {
            Log.e("SyncWorker", "Background sync failed: ${e.message}", e)
            if (runAttemptCount < 3) {
                Log.d("SyncWorker", "Sync attempt $runAttemptCount failed, retrying...")
                Result.retry()
            } else {
                Result.failure()
            }
        }
    }
}
