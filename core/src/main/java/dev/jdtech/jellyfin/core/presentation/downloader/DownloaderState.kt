package dev.jdtech.jellyfin.core.presentation.downloader

import android.app.DownloadManager
import dev.jdtech.jellyfin.models.UiText

data class DownloaderState(
    val status: Int = 0,
    val progress: Float = 0f,
    val errorText: UiText? = null,
) {
    /**
     * Really means "keep the downloader card mounted". STATUS_FAILED is in here because the card
     * carries the error text and the retry button, and STATUS_PAUSED because a paused download
     * holds up the whole sequential queue and so has to stay visible and cancellable.
     */
    val isDownloading: Boolean
        get() =
            status in
                arrayOf(
                    DownloadManager.STATUS_PENDING,
                    DownloadManager.STATUS_RUNNING,
                    DownloadManager.STATUS_PAUSED,
                    DownloadManager.STATUS_FAILED,
                )
}
