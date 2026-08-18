package dev.jdtech.jellyfin.presentation.film.components

import android.text.format.Formatter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.dummy.dummyEpisode
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.models.isDownloaded
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.utils.DownloadEntry
import dev.jdtech.jellyfin.utils.DownloadEntryStatus

@Composable
fun EpisodeCard(
    episode: FindroidEpisode,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    downloadEntry: DownloadEntry? = null,
) {
    val backgroundColor = MaterialTheme.colorScheme.background

    // Only entries that still have work to do get an indicator; a finished one is already
    // covered by the downloaded badge.
    // What the downloaded copy actually is. Null for a remote-only item, and for anything
    // downloaded before the quality was recorded.
    val downloadedQuality =
        episode.sources
            .firstOrNull { it.type == FindroidSourceType.LOCAL }
            ?.downloadQuality

    val activeEntry = downloadEntry?.takeIf { !it.status.isTerminal }
    val entryProgress =
        activeEntry
            ?.takeIf { it.status == DownloadEntryStatus.RUNNING && it.progress >= 0 }
            ?.let { it.progress / 100f }
    val statusText =
        when (activeEntry?.status) {
            DownloadEntryStatus.QUEUED -> stringResource(CoreR.string.download_queued)
            DownloadEntryStatus.PREPARING -> stringResource(CoreR.string.download_pending)
            DownloadEntryStatus.PAUSED -> stringResource(CoreR.string.download_paused)
            DownloadEntryStatus.RUNNING ->
                when {
                    activeEntry.progress >= 0 ->
                        stringResource(CoreR.string.download_progress, activeEntry.progress)
                    // No total size to compute a percentage from, so report what has arrived.
                    // Without it the row reads the same whether bytes are moving or not.
                    activeEntry.bytesDownloaded > 0 ->
                        stringResource(
                            CoreR.string.download_downloading_size,
                            Formatter.formatShortFileSize(
                                LocalContext.current,
                                activeEntry.bytesDownloaded,
                            ),
                        )
                    else -> stringResource(CoreR.string.download_downloading)
                }
            else -> null
        }

    Row(
        modifier =
            modifier
                .height(84.dp)
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .clickable(onClick = onClick)
    ) {
        Box {
            ItemPoster(
                item = episode,
                direction = Direction.HORIZONTAL,
                modifier = Modifier.clip(MaterialTheme.shapes.small),
            )
            Row(
                modifier = Modifier.align(Alignment.TopEnd).padding(MaterialTheme.spacings.small),
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
            ) {
                if (activeEntry != null) DownloadingBadge(progress = entryProgress)
                if (episode.isDownloaded()) DownloadedBadge()
                if (episode.played) PlayedBadge()
            }
            if (downloadedQuality != null) {
                DownloadQualityBadge(
                    text = downloadedQuality,
                    modifier =
                        Modifier.align(Alignment.BottomStart)
                            .padding(MaterialTheme.spacings.small),
                )
            }
        }
        Spacer(Modifier.width(MaterialTheme.spacings.default / 2))
        Box(modifier = Modifier.fillMaxHeight()) {
            Column {
                Text(
                    text =
                        stringResource(
                            id = dev.jdtech.jellyfin.core.R.string.episode_name,
                            episode.indexNumber,
                            episode.name,
                        ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (statusText != null) {
                    // Swap the overview for the download status rather than adding a line: the
                    // card is a fixed height and a third row would be clipped.
                    Text(
                        text = statusText,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    Text(
                        text = episode.overview,
                        modifier = Modifier.alpha(0.7f),
                        maxLines = 5,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Canvas(
                modifier =
                    Modifier.align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(MaterialTheme.spacings.default)
            ) {
                drawRect(
                    brush =
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, backgroundColor),
                            startY = 0f,
                        )
                )
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun EpisodeCardPreview() {
    FindroidTheme { EpisodeCard(episode = dummyEpisode, onClick = {}) }
}
