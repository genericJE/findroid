package dev.jdtech.jellyfin.core.presentation.downloader

import android.app.DownloadManager
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.models.DownloadQuality
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.models.isDownloading
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.utils.DownloadEntry
import dev.jdtech.jellyfin.utils.DownloadEntryStatus
import dev.jdtech.jellyfin.utils.DownloadQueue
import dev.jdtech.jellyfin.utils.DownloadQueueState
import dev.jdtech.jellyfin.utils.DownloadRequest
import dev.jdtech.jellyfin.utils.Downloader
import dev.jdtech.jellyfin.utils.SubmitOutcome
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class DownloaderViewModel
@Inject
constructor(
    private val downloader: Downloader,
    private val downloadQueue: DownloadQueue,
    private val appPreferences: AppPreferences,
) : ViewModel() {
    private val _state = MutableStateFlow(DownloaderState())
    val state = _state.asStateFlow()

    private val eventsChannel = Channel<DownloaderEvent>()
    val events = eventsChannel.receiveAsFlow()

    /**
     * Per item view of the sequential queue, so a list screen can mark exactly which of its rows is
     * downloading. Empty whenever sequential downloads are off, because nothing is ever queued.
     */
    val queueEntries: StateFlow<Map<UUID, DownloadEntry>> =
        downloadQueue.state
            .map { snapshot -> snapshot.entries.associateBy { it.itemId } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyMap())

    var downloadId: Long? = null
    var downloadItem: FindroidItem? = null

    private val handler = Handler(Looper.getMainLooper())
    private var itemsDownloaderJob: Job? = null

    /** Set while this screen is projecting a batch owned by the sequential queue. */
    private var batchId: UUID? = null
    private var focusItemId: UUID? = null
    private var ownsBatch = false
    private var queueJob: Job? = null

    /**
     * Resolved once per request, never later: the queue may reach the item long after the user
     * asked for it, and a preference changed in between must not alter what was already queued.
     */
    private fun resolveQuality(requested: DownloadQuality?): DownloadQuality =
        requested ?: DownloadQuality.fromName(appPreferences.getValue(appPreferences.downloadQuality))

    fun update(item: FindroidItem) {
        viewModelScope.launch {
            val entry = downloadQueue.state.value.liveEntryFor(setOf(item.id))
            if (entry != null) {
                // Project only this item, not the whole batch it belongs to: an episode screen
                // must show its own episode's progress, not the season's.
                observeBatch(entry.batchId, focusItemId = item.id)
                return@launch
            }
            if (item.isDownloading()) {
                val source =
                    item.sources.firstOrNull { it.type == FindroidSourceType.LOCAL }
                        ?: return@launch
                this@DownloaderViewModel.downloadId = source.downloadId
                pollDownloadProgress(source.downloadId)
            }
        }
    }

    /**
     * Season equivalent of [update]. A season has no single item to re-attach to, so the screen
     * hands over its episode list and the view model re-attaches to whichever batch owns any of
     * them.
     */
    fun updateMany(items: List<FindroidItem>) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            val ids = items.mapTo(mutableSetOf()) { it.id }
            val entry = downloadQueue.state.value.liveEntryFor(ids)
            if (entry != null) observeBatch(entry.batchId)
        }
    }

    private fun download(
        item: FindroidItem,
        storageIndex: Int = 0,
        quality: DownloadQuality?,
    ) {
        detachQueue()
        viewModelScope.launch {
            val request = item.toDownloadRequest(storageIndex, resolveQuality(quality))
            if (request == null) {
                _state.emit(
                    DownloaderState(
                        status = DownloadManager.STATUS_FAILED,
                        errorText = UiText.StringResource(CoreR.string.unknown_error),
                    )
                )
                return@launch
            }
            _state.emit(DownloaderState(status = DownloadManager.STATUS_PENDING))
            when (val outcome = downloadQueue.submit(listOf(request))) {
                SubmitOutcome.Bypassed -> downloadDirectly(request)
                is SubmitOutcome.Queued ->
                    observeBatch(
                        outcome.batchId,
                        focusItemId = item.id,
                        owns = outcome.isNewBatch,
                    )
            }
        }
    }

    /** The pre-existing single item path. Runs whenever sequential downloads are off. */
    private suspend fun downloadDirectly(request: DownloadRequest) {
        val (downloadId, uiText) =
            downloader.downloadItem(
                item = request.item,
                sourceId = request.sourceId,
                storageIndex = request.storageIndex,
            )
        if (downloadId != -1L) {
            this@DownloaderViewModel.downloadId = downloadId
            this@DownloaderViewModel.downloadItem = request.item
            pollDownloadProgress(downloadId)
        } else {
            _state.emit(DownloaderState(status = DownloadManager.STATUS_FAILED, errorText = uiText))
        }
    }

    private fun downloadMany(
        items: List<FindroidItem>,
        storageIndex: Int,
        quality: DownloadQuality?,
    ) {
        // Safeguard against launching two download jobs at once
        if (itemsDownloaderJob?.isActive == true) {
            return
        }
        detachQueue()

        // Using Default dispatcher because there is no reason to run this on the UI-thread
        itemsDownloaderJob =
            viewModelScope.launch(Dispatchers.Default) {
                val requests = items.toDownloadRequests(storageIndex, resolveQuality(quality))
                if (requests.isEmpty()) {
                    _state.emit(DownloaderState(status = DownloadManager.STATUS_SUCCESSFUL))
                    eventsChannel.trySend(DownloaderEvent.Successful)
                    return@launch
                }
                _state.emit(DownloaderState(status = DownloadManager.STATUS_PENDING))
                when (val outcome = downloadQueue.submit(requests)) {
                    SubmitOutcome.Bypassed -> downloadManyDirectly(requests)
                    is SubmitOutcome.Queued ->
                        observeBatch(outcome.batchId, owns = outcome.isNewBatch)
                }
            }
    }

    /** The pre-existing batch loop. Runs whenever sequential downloads are off. */
    private suspend fun downloadManyDirectly(requests: List<DownloadRequest>) {
        requests.forEachIndexed { index, request ->
            _state.emit(
                DownloaderState(
                    status = DownloadManager.STATUS_RUNNING,
                    progress = index.toFloat() / requests.size,
                )
            )

            val (downloadId, uiText) =
                downloader.downloadItem(
                    item = request.item,
                    sourceId = request.sourceId,
                    storageIndex = request.storageIndex,
                )

            if (downloadId == -1L) {
                _state.emit(
                    DownloaderState(status = DownloadManager.STATUS_FAILED, errorText = uiText)
                )
                // Trigger rendering updated badges in UI by sending an event. Which event
                // doesn't matter.
                eventsChannel.trySend(DownloaderEvent.Successful)
                return
            }

            // Keep track so we can cancel the download
            this@DownloaderViewModel.downloadItem = request.item
            this@DownloaderViewModel.downloadId = downloadId
            var status = DownloadManager.STATUS_RUNNING
            while (
                status == DownloadManager.STATUS_RUNNING ||
                    status == DownloadManager.STATUS_PENDING ||
                    status == DownloadManager.STATUS_PAUSED
            ) {
                // Check download status. UI renders progress on the per item level,
                // so there is nothing to emit. We are only waiting for this item to finish
                // downloading.
                delay(100L)
                status = downloader.getProgress(downloadId).first
            }

            if (status == DownloadManager.STATUS_FAILED) {
                // Download failed. Emit the failed state to the user and terminate the loop.
                _state.emit(
                    DownloaderState(status = DownloadManager.STATUS_FAILED, errorText = uiText)
                )
                // Trigger rendering updated badges in UI by sending an event. Which event
                // doesn't matter.
                eventsChannel.trySend(DownloaderEvent.Successful)
                return
            }
        }

        _state.emit(DownloaderState(status = DownloadManager.STATUS_SUCCESSFUL))
        // Trigger rendering updated badges in UI.
        eventsChannel.trySend(DownloaderEvent.Successful)
    }

    /**
     * Projects the queue's entries for [batchId] onto the [DownloaderState] contract that
     * DownloaderCard and ItemButtonsBar already consume.
     */
    private fun observeBatch(
        batchId: UUID,
        focusItemId: UUID? = null,
        owns: Boolean = false,
    ) {
        // Guard against restarting the collector on every re-attach: the movie and episode screens
        // call update() from a LaunchedEffect keyed on the reloaded item, so a restart would
        // re-fire DownloaderEvent.Successful, which reloads the item, which re-attaches, forever.
        if (
            this.batchId == batchId &&
                this.focusItemId == focusItemId &&
                queueJob?.isActive == true
        ) {
            if (owns) ownsBatch = true
            return
        }
        handler.removeCallbacksAndMessages(null)
        queueJob?.cancel()
        this.batchId = batchId
        this.focusItemId = focusItemId
        this.ownsBatch = owns
        queueJob =
            viewModelScope.launch {
                var lastCompleted = 0
                var notifiedTerminal = false
                downloadQueue.state.collect { snapshot ->
                    val batch = snapshot.entries.filter { it.batchId == batchId }
                    val projected =
                        if (focusItemId != null) batch.filter { it.itemId == focusItemId }
                        else batch
                    if (projected.isEmpty()) return@collect
                    val total =
                        if (focusItemId != null) 1 else snapshot.batchTotals[batchId] ?: batch.size
                    _state.emit(projected.toDownloaderState(total))

                    // Fire as each item lands, not only once the whole batch is done, so a season
                    // grows its download badges episode by episode instead of all at the end.
                    // Re-entrancy is safe: the reload this triggers re-enters observeBatch, which
                    // returns early on the guard above without restarting this collector.
                    val completed = projected.count { it.status == DownloadEntryStatus.SUCCEEDED }
                    val allTerminal = projected.all { it.status.isTerminal }
                    if (completed > lastCompleted || (allTerminal && !notifiedTerminal)) {
                        lastCompleted = completed
                        notifiedTerminal = allTerminal
                        eventsChannel.trySend(DownloaderEvent.Successful)
                    }
                }
            }
    }

    private fun detachQueue() {
        queueJob?.cancel()
        queueJob = null
        batchId = null
        focusItemId = null
        ownsBatch = false
    }

    private fun cancelDownload(item: FindroidItem) {
        val cancelledBatch = batchId
        // Only tear down the whole batch if this screen is the one that submitted it. An episode
        // screen re-attached to a season's batch must drop its own episode, not the season.
        val ownedBatch = ownsBatch
        detachQueue()
        viewModelScope.launch {
            // Stop progress polling
            handler.removeCallbacksAndMessages(null)

            // Drops the entry whether it is still queued, preparing, running or paused. A no-op
            // when sequential downloads are off, because nothing was ever submitted.
            downloadQueue.cancel(setOf(item.id))
            if (ownedBatch) cancelledBatch?.let { downloadQueue.cancelBatch(it) }

            // Cancel the download (bypass path)
            downloadId?.let { downloader.cancelDownload(item = item, downloadId = it) }
            downloadId = null
            downloadItem = null

            // Emit empty DownloadState
            _state.emit(DownloaderState())
        }
    }

    private fun cancelDownloadMany() {
        val cancelledBatch = batchId
        detachQueue()
        viewModelScope.launch(Dispatchers.Default) {
            // Stop the download job
            itemsDownloaderJob?.cancel("User pressed cancel button")
            handler.removeCallbacksAndMessages(null)

            cancelledBatch?.let { downloadQueue.cancelBatch(it) }

            // Cancel the download (bypass path)
            downloadId?.let { downloadId ->
                downloadItem?.let { downloadItem ->
                    downloader.cancelDownload(item = downloadItem, downloadId = downloadId)
                }
            }
            downloadId = null
            downloadItem = null

            // Emit empty DownloadState
            _state.emit(DownloaderState())
            // Send event to trigger reload
            eventsChannel.send(DownloaderEvent.Deleted)
        }
    }

    private fun deleteDownload(item: FindroidItem) {
        viewModelScope.launch {
            // firstOrNull, not first: the local source may already be gone.
            item.sources
                .firstOrNull { it.type == FindroidSourceType.LOCAL }
                ?.let { downloader.deleteItem(item = item, source = it) }
            eventsChannel.send(DownloaderEvent.Deleted)
        }
    }

    private fun deleteDownloadedMany(items: List<FindroidItem>) {
        // Only if a source has type local can it be deleted
        items
            .filter { ep -> ep.sources.any { src -> src.type == FindroidSourceType.LOCAL } }
            .forEach(::deleteDownload)
    }

    private fun pollDownloadProgress(downloadId: Long?) {
        handler.removeCallbacksAndMessages(null)
        val downloadProgressRunnable =
            object : Runnable {
                override fun run() {
                    viewModelScope.launch {
                        val (status, progress) = downloader.getProgress(downloadId)
                        _state.emit(
                            DownloaderState(
                                status = status,
                                progress = progress.takeIf { it >= 0 }?.div(100f),
                            )
                        )
                    }

                    if (_state.value.status == DownloadManager.STATUS_SUCCESSFUL) {
                        eventsChannel.trySend(DownloaderEvent.Successful)
                    }

                    if (_state.value.isDownloading) {
                        handler.postDelayed(this, 1000L)
                    }
                }
            }
        handler.post(downloadProgressRunnable)
    }

    fun onAction(action: DownloaderAction) {
        when (action) {
            is DownloaderAction.Download ->
                download(action.item, action.storageIndex, action.quality)
            is DownloaderAction.DownloadMany ->
                downloadMany(action.items, action.storageIndex, action.quality)
            is DownloaderAction.DeleteDownload -> deleteDownload(action.item)
            is DownloaderAction.DeleteDownloadMany -> deleteDownloadedMany(action.items)
            is DownloaderAction.CancelDownload -> cancelDownload(action.item)
            DownloaderAction.CancelDownloadMany -> cancelDownloadMany()
        }
    }

    override fun onCleared() {
        super.onCleared()
        handler.removeCallbacksAndMessages(null)
        // Only the bypass path lives here; a batch submitted to the queue outlives this view model.
        itemsDownloaderJob?.cancel("onCleared")
    }
}

