package blue.anika.wolle.di

import android.content.Context
import androidx.room.Room
import blue.anika.wolle.data.db.AppDatabase
import blue.anika.wolle.data.db.MIGRATION_3_4
import blue.anika.wolle.data.db.MIGRATION_4_5
import blue.anika.wolle.data.db.MIGRATION_5_6
import blue.anika.wolle.data.db.MIGRATION_6_7
import blue.anika.wolle.data.db.MIGRATION_7_8
import blue.anika.wolle.data.db.MIGRATION_8_9
import blue.anika.wolle.data.db.MIGRATION_9_10
import blue.anika.wolle.data.db.dao.CategoryDao
import blue.anika.wolle.data.db.dao.PendingMutationDao
import blue.anika.wolle.data.db.dao.ProjectDao
import blue.anika.wolle.data.db.dao.SyncStateDao
import blue.anika.wolle.data.db.dao.YarnDao
import blue.anika.wolle.data.impersonation.OfflineWriteGuard
import blue.anika.wolle.data.impersonation.OnlineOnlyPendingMutationDao
import blue.anika.wolle.data.impersonation.SessionMode
import blue.anika.wolle.data.settings.SettingsRepository
import blue.anika.wolle.ui.common.NetworkStatus
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    // SettingsRepository is only here for its side effect: it decides, once, whether this process
    // is an impersonation, and an impersonation gets its own database file (never the
    // administrator's cache and queue of offline writes).
    fun provideAppDatabase(
        @ApplicationContext context: Context,
        @Suppress("UNUSED_PARAMETER") settings: SettingsRepository,
    ): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, SessionMode.databaseName)
            // 3 -> 4 keeps queued offline writes. Versions 1 and 2 only held a rebuildable server
            // cache (plus a few queued writes of long-gone builds), so only they wipe and resync:
            // a missing migration from 3 on must fail loudly instead of silently dropping the
            // queue of unsynced writes.
            .addMigrations(
                MIGRATION_3_4,
                MIGRATION_4_5,
                MIGRATION_5_6,
                MIGRATION_6_7,
                MIGRATION_7_8,
                MIGRATION_8_9,
                MIGRATION_9_10,
            )
            .fallbackToDestructiveMigrationFrom(true, 1, 2)
            // An older build cannot read a newer schema and a downgrade has no migration path;
            // starting over with a cache that resyncs beats a crash loop at launch.
            .fallbackToDestructiveMigrationOnDowngrade(true)
            .build()

    @Provides fun provideProjectDao(database: AppDatabase): ProjectDao = database.projectDao()

    @Provides fun provideYarnDao(database: AppDatabase): YarnDao = database.yarnDao()

    @Provides fun provideCategoryDao(database: AppDatabase): CategoryDao = database.categoryDao()

    @Provides fun provideSyncStateDao(database: AppDatabase): SyncStateDao = database.syncStateDao()

    @Provides
    fun providePendingMutationDao(database: AppDatabase): PendingMutationDao {
        val dao = database.pendingMutationDao()
        // Impersonation sessions are online-only: nothing may wait in the queue without a
        // connection (see OfflineWriteGuard).
        if (!SessionMode.impersonating) return dao
        val guard = OfflineWriteGuard(true) { NetworkStatus.hasValidatedInternet }
        return OnlineOnlyPendingMutationDao(dao, guard)
    }
}
