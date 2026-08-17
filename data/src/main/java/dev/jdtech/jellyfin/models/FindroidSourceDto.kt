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
     * What this copy is, ready to show: the tier that was asked for while it is still downloading,
     * replaced by what the finished file measures as. Null until either is known. A transcode has
     * different dimensions to the item's own media streams, so this is the only record of what is
     * actually on disk.
     */
    val downloadQuality: String? = null,
)

fun FindroidSource.toFindroidSourceDto(
    itemId: UUID,
    path: String,
    downloadQuality: String? = null,
): FindroidSourceDto {
    return FindroidSourceDto(
        id = id,
        itemId = itemId,
        name = name,
        type = FindroidSourceType.LOCAL,
        path = path,
        downloadQuality = downloadQuality,
    )
}
