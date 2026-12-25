package blue.anika.wolle.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import blue.anika.wolle.data.db.dao.CategoryDao
import blue.anika.wolle.data.db.dao.PendingMutationDao
import blue.anika.wolle.data.db.dao.ProjectDao
import blue.anika.wolle.data.db.dao.SyncStateDao
import blue.anika.wolle.data.db.dao.YarnDao
import blue.anika.wolle.data.db.entity.CategoryEntity
import blue.anika.wolle.data.db.entity.PendingMutationEntity
import blue.anika.wolle.data.db.entity.ProjectEntity
import blue.anika.wolle.data.db.entity.SyncStateEntity
import blue.anika.wolle.data.db.entity.YarnEntity

@Database(
    entities =
        [
            ProjectEntity::class,
            YarnEntity::class,
            CategoryEntity::class,
            SyncStateEntity::class,
            PendingMutationEntity::class,
        ],
    version = 10,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao

    abstract fun yarnDao(): YarnDao

    abstract fun categoryDao(): CategoryDao

    abstract fun syncStateDao(): SyncStateDao

    abstract fun pendingMutationDao(): PendingMutationDao
}

/**
 * 3 -> 4 (admin scope): projects and yarns remember their owner. Existing rows keep NULL owner
 * columns, which means "the signed-in user's own" - exactly what they were before. Queued writes
 * and sync cursors are untouched, so no offline edit is lost by the upgrade.
 */
val MIGRATION_3_4: Migration =
    object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MIGRATION_3_4_STATEMENTS.forEach(db::execSQL)
        }
    }

internal val MIGRATION_3_4_STATEMENTS: List<String> =
    listOf("projects", "yarns").flatMap { table ->
        listOf(
            "ALTER TABLE `$table` ADD COLUMN `ownerId` INTEGER",
            "ALTER TABLE `$table` ADD COLUMN `ownerName` TEXT",
            "ALTER TABLE `$table` ADD COLUMN `ownerAvatarUrl` TEXT",
        )
    }

/**
 * 4 -> 5 (sharing): projects and yarns remember the caller's access (`access.role`, `derived`,
 * `can_edit`, `can_manage`). Existing rows keep NULL / 0, which means "the signed-in user's own" -
 * exactly what they were before - so no cached item, cursor or queued write changes. Owner columns
 * (added in 3 -> 4) are reused for the owner of a shared item.
 */
val MIGRATION_4_5: Migration =
    object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MIGRATION_4_5_STATEMENTS.forEach(db::execSQL)
        }
    }

internal val MIGRATION_4_5_STATEMENTS: List<String> =
    listOf("projects", "yarns").flatMap { table ->
        listOf(
            "ALTER TABLE `$table` ADD COLUMN `accessRole` TEXT",
            "ALTER TABLE `$table` ADD COLUMN `accessDerived` INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE `$table` ADD COLUMN `canEdit` INTEGER",
            "ALTER TABLE `$table` ADD COLUMN `canManage` INTEGER",
        )
    }

/**
 * 5 -> 6 (project status): projects remember their status for the list filter and the card badge.
 * Existing rows read as `in_progress`, exactly what every project was before the feature, so no
 * cached item, cursor or queued write changes. The next sync of an edited project brings the real
 * value.
 */
val MIGRATION_5_6: Migration =
    object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MIGRATION_5_6_STATEMENTS.forEach(db::execSQL)
        }
    }

internal val MIGRATION_5_6_STATEMENTS: List<String> =
    listOf("ALTER TABLE `projects` ADD COLUMN `status` TEXT NOT NULL DEFAULT 'in_progress'")

/**
 * 6 -> 7 (direct share relationship): projects cache `access.share_role` separately from effective
 * permissions. Refetch project deltas in both scopes so existing rows gain the metadata; preserve
 * all cached data, queued writes, and every non-project cursor.
 */
val MIGRATION_6_7: Migration =
    object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MIGRATION_6_7_STATEMENTS.forEach(db::execSQL)
        }
    }

internal val MIGRATION_6_7_STATEMENTS: List<String> =
    listOf(
        "ALTER TABLE `projects` ADD COLUMN `accessShareRole` TEXT",
        "DELETE FROM `sync_state` WHERE `entityType` IN ('project', 'project@all')",
    )

/**
 * 7 -> 8 (queue hardening): queued writes remember the `Idempotency-Key` of their CREATE, how many
 * replays failed and whether the server definitively rejected them. Existing CREATE rows get a
 * fresh random key (32 hex characters), so even a create queued by an older build is deduplicated
 * from its next retry on. Nothing is dropped or rewritten.
 */
val MIGRATION_7_8: Migration =
    object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MIGRATION_7_8_STATEMENTS.forEach(db::execSQL)
        }
    }

internal val MIGRATION_7_8_STATEMENTS: List<String> =
    listOf(
        "ALTER TABLE `pending_mutations` ADD COLUMN `idempotencyKey` TEXT",
        "ALTER TABLE `pending_mutations` ADD COLUMN `attemptCount` INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE `pending_mutations` ADD COLUMN `isFailed` INTEGER NOT NULL DEFAULT 0",
        "UPDATE `pending_mutations` SET `idempotencyKey` = lower(hex(randomblob(16))) " +
            "WHERE `operation` = 'create'",
    )

/**
 * 8 -> 9 (own media changes): a queued edit remembers the version of the item it was based on.
 * Edits already waiting keep NULL and behave as before. Nothing is dropped or rewritten.
 */
val MIGRATION_8_9: Migration =
    object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MIGRATION_8_9_STATEMENTS.forEach(db::execSQL)
        }
    }

internal val MIGRATION_8_9_STATEMENTS: List<String> =
    listOf("ALTER TABLE `pending_mutations` ADD COLUMN `baseJson` TEXT")

/**
 * 9 -> 10 (own edits): a queued edit remembers what was sent of it. Edits already waiting keep NULL
 * and behave as before. Nothing is dropped or rewritten.
 */
val MIGRATION_9_10: Migration =
    object : Migration(9, 10) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MIGRATION_9_10_STATEMENTS.forEach(db::execSQL)
        }
    }

internal val MIGRATION_9_10_STATEMENTS: List<String> =
    listOf("ALTER TABLE `pending_mutations` ADD COLUMN `sentJson` TEXT")