/**
 * The first entry for any of [ids] whose batch still has work left to do. Terminal batches linger
 * in the queue until it goes idle, and re-attaching to one would revive a finished download's card
 * — showing a stale failure on an item that has since downloaded fine, for instance.
 */
private fun DownloadQueueState.liveEntryFor(ids: Set<UUID>): DownloadEntry? =
    entries.firstOrNull { candidate ->
        candidate.itemId in ids &&
            entries.any { it.batchId == candidate.batchId && !it.status.isTerminal }
    }

/**
 * Never `sources.first()`: that throws for missing or virtual episodes, and the season screen hands
 * over its episode list unfiltered. Prefer the remote source — on a re-download the local row
 * shares the same id, and only the remote one is always present.
 */
private fun FindroidItem.toDownloadRequest(
    storageIndex: Int,
    quality: DownloadQuality,
): DownloadRequest? {
    val sourceId =
        sources.firstOrNull { it.type == FindroidSourceType.REMOTE }?.id
            ?: sources.firstOrNull()?.id
            ?: return null
    return DownloadRequest(
        item = this,
        sourceId = sourceId,
        storageIndex = storageIndex,
        quality = quality,
    )
}

/**
 * Episode order is not guaranteed by the API — the episodes endpoint is called with no sort — so
 * sort explicitly, and drop items that are already downloaded or have no source at all.
 */
