package dev.jdtech.jellyfin.models

/**
 * Quality a download is fetched at. [ORIGINAL] fetches the source file untouched; every other value
 * asks the server to transcode, trading picture quality for a much smaller file.
 *
 * [maxWidth] is not cosmetic: Jellyfin ignores `maxHeight` unless a width bound is sent with it, so
 * a request carrying only a height silently returns the original resolution.
 */
enum class DownloadQuality(val maxWidth: Int, val maxHeight: Int, val videoBitRate: Int) {
    ORIGINAL(0, 0, 0),
    P1080(1920, 1080, 8_000_000),
    P720(1280, 720, 3_000_000),
    P480(854, 480, 1_500_000),
    P360(640, 360, 800_000);

    val isOriginal: Boolean
        get() = this == ORIGINAL

    companion object {
        /** Falls back to [ORIGINAL] for an unknown or stale stored value. */
        fun fromName(name: String?): DownloadQuality =
            entries.firstOrNull { it.name == name } ?: ORIGINAL
    }
}
