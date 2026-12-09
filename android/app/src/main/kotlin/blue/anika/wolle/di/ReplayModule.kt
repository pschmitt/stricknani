package blue.anika.wolle.di

import blue.anika.wolle.sync.ErrorReportingReplayReporter
import blue.anika.wolle.sync.QueuedWriteDispatcher
import blue.anika.wolle.sync.ReplayFailureReporter
import blue.anika.wolle.sync.RepositoryWriteDispatcher
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class ReplayModule {
    @Binds abstract fun bindDispatcher(impl: RepositoryWriteDispatcher): QueuedWriteDispatcher

    @Binds abstract fun bindReporter(impl: ErrorReportingReplayReporter): ReplayFailureReporter
}
