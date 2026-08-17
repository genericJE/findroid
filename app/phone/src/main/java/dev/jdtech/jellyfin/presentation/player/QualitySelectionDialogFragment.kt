package dev.jdtech.jellyfin.presentation.player

import android.app.Dialog
import android.os.Bundle
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.DialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dev.jdtech.jellyfin.models.DownloadQuality
import dev.jdtech.jellyfin.player.local.R
import dev.jdtech.jellyfin.player.local.presentation.PlayerViewModel
import java.lang.IllegalStateException
import java.util.Locale

class QualitySelectionDialogFragment(private val viewModel: PlayerViewModel) : DialogFragment() {
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val qualities = DownloadQuality.entries
        val sourceWidth = viewModel.currentSourceWidth
        val sourceHeight = viewModel.currentSourceHeight
        val qualityTexts =
            qualities.map { quality ->
                val name =
                    when {
                        quality.isOriginal -> getString(R.string.quality_original)
                        // The tall tiers are known by their marketing names, not their line count.
                        quality.maxHeight >= 4320 -> getString(R.string.quality_8k)
                        quality.maxHeight >= 2160 -> getString(R.string.quality_4k)
                        else -> getString(R.string.quality_height, quality.maxHeight)
                    }
                if (quality.isOriginal) {
                    name
                } else {
                    // Exact for the stream in hand: the rate follows the source's shape, so the
                    // same tier costs more on wider content.
                    val mbps =
                        quality.bitrateFor(quality.widthFor(sourceWidth, sourceHeight)) / 1_000_000.0
                    getString(R.string.quality_with_bitrate, name, formatMbps(mbps))
                }
            }

        return activity?.let { activity ->
            val builder = MaterialAlertDialogBuilder(activity)
            builder.setTitle(getString(R.string.select_quality)).setSingleChoiceItems(
                qualityTexts.toTypedArray(),
                qualities.indexOf(viewModel.currentQuality),
            ) { dialog, which ->
                viewModel.selectQuality(qualities[which])
                dialog.dismiss()
            }
            builder.create()
        } ?: throw IllegalStateException("Activity cannot be null")
    }

    /** One decimal below 10 Mbps, none above: "6.5 Mbps" but "232 Mbps". */
    private fun formatMbps(mbps: Double): String =
        if (mbps < 10) String.format(Locale.getDefault(), "%.1f", mbps)
        else String.format(Locale.getDefault(), "%.0f", mbps)

    override fun onDestroy() {
        super.onDestroy()
        // Fix for hiding the system bars on API < 30
        activity?.window?.let {
            WindowCompat.getInsetsController(it, it.decorView).apply {
                systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
}
