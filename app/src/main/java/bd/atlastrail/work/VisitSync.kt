package bd.atlastrail.work

import android.content.Context
import androidx.work.*
import bd.atlastrail.data.*
import bd.atlastrail.domain.TrailRules
import java.io.IOException
import java.util.concurrent.TimeUnit

object VisitSchedule {
    const val TAG = "atlas-visit"
    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    fun enqueue(context: Context, id: String) {
        val request = OneTimeWorkRequestBuilder<VisitWorker>()
            .setInputData(workDataOf("visit_id" to id)).setConstraints(online)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS).addTag(TAG).build()
        WorkManager.getInstance(context).enqueueUniqueWork("visit-$id", ExistingWorkPolicy.KEEP, request)
    }
    fun recover(context: Context) {
        val manager = WorkManager.getInstance(context)
        manager.enqueueUniqueWork("recover-visits-now", ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<RecoveryWorker>().build())
        manager.enqueueUniquePeriodicWork("recover-visits-periodic", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<RecoveryWorker>(15, TimeUnit.MINUTES).build())
    }
}

class RecoveryWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        TrailStore.open(applicationContext).outstanding().forEach { VisitSchedule.enqueue(applicationContext, it) }
        return Result.success()
    }
}

class VisitWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val id = inputData.getString("visit_id") ?: return Result.failure()
        val store = TrailStore.open(applicationContext)
        val row = store.visit(id) ?: return Result.success()
        if (TrailRules.isTerminal(row.status)) return Result.success()
        var job = row.jobId
        try {
            if (job == null) {
                val accepted = LandmarkApi.submitVisit(row)
                job = accepted.id
                store.updateVisit(id, job, "pending")
            }
            val reply = LandmarkApi.poll(job)
            return when(reply.status) {
                "pending" -> Result.retry()
                "done" -> {
                    if (reply.distance == null) { store.updateVisit(id, job, "failed", error = "Server returned no distance"); Result.failure() }
                    else {
                        store.updateVisit(id, job, "done", reply.distance)
                        runCatching { store.refreshLandmarks() }
                        Result.success()
                    }
                }
                "failed" -> { store.updateVisit(id, job, "failed", error = reply.error ?: "Visit failed"); Result.failure() }
                else -> { store.updateVisit(id, job, "failed", error = "Unknown job state"); Result.failure() }
            }
        } catch (e: ApiException) {
            if (TrailRules.retryableHttp(e.code)) return Result.retry()
            store.updateVisit(id, job, "failed", error = e.message)
            return Result.failure()
        } catch (e: IOException) {
            return Result.retry()
        } catch (e: Exception) {
            store.updateVisit(id, job, "failed", error = e.message ?: "Unexpected response")
            return Result.failure()
        }
    }
}
