package dev.jdtech.jellyfin.utils

import android.media.MediaMetadataRetriever
import java.io.File
import timber.log.Timber

/**
 * Reads what a downloaded file actually is, rather than what was asked for.
 *
 * These differ often enough to matter: the server drops below the requested ceiling when it judges
 * the bitrate too low to carry it, so a copy fetched at the 720p tier can be 640 lines on wide
 * content. Reading the file is also the only way to say anything about a copy downloaded before the
 * quality was recorded at all.
 *
 * Returns null when the file is missing or unreadable, in which case there is nothing honest to
 * show and the badge stays off.
 */
fun readDownloadedQuality(path: String): String? {
    val file = File(path)
    if (!file.exists() || file.length() == 0L) return null

    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(path)
        val height =
            retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull()
        val bitrate =
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull()
        if (height == null || height <= 0) null else formatQuality(height, bitrate)
    } catch (e: Exception) {
        Timber.e(e, "Could not read the quality of a downloaded file")
        null
    } finally {
        try {
            retriever.release()
        } catch (_: Exception) {}
    }
}

/** e.g. "1080p - 8.4 Mbps", or just "1080p" when the container does not report a bitrate. */
private fun formatQuality(height: Int, bitrate: Int?): String {
    val resolution = "${height}p"
    if (bitrate == null || bitrate <= 0) return resolution
    val rate =
        if (bitrate < 1_000_000) {
            "${bitrate / 1_000} kbps"
        } else {
            val mbps = bitrate / 1_000_000.0
            if (mbps < 10) "%.1f Mbps".format(mbps) else "%.0f Mbps".format(mbps)
        }
    return "$resolution - $rate"
}
