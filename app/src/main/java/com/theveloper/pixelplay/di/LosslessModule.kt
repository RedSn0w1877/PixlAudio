package com.theveloper.pixelplay.di

import com.theveloper.pixelplay.data.lossless.ConfigurableLosslessStreamResolver
import com.theveloper.pixelplay.data.lossless.LosslessStreamResolver
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class LosslessModule {

    @Binds
    @Singleton
    abstract fun bindLosslessStreamResolver(
        impl: ConfigurableLosslessStreamResolver,
    ): LosslessStreamResolver
}
