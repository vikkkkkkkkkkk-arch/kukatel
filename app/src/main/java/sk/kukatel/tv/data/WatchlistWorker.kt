package sk.kukatel.tv.data

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WatchlistEntryPoint {
    fun watchlist(): WatchlistRepository
    fun notifier(): Notifier
}

/** Periodically checks followed titles for new episodes or newly available sources. */
class WatchlistWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        // A plain worker with an entry point avoids the extra hilt-work dependency and custom WorkManager init.
        val ep = EntryPointAccessors.fromApplication(applicationContext, WatchlistEntryPoint::class.java)
        ep.watchlist().check().forEach { ep.notifier().notify(it) }
        return Result.success()
    }

    companion object {
        private const val NAME = "watchlist-check"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<WatchlistWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            // KEEP: re-scheduling on every app start must not reset the timer.
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)        }
    }
}
