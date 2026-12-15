package com.uoai.captions.core.uoai.di

import com.uoai.captions.core.uoai.AndroidKeystoreCredentialStore
import com.uoai.captions.core.uoai.AsrDataSource
import com.uoai.captions.core.uoai.CredentialStore
import com.uoai.captions.core.uoai.HybridAsrDataSource
import com.uoai.captions.core.uoai.SdkUoaiControlClient
import com.uoai.captions.core.uoai.UoaiControlClient
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class UoaiBindingsModule {

    @Binds
    @Singleton
    abstract fun bindCredentialStore(impl: AndroidKeystoreCredentialStore): CredentialStore

    @Binds
    @Singleton
    abstract fun bindUoaiControlClient(impl: SdkUoaiControlClient): UoaiControlClient

    @Binds
    @Singleton
    abstract fun bindAsrDataSource(impl: HybridAsrDataSource): AsrDataSource
}
