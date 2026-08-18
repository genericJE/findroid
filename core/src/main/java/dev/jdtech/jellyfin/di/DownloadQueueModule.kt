package dev.jdtech.jellyfin.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.utils.DatabaseDownloadedSources
import dev.jdtech.jellyfin.utils.DownloadQueue
import dev.jdtech.jellyfin.utils.DownloadQueueImpl
import dev.jdtech.jellyfin.utils.Downloader
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DownloadQueueModule {
    @Singleton
    @Provides
    fun provideDownloadQueue(
        serverDatabase: ServerDatabaseDao,
        appPreferences: AppPreferences,
        downloader: Downloader,
    ): DownloadQueue {
        return DownloadQueueImpl(
            downloader = downloader,
            sources = DatabaseDownloadedSources(serverDatabase),
            isSequentialEnabled = {
                appPreferences.getValue(appPreferences.downloadSequential)
            },
        )
    }
}
