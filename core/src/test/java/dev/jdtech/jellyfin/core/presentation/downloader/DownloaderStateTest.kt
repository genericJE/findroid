package dev.jdtech.jellyfin.core.presentation.downloader

import android.app.DownloadManager
import dev.jdtech.jellyfin.utils.DownloadEntry
import dev.jdtech.jellyfin.utils.DownloadEntryStatus
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Covers the mapping that turned "no total size" into "0%", which read as a stalled download while
 * gigabytes were arriving.
 */
class DownloaderStateTest {

    private fun entry(
        status: DownloadEntryStatus = DownloadEntryStatus.RUNNING,
        progress: Int = -1,
        bytesDownloaded: Long = 0,
        batchId: UUID = UUID.randomUUID(),
    ) =
        DownloadEntry(
            batchId = batchId,
            itemId = UUID.randomUUID(),
            sourceId = "source",
            name = "Episode",
            status = status,
            progress = progress,
            bytesDownloaded = bytesDownloaded,
        )

    @Test
    fun `an unknown total size stays unknown instead of becoming zero`() {
        val state = listOf(entry(progress = -1, bytesDownloaded = 4_741_000_000)).toDownloaderState(1)

        assertNull("a transcode has no percentage, and zero is not the same as none", state.progress)
        assertEquals(
            "the bytes are all there is to report, so they must survive",
            4_741_000_000,
            state.bytesDownloaded,
        )
        assertEquals(DownloadManager.STATUS_RUNNING, state.status)
    }

    @Test
    fun `a known percentage is still reported`() {
        val state = listOf(entry(progress = 42, bytesDownloaded = 100)).toDownloaderState(1)

        assertEquals(0.42f, state.progress!!, 0.001f)
    }

    @Test
    fun `a batch reports the current item's progress, not an average`() {
        val batch = UUID.randomUUID()
        val entries =
            listOf(
                entry(status = DownloadEntryStatus.SUCCEEDED, progress = 100, batchId = batch),
                entry(status = DownloadEntryStatus.RUNNING, progress = 10, batchId = batch),
                entry(status = DownloadEntryStatus.QUEUED, batchId = batch),
            )

        val state = entries.toDownloaderState(3)

        assertEquals("what a viewer waiting on one episode needs", 0.1f, state.progress!!, 0.001f)
        assertEquals(2, state.itemsCompleted)
        assertEquals(3, state.itemsTotal)
    }
}
