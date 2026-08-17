package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme

/**
 * States what a downloaded copy actually is, since a transcode's dimensions are not the item's own
 * and nothing else on the card would give it away.
 */
@Composable
fun DownloadQualityBadge(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier =
            modifier
                .clip(RoundedCornerShape(4.dp))
                // Sits over artwork, so it carries its own contrast rather than trusting the image.
                .background(Color.Black.copy(alpha = 0.6f))
                .padding(horizontal = 4.dp, vertical = 1.dp)
    ) {
        Text(text = text, color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
@Preview
private fun DownloadQualityBadgePreview() {
    FindroidTheme { DownloadQualityBadge(text = "720p - 3 Mbps") }
}
