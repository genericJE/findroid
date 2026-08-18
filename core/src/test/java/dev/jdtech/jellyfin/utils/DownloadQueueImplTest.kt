package dev.jdtech.jellyfin.utils

import android.app.DownloadManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the behaviours that were actually got wrong while this queue was being built: cancelling
 * deleting finished downloads, an entry reaching the cancel path that had never been started, a
 * batch of duplicates reported as new, downloads overlapping, and a retry that never happened.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DownloadQueueImplTest {

    /**
     * The queue's own scope. It shares the test's scheduler and its dispatcher loop never
     * completes, so it has to be cancelled before the test body ends: runTest drains the scheduler
     * on the way out and would otherwise never finish.
     */
    private var queueScope: TestScope? = null

    private fun TestScope.queue(
        downloader: FakeDownloader = FakeDownloader(),
        sources: FakeDownloadedSources = FakeDownloadedSources(),
        sequential: Boolean = true,
        onWorkAccepted: () -> Unit = {},
    ): DownloadQueueImpl {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val ownScope = TestScope(dispatcher)
        queueScope = ownScope
        return DownloadQueueImpl(
            downloader = downloader,
            sources = sources,
            isSequentialEnabled = { sequential },
            onWorkAccepted = onWorkAccepted,
            scope = ownScope,
            ioDispatcher = dispatcher,
            pollIntervalMs = 1,
        )
    }

    /**
     * Advances a bounded amount rather than to idle. Two reasons: some tests deliberately keep a
     * download running forever, so there is no idle to reach, and advancing to idle would also run
     * the queue's 30s prune, which clears the very entries being asserted on.
     */
    private fun TestScope.settle() {
        advanceTimeBy(1_000)
        runCurrent()
    }

    private fun stopQueue() {
        queueScope?.cancel()
        queueScope = null
    }

    @Test
    fun `submitting with sequential off leaves the queue untouched`() = runTest {
        val downloader = FakeDownloader()
        val queue = queue(downloader = downloader, sequential = false)

        val outcome = queue.submit(listOf(request(TestItem())))
        settle()

        assertEquals(SubmitOutcome.Bypassed, outcome)
        assertTrue("nothing should have been downloaded", downloader.started.isEmpty())
        assertTrue("no state should be published", queue.state.value.entries.isEmpty())
        stopQueue()
    }

    @Test
    fun `work accepted raises the foreground service`() = runTest {
        var raised = 0
        val queue = queue(onWorkAccepted = { raised++ })

        queue.submit(listOf(request(TestItem())))
        settle()

        assertEquals(1, raised)
        stopQueue()
    }

    @Test
    fun `sequential off never raises the foreground service`() = runTest {
        var raised = 0
        val queue = queue(sequential = false, onWorkAccepted = { raised++ })

        queue.submit(listOf(request(TestItem())))
        settle()

        assertEquals(0, raised)
        stopQueue()
    }

    @Test
    fun `items download one at a time, in the order submitted`() = runTest {
        val downloader = FakeDownloader()
        val items = List(4) { TestItem(name = "Episode $it") }
        // Each reports running once before finishing, so an overlap would be observable.
        items.forEach {
            downloader.statuses[it.id] =
                mutableListOf(FakeDownloader.running(), FakeDownloader.succeeded())
        }
        val queue = queue(downloader = downloader)

        queue.submit(items.map { request(it) })
        settle()

        assertEquals(items.map { it.id }, downloader.started)
        assertEquals("downloads must not overlap", 1, downloader.peakConcurrent)
        stopQueue()
    }

    @Test
    fun `an item already on disk is not downloaded again`() = runTest {
        val downloader = FakeDownloader()
        val sources = FakeDownloadedSources()
        val item = TestItem()
        sources.markDownloaded(item.id, "source-${item.id}")
        val queue = queue(downloader = downloader, sources = sources)

        queue.submit(listOf(request(item)))
        settle()

        assertTrue(downloader.started.isEmpty())
        assertEquals(DownloadEntryStatus.SUCCEEDED, queue.state.value.entries.single().status)
        stopQueue()
    }

    @Test
    fun `resubmitting live items reports the batch that already owns them`() = runTest {
        val downloader = FakeDownloader()
        val items = List(2) { TestItem() }
        items.forEach { downloader.statuses[it.id] = mutableListOf(FakeDownloader.running()) }
        val queue = queue(downloader = downloader)

        val first = queue.submit(items.map { request(it) }) as SubmitOutcome.Queued
        settle()
        val second = queue.submit(items.map { request(it) }) as SubmitOutcome.Queued
        settle()

        assertTrue("the first submit creates the batch", first.isNewBatch)
        assertFalse("the second must not claim a new batch", second.isNewBatch)
        assertEquals("and must point at the owning batch", first.batchId, second.batchId)
        stopQueue()
    }

    @Test
    fun `cancelling a batch leaves finished downloads alone`() = runTest {
        val downloader = FakeDownloader()
        val done = TestItem(name = "already finished")
        val running = TestItem(name = "still going")
        downloader.statuses[done.id] = mutableListOf(FakeDownloader.succeeded())
        downloader.statuses[running.id] = mutableListOf(FakeDownloader.running())
        val queue = queue(downloader = downloader)

        val outcome = queue.submit(listOf(request(done), request(running))) as SubmitOutcome.Queued
        settle()
        queue.cancelBatch(outcome.batchId)
        settle()

        assertFalse(
            "a succeeded download must never reach cancelDownload, which deletes it",
            done.id in downloader.cancelled,
        )
        assertTrue("the one in flight should be cancelled", running.id in downloader.cancelled)
        stopQueue()
    }

    @Test
    fun `cancelling never touches an item that was only queued`() = runTest {
        val downloader = FakeDownloader()
        val sources = FakeDownloadedSources()
        val running = TestItem(name = "in flight")
        val waiting = TestItem(name = "still queued")
        downloader.statuses[running.id] = mutableListOf(FakeDownloader.running())
        val queue = queue(downloader = downloader, sources = sources)

        val outcome =
            queue.submit(listOf(request(running), request(waiting))) as SubmitOutcome.Queued
        settle()
        queue.cancelBatch(outcome.batchId)
        settle()

        assertFalse(
            "a queued item was never enqueued, so there is nothing of ours to cancel",
            waiting.id in downloader.cancelled,
        )
        assertEquals(
            "and looking its id up could match an unrelated finished download",
            0,
            sources.downloadIdLookups,
        )
        stopQueue()
    }

    @Test
    fun `an interrupted download is retried, because a transcode cannot resume`() = runTest {
        val downloader = FakeDownloader()
        val item = TestItem()
        downloader.statuses[item.id] =
            mutableListOf(
                FakeDownloader.failed(DownloadManager.ERROR_CANNOT_RESUME),
                FakeDownloader.succeeded(),
            )
        val queue = queue(downloader = downloader)

        queue.submit(listOf(request(item)))
        settle()

        assertEquals("it should have been started twice", 2, downloader.started.size)
        assertEquals(DownloadEntryStatus.SUCCEEDED, queue.state.value.entries.single().status)
        stopQueue()
    }

    @Test
    fun `running out of room is not retried`() = runTest {
        val downloader = FakeDownloader()
        val item = TestItem()
        downloader.statuses[item.id] =
            mutableListOf(FakeDownloader.failed(DownloadManager.ERROR_INSUFFICIENT_SPACE))
        val queue = queue(downloader = downloader)

        queue.submit(listOf(request(item)))
        settle()

        assertEquals("retrying would fail the same way", 1, downloader.started.size)
        assertEquals(DownloadEntryStatus.FAILED, queue.state.value.entries.single().status)
        stopQueue()
    }

    @Test
    fun `a failure to start does not stall the rest of the batch`() = runTest {
        val downloader = FakeDownloader()
        val bad = TestItem(name = "cannot start")
        val good = TestItem(name = "fine")
        downloader.failToStart += bad.id
        downloader.statuses[good.id] = mutableListOf(FakeDownloader.succeeded())
        val queue = queue(downloader = downloader)

        queue.submit(listOf(request(bad), request(good)))
        settle()

        assertTrue("the queue must move past the one that failed", good.id in downloader.started)
        val entries = queue.state.value.entries.associateBy { it.itemId }
        assertEquals(DownloadEntryStatus.FAILED, entries.getValue(bad.id).status)
        assertEquals(DownloadEntryStatus.SUCCEEDED, entries.getValue(good.id).status)
        stopQueue()
    }
}
