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
        val width =
            retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull()
        val bitrate =
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull()
        if (height == null || height <= 0) null else formatQuality(width, height, bitrate)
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
private fun formatQuality(width: Int?, height: Int, bitrate: Int?): String {
    val resolution = resolutionName(width, height)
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

/**
 * Names a resolution by the tier it belongs to, judged on width first.
 *
 * Naming by height alone understates anything that is not 16:9, and most film and prestige TV is
 * not: a 2.39:1 picture downloaded at the 1440p tier is 2560x1070, and calling that "1070p" reads
 * as though the server delivered barely more than 1080p when it delivered the full tier. The width
 * is what the server actually clamps — it drops the requested height entirely once it does — so the
 * width is what the tier should be read from.
 */
private fun resolutionName(width: Int?, height: Int): String {
    val tier =
        when {
            width == null -> null
            width >= 3840 -> "4K"
            width >= 2560 -> "1440p"
            width >= 1920 -> "1080p"
            width >= 1280 -> "720p"
            width >= 852 -> "480p"
            else -> null
        }
    // Below 480p, or with no width to go on, the height is the more familiar number.
    return tier ?: "${height}p"
}
