package dev.jdtech.jellyfin.utils

import dev.jdtech.jellyfin.models.DownloadQuality
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidSource
import dev.jdtech.jellyfin.models.UiText

interface Downloader {
    suspend fun downloadItem(
        item: FindroidItem,
        sourceId: String,
        storageIndex: Int = 0,
        quality: DownloadQuality = DownloadQuality.ORIGINAL,
    ): Pair<Long, UiText?>

    suspend fun cancelDownload(item: FindroidItem, downloadId: Long)

    suspend fun deleteItem(item: FindroidItem, source: FindroidSource)

    suspend fun getProgress(downloadId: Long?): Pair<Int, Int>

    /**
     * Like [getProgress], but `null` means DownloadManager has no row for [downloadId] — it does
     * NOT mean the download failed. [getProgress] reports both as `STATUS_FAILED`, which makes a
     * download the user cleared from the notification shade indistinguishable from a real failure.
     */
    suspend fun getDownloadInfo(downloadId: Long): DownloadInfo?
}

/**
 * [progress] is 0..100, or -1 while the total size is still unknown. [reason] is DownloadManager's
 * COLUMN_REASON, which only means anything for a failed or paused download.
 */
data class DownloadInfo(
    val status: Int,
    val progress: Int,
    val reason: Int = 0,
    /**
     * Bytes fetched so far. A transcode is generated on the fly and served without a
     * Content-Length, so this is the only progress signal that exists for one.
     */
    val bytesDownloaded: Long = 0,
)
