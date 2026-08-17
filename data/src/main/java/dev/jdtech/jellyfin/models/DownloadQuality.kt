package dev.jdtech.jellyfin.models

/**
 * Quality a stream is fetched at. [ORIGINAL] fetches the source untouched; every other value asks
 * the server to transcode, trading picture quality for a much smaller file.
 *
 * The tiers are Jellyfin's own ladder, taken from the web client's quality menu, and are named the
 * way it names them: by bitrate, with [maxHeight] as a ceiling rather than a target. Several tiers
 * share a ceiling on purpose — 4, 3 and 1.5 Mbps all cap at 720 — because the bitrate is what the
 * viewer is really choosing and the server picks whatever resolution that bitrate can carry.
 *
 * Naming them by bitrate also makes the label honest: the requested bitrate is always what gets
 * sent, whereas a resolution label is only ever an upper bound the server may fall short of.
 */
enum class DownloadQuality(
    val bitrateLabel: String,
    val maxHeight: Int,
    val videoBitRate: Int,
) {
    ORIGINAL("", 0, 0),
    MBPS_120("120 Mbps", 2160, 120_000_000),
    MBPS_80("80 Mbps", 2160, 80_000_000),
    MBPS_60("60 Mbps", 2160, 60_000_000),
    MBPS_40("40 Mbps", 2160, 40_000_000),
    MBPS_20("20 Mbps", 2160, 20_000_000),
    MBPS_15("15 Mbps", 1440, 15_000_000),
    MBPS_10("10 Mbps", 1440, 10_000_000),
    MBPS_8("8 Mbps", 1080, 8_000_000),
    MBPS_6("6 Mbps", 1080, 6_000_000),
    MBPS_4("4 Mbps", 720, 4_000_000),
    MBPS_3("3 Mbps", 720, 3_000_000),
    MBPS_1_5("1.5 Mbps", 720, 1_500_000),
    KBPS_720("720 kbps", 480, 720_000),
    KBPS_420("420 kbps", 360, 420_000);

    val isOriginal: Boolean
        get() = this == ORIGINAL

    /**
     * The height ceiling, written the usual way. A ceiling and not a promise: the server settles on
     * whatever resolution the bitrate can carry, so 3 Mbps capped at 720 comes back 1280x640 on 2:1
     * content. It is shown because it tells the viewer the most they will get for the bitrate.
     */
    val resolutionLabel: String
        get() =
            when (maxHeight) {
                2160 -> "4K"
                else -> "${maxHeight}p"
            }

    /** Resolution and bitrate together, the way Jellyfin's own client pairs them. */
    val label: String
        get() = if (isOriginal) "" else "$resolutionLabel - $bitrateLabel"

    /**
     * Width to request alongside [maxHeight], derived from the source's own shape.
     *
     * Without it the ceiling is not honoured: measured against Jellyfin 10.11.11, 420 kbps capped
     * at 360 came back 960x480 — over the cap — when no width was sent, and exactly 720x360 once a
     * width matching the source shape went with it.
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
