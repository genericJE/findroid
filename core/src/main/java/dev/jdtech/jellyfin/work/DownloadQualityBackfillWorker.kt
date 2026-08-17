package dev.jdtech.jellyfin.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.utils.readDownloadedQuality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Fills in the quality of copies downloaded before it was being recorded, by reading the files.
 *
 * A copy whose file has since been removed simply stays blank; there is nothing honest to put
 * there, and leaving it null means a later run will try again if the file comes back.
 */
@HiltWorker
class DownloadQualityBackfillWorker
@AssistedInject
constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val database: ServerDatabaseDao,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result =
        withContext(Dispatchers.IO) {
            try {
                val pending = database.getSourcesWithoutDownloadQuality()
                if (pending.isEmpty()) return@withContext Result.success()

                var filled = 0
                for (source in pending) {
                    readDownloadedQuality(source.path)?.let { quality ->
                        database.setSourceDownloadQuality(source.id, quality)
                        filled++
                    }
                }
                Timber.d("Backfilled the quality of $filled of ${pending.size} downloads")
                Result.success()
            } catch (e: Exception) {
                Timber.e(e, "Could not backfill download qualities")
                Result.failure()
            }
        }

    companion object {
        const val WORK_NAME = "downloadQualityBackfill"
    }
}
