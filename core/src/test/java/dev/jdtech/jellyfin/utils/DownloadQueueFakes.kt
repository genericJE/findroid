package dev.jdtech.jellyfin.utils

import dev.jdtech.jellyfin.models.DownloadQuality
import dev.jdtech.jellyfin.models.FindroidChapter
import dev.jdtech.jellyfin.models.FindroidImages
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidSource
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.models.UiText
import java.util.UUID

/** Minimal item; the queue only ever reads its id and name. */
data class TestItem(
    override val id: UUID = UUID.randomUUID(),
    override val name: String = "Episode",
) : FindroidItem {
    override val originalTitle: String? = null
    override val overview: String = ""
    override val played: Boolean = false
    override val favorite: Boolean = false
    override val canPlay: Boolean = true
    override val canDownload: Boolean = true
    override val sources: List<FindroidSource> = emptyList()
    override val runtimeTicks: Long = 0
    override val playbackPositionTicks: Long = 0
    override val unplayedItemCount: Int? = null
    override val images: FindroidImages = FindroidImages()
    override val chapters: List<FindroidChapter> = emptyList()
}

fun request(item: TestItem, quality: DownloadQuality = DownloadQuality.ORIGINAL) =
    DownloadRequest(item = item, sourceId = "source-${item.id}", quality = quality)

/** Records what the queue asked of it, and lets a test steer each download's outcome. */
class FakeDownloader : Downloader {
    /** Item ids in the order downloadItem was called for them. */
    val started = mutableListOf<UUID>()

    /** Item ids the queue asked to cancel. */
    val cancelled = mutableListOf<UUID>()

    /** How many downloads were in flight at once, at the high-water mark. */
    var peakConcurrent = 0
        private set

    private var inFlight = 0
    private var nextDownloadId = 1L

    /** Per item id: the sequence of statuses getDownloadInfo will report, then the last repeats. */
    val statuses = mutableMapOf<UUID, MutableList<DownloadInfo>>()

    /** Item ids whose downloadItem call should report a failure to start. */
    val failToStart = mutableSetOf<UUID>()

    private val idToItem = mutableMapOf<Long, UUID>()

    override suspend fun downloadItem(
        item: FindroidItem,
        sourceId: String,
        storageIndex: Int,
        quality: DownloadQuality,
    ): Pair<Long, UiText?> {
        started += item.id
        inFlight++
        if (inFlight > peakConcurrent) peakConcurrent = inFlight
        if (item.id in failToStart) {
            inFlight--
            return Pair(-1L, null)
        }
        val id = nextDownloadId++
        idToItem[id] = item.id
        return Pair(id, null)
    }

    override suspend fun cancelDownload(item: FindroidItem, downloadId: Long) {
        cancelled += item.id
    }

    override suspend fun deleteItem(item: FindroidItem, source: FindroidSource) = Unit

    override suspend fun getProgress(downloadId: Long?): Pair<Int, Int> = Pair(0, 0)

    override suspend fun getDownloadInfo(downloadId: Long): DownloadInfo? {
        val itemId = idToItem[downloadId] ?: return null
        val queued = statuses[itemId]
        val info =
            when {
                queued == null -> succeeded()
                queued.size > 1 -> queued.removeAt(0)
                else -> queued.first()
            }
        if (info.status == android.app.DownloadManager.STATUS_SUCCESSFUL || info.status == FAILED) {
            inFlight = (inFlight - 1).coerceAtLeast(0)
        }
        return info
    }

    companion object {
        const val FAILED = android.app.DownloadManager.STATUS_FAILED
        const val RUNNING = android.app.DownloadManager.STATUS_RUNNING

        fun succeeded() =
            DownloadInfo(android.app.DownloadManager.STATUS_SUCCESSFUL, 100)

        fun running(progress: Int = 10) = DownloadInfo(RUNNING, progress)

        fun failed(reason: Int) = DownloadInfo(FAILED, -1, reason)
    }
}

/** In-memory stand-in for the two database facts the queue needs. */
class FakeDownloadedSources(
    private val downloaded: MutableSet<Pair<UUID, String>> = mutableSetOf(),
    private val downloadIds: MutableMap<Pair<UUID, String>, Long> = mutableMapOf(),
) : DownloadedSources {
    var downloadIdLookups = 0
        private set

    fun markDownloaded(itemId: UUID, sourceId: String) {
        downloaded += itemId to sourceId
    }

    fun recordDownloadId(itemId: UUID, sourceId: String, id: Long) {
        downloadIds[itemId to sourceId] = id
    }

    override suspend fun isDownloaded(itemId: UUID, sourceId: String) =
        (itemId to sourceId) in downloaded

    override suspend fun downloadIdFor(itemId: UUID, sourceId: String): Long? {
        downloadIdLookups++
        return downloadIds[itemId to sourceId]
    }
}
