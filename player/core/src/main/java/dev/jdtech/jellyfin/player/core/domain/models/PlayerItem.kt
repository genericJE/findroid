package dev.jdtech.jellyfin.player.core.domain.models

import android.os.Parcelable
import java.util.UUID
import kotlinx.parcelize.Parcelize

@Parcelize
data class PlayerItem(
    val name: String,
    val itemId: UUID,
    val mediaSourceId: String,
    val playbackPosition: Long,
    val mediaSourceUri: String = "",
    val parentIndexNumber: Int? = null,
    val indexNumber: Int? = null,
    val indexNumberEnd: Int? = null,
    val externalSubtitles: List<ExternalSubtitle> = emptyList(),
    /**
     * Subtitle tracks that live inside the container. Direct play surfaces them through the
     * player's own track list, so they are only attached to the [androidx.media3.common.MediaItem]
     * when the stream is a transcode, which strips them.
     */
    val embeddedSubtitles: List<ExternalSubtitle> = emptyList(),
    val chapters: List<PlayerChapter> = emptyList(),
    val trickplayInfo: TrickplayInfo? = null,
    /** True when [mediaSourceUri] points at a downloaded file rather than at the server. */
    val isLocalSource: Boolean = false,
    /** Source video dimensions, needed to ask for a transcode of the right shape. */
    val sourceWidth: Int? = null,
    val sourceHeight: Int? = null,
) : Parcelable
