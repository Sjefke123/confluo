package nl.confluo.app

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
import androidx.work.workDataOf
import nl.confluo.core.ConfluoDb
import java.util.concurrent.TimeUnit

private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        MailRepo(applicationContext).syncAll(notify = true)
        return Result.success()
    }

    companion object {
        /** 0 minutes means only manual synchronisation. */
        fun schedule(context: Context, minutes: Int) {
            val work = WorkManager.getInstance(context)
            if (minutes <= 0) {
                work.cancelUniqueWork("sync")
                return
            }
            val request = PeriodicWorkRequestBuilder<SyncWorker>(minutes.coerceAtLeast(15).toLong(), TimeUnit.MINUTES).setConstraints(online).build()
            work.enqueueUniquePeriodicWork("sync", ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}

class SendWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val store = ConfluoDb.get(applicationContext).store()
        val draft = store.draft(inputData.getLong("draft", 0)) ?: return Result.success()
        if (draft.scheduledAt == 0L) return Result.success()
        return try {
            MailRepo(applicationContext).send(draft)
            Result.success()
        } catch (e: Exception) {
            // The SMTP server may already have accepted the mail when an error follows, so never resend automatically.
            store.save(draft.copy(scheduledAt = 0, error = "Gepland verzenden mislukt: ${e.message}"))
            Result.failure()
        }
    }

    companion object {
        fun schedule(context: Context, draftId: Long, at: Long) {
            val request = OneTimeWorkRequestBuilder<SendWorker>()
                .setInputData(workDataOf("draft" to draftId))
                .setInitialDelay((at - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .setConstraints(online)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("send-$draftId", ExistingWorkPolicy.REPLACE, request)
        }

        fun cancel(context: Context, draftId: Long) {
            WorkManager.getInstance(context).cancelUniqueWork("send-$draftId")
        }
    }
}
