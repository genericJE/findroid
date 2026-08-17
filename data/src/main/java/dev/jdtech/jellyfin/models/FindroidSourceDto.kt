package dev.jdtech.jellyfin.models

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(tableName = "sources")
data class FindroidSourceDto(
    @PrimaryKey val id: String,
    val itemId: UUID,
    val name: String,
    val type: FindroidSourceType,
    val path: String,
    val downloadId: Long? = null,
    /**
     * Name of the [DownloadQuality] this copy was fetched at, or null for a source downloaded
     * before the column existed. A transcode has different dimensions to the item's own media
     * streams, so this is the only record of what is actually on disk.
     */
    val downloadQuality: String? = null,
)

fun FindroidSource.toFindroidSourceDto(
    itemId: UUID,
    path: String,
    downloadQuality: DownloadQuality = DownloadQuality.ORIGINAL,
): FindroidSourceDto {
    return FindroidSourceDto(
        id = id,
        itemId = itemId,
        name = name,
        type = FindroidSourceType.LOCAL,
        path = path,
        downloadQuality = downloadQuality.name,
    )
}
