package dev.violet.music.core.update

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import dagger.hilt.android.AndroidEntryPoint
import dev.violet.music.core.data.SettingsRepository
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Checks for a new release once a day, and after the app is opened following a long pause. */
@AndroidEntryPoint
class UpdateJobService : JobService() {
    @Inject lateinit var updater: AppUpdater
    @Inject lateinit var settings: SettingsRepository
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val work = mutableMapOf<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        work[params.jobId] = scope.launch {
            val again = settings.autoUpdate.first() && updater.update(UpdateRequest.BACKGROUND)
            jobFinished(params, again)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work.remove(params.jobId)?.cancel()
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val DAILY = 41
        private const val NOW = 42

        fun schedule(context: Context, now: Boolean) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            // Scheduling again would restart the day, so an app opened often would never check.
            if (scheduler.getPendingJob(DAILY) == null)
                scheduler.schedule(job(context, DAILY).setPeriodic(TimeUnit.DAYS.toMillis(1)).build())
            if (now && scheduler.getPendingJob(NOW) == null) scheduler.schedule(job(context, NOW).build())
        }

        fun cancel(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            scheduler.cancel(DAILY)
            scheduler.cancel(NOW)
        }

        private fun job(context: Context, id: Int) =
            JobInfo.Builder(id, ComponentName(context, UpdateJobService::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_NOT_ROAMING)
                .setBackoffCriteria(TimeUnit.MINUTES.toMillis(30), JobInfo.BACKOFF_POLICY_LINEAR)
                .setPersisted(true)
    }
}
