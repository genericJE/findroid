package dev.jdtech.jellyfin.models

/**
 * Resolution a stream is fetched at. [ORIGINAL] fetches the source untouched; every other value
 * asks the server to transcode, trading picture quality for a much smaller file.
 *
 * Named the usual way, by height: [P480] means 480 lines whatever the aspect ratio.
 */
enum class DownloadQuality(val maxHeight: Int, val videoBitRate: Int) {
    ORIGINAL(0, 0),
    P1080(1080, 8_000_000),
    P720(720, 3_000_000),
    P480(480, 1_500_000),
    P360(360, 800_000);

    val isOriginal: Boolean
        get() = this == ORIGINAL

    /**
     * Width to request alongside [maxHeight], derived from the source's own shape.
     *
     * This has to match the target's aspect ratio or the resolution comes out wrong, which is not
     * obvious. Measured against Jellyfin 10.11.11 with a 1920x960 source asked for 480 lines:
     * height alone gives 416x208, height with a deliberately wide width gives 1280x640 (the
     * server falls back to picking a size off its own bitrate ladder), and a 16:9 width gives
     * 854x426. Only a width matching the source shape — 960 here — yields exactly 960x480.
     *
     * Falls back to 16:9 when the source dimensions are unknown.
     */
    fun widthFor(sourceWidth: Int?, sourceHeight: Int?): Int {
        val ratio =
            if (sourceWidth != null && sourceHeight != null && sourceWidth > 0 && sourceHeight > 0) {
                sourceWidth.toDouble() / sourceHeight.toDouble()
            } else {
                16.0 / 9.0
            }
        // Encoders want even dimensions; an odd width is rejected or silently rounded.
        return (Math.round(maxHeight * ratio / 2.0) * 2).toInt()
    }

    companion object {
        /** Falls back to [ORIGINAL] for an unknown or stale stored value. */
        fun fromName(name: String?): DownloadQuality =
            entries.firstOrNull { it.name == name } ?: ORIGINAL
    }
}