private fun List<FindroidItem>.toDownloadRequests(
    storageIndex: Int,
    quality: DownloadQuality,
): List<DownloadRequest> =
    asSequence()
        .filterNot { item -> item.sources.any { it.type == FindroidSourceType.LOCAL } }
        .sortedWith(
            compareBy<FindroidItem>(
                { (it as? FindroidEpisode)?.parentIndexNumber ?: 0 },
                { (it as? FindroidEpisode)?.indexNumber ?: 0 },
            )
        )
        .mapNotNull { it.toDownloadRequest(storageIndex, quality) }
        .toList()

internal fun List<DownloadEntry>.toDownloaderState(total: Int): DownloaderState {
    if (isEmpty()) return DownloaderState()
    val completed = count { it.status == DownloadEntryStatus.SUCCEEDED }
    val active = firstOrNull { !it.status.isTerminal }
    val denominator = total.coerceAtLeast(1)
    // A batch reports the CURRENT item's progress, not a batch average: "downloading episode 3 of
    // 13, 84% of it done" is what a user waiting on a specific episode needs to see. The n/total
    // counter carries the batch-level picture instead.
    // takeIf, not coerceAtLeast: -1 means the size is unknown, and clamping it to 0 would render
    // an unknown-size transcode as a download stuck at 0% while bytes are in fact arriving.
    val itemProgress = active?.progress?.takeIf { it >= 0 }?.div(100f)?.coerceIn(0f, 1f)
    // 1-based position of the item being worked on right now.
    val position = (completed + 1).coerceAtMost(denominator)
    val counted = denominator > 1

    if (active != null) {
        val status =
            when (active.status) {
                DownloadEntryStatus.RUNNING -> DownloadManager.STATUS_RUNNING
                DownloadEntryStatus.PAUSED -> DownloadManager.STATUS_PAUSED
                // QUEUED or PREPARING: accepted, but no bytes are moving for this item yet.
                else -> DownloadManager.STATUS_PENDING
            }
        return DownloaderState(
            status = status,
            progress = itemProgress,
            bytesDownloaded = active.bytesDownloaded,
            itemsCompleted = position.takeIf { counted },
            itemsTotal = denominator.takeIf { counted },
        )
    }

    // The whole batch is terminal. Surface a failure only now, so one bad episode does not put the
    // card into the retry state while the rest of the season is still downloading.
    val failure = firstOrNull { it.status == DownloadEntryStatus.FAILED }
    return if (failure != null) {
        DownloaderState(
            status = DownloadManager.STATUS_FAILED,
            progress = 0f,
            errorText = failure.errorText,
            itemsCompleted = completed.takeIf { counted },
            itemsTotal = denominator.takeIf { counted },
        )
    } else {
        DownloaderState(
            status = DownloadManager.STATUS_SUCCESSFUL,
            progress = 1f,
            itemsCompleted = completed.takeIf { counted },
            itemsTotal = denominator.takeIf { counted },
        )
    }
}
