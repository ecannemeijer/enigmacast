package com.enigmacast.di

import android.content.Context
import com.enigmacast.data.diary.DataStoreWatchDiaryStorage
import com.enigmacast.domain.diary.WatchDiaryStorage
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object WatchDiaryModule {
    @Provides
    @Singleton
    fun watchDiaryStorage(@ApplicationContext context: Context): WatchDiaryStorage =
        DataStoreWatchDiaryStorage(context)

    @Provides
    @Singleton
    fun vodDiaryStorage(@ApplicationContext context: Context): com.enigmacast.data.diary.DataStoreVodDiaryStorage =
        com.enigmacast.data.diary.DataStoreVodDiaryStorage(context)
}