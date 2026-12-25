package blue.anika.wolle.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The migration chain on real SQLite, in the JVM (Robolectric): the file is built at an old version
 * from Room's exported schema (`app/schemas`, what Room's own MigrationTestHelper reads too), the
 * real migrations run, and Room's builder opens the result, which validates the schema. The
 * instrumented [AppDatabaseMigrationTest] covers the same on a device; no emulator is needed here.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class AppDatabaseMigrationJvmTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private val allMigrations =
        arrayOf(
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
            MIGRATION_6_7,
            MIGRATION_7_8,
            MIGRATION_8_9,
            MIGRATION_9_10,
        )

    /** Creates [name] at [version] from the exported schema, then lets [seed] insert rows. */
    private fun createAt(version: Int, name: String, seed: (SQLiteDatabase) -> Unit) {
        val schema =
            Json.parseToJsonElement(
                    File("schemas/blue.anika.wolle.data.db.AppDatabase/$version.json").readText()
                )
                .jsonObject["database"]!!
                .jsonObject
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()
        file.delete()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            schema["entities"]!!
                .jsonArray
                .map { it.jsonObject }
                .forEach { entity ->
                    val table = entity["tableName"]!!.jsonPrimitive.content
                    db.execSQL(
                        entity["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table)
                    )
                    (entity["indices"] as? JsonArray)
                        ?.map { it as JsonObject }
                        ?.forEach { index ->
                            db.execSQL(
                                index["createSql"]!!
                                    .jsonPrimitive
                                    .content
                                    .replace("\${TABLE_NAME}", table)
                            )
                        }
                }
            schema["setupQueries"]!!.jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
            db.version = version
            seed(db)
        } finally {
            db.close()
        }
    }

    private fun open(name: String): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(*allMigrations)
            .fallbackToDestructiveMigrationFrom(true, 1, 2)
            .allowMainThreadQueries()
            .build()

    @Test
    fun migrate7To8_keepsTheQueueKeysQueuedCreatesAndDefaultsTheNewColumns() {
        createAt(7, "m78") { db ->
            db.execSQL(
                "INSERT INTO pending_mutations (entityType, operation, localId, payloadJson, " +
                    "createdAt, lastErrorMessage, isConflict) " +
                    "VALUES ('project', 'create', -1, '{\"name\":\"New\"}', 1000, NULL, 0)"
            )
            db.execSQL(
                "INSERT INTO pending_mutations (entityType, operation, localId, payloadJson, " +
                    "createdAt, lastErrorMessage, isConflict) " +
                    "VALUES ('project', 'update', 5, '{}', 2000, 'timeout', 0)"
            )
        }
        val database = open("m78")
        try {
            database.openHelper.writableDatabase
                .query(
                    "SELECT operation, localId, payloadJson, lastErrorMessage, idempotencyKey, " +
                        "attemptCount, isFailed FROM pending_mutations ORDER BY id"
                )
                .use { c ->
                    assertTrue(c.moveToFirst())
                    assertEquals("create", c.getString(0))
                    assertEquals(-1, c.getInt(1))
                    assertEquals("{\"name\":\"New\"}", c.getString(2))
                    // A create queued before the key existed gets one now.
                    assertEquals(32, c.getString(4).length)
                    assertEquals(0, c.getInt(5))
                    assertEquals(0, c.getInt(6))
                    assertTrue(c.moveToNext())
                    assertEquals("update", c.getString(0))
                    assertEquals("timeout", c.getString(3))
                    assertTrue(c.isNull(4))
                    assertEquals(0, c.getInt(5))
                    assertEquals(0, c.getInt(6))
                }
        } finally {
            database.close()
        }
    }

    @Test
    fun migrate8To9_keepsAQueuedEditWithoutABase() = runBlocking {
        createAt(8, "m89") { db ->
            db.execSQL(
                "INSERT INTO pending_mutations (entityType, operation, localId, payloadJson, " +
                    "createdAt, lastErrorMessage, isConflict, attemptCount) " +
                    "VALUES ('project', 'update', 5, '{}', 2000, 'timeout', 0, 2)"
            )
        }
        val database = open("m89")
        try {
            val queued = database.pendingMutationDao().getAll().single()
            assertEquals("{}", queued.payloadJson)
            assertEquals(2, queued.attemptCount)
            assertEquals(null, queued.baseJson)
        } finally {
            database.close()
        }
    }

    @Test
    fun migrateFrom3_throughEveryMigrationKeepsTheQueuedWriteAndOpensWithRoom() = runBlocking {
        createAt(3, "m38") { db ->
            db.execSQL(
                "INSERT INTO projects (id, name, category, tagsJson, isFavorite, updatedAt, " +
                    "previewUrl, detailJson) VALUES (5, 'Socks', NULL, '[]', 0, 1000, NULL, '{}')"
            )
            db.execSQL(
                "INSERT INTO pending_mutations (entityType, operation, localId, payloadJson, " +
                    "createdAt, lastErrorMessage, isConflict) " +
                    "VALUES ('project', 'create', -1, '{\"name\":\"Queued\"}', 3000, NULL, 0)"
            )
        }
        val database = open("m38")
        try {
            val queued = database.pendingMutationDao().getAll()
            assertEquals(1, queued.size)
            assertEquals("create", queued.single().operation)
            assertEquals("{\"name\":\"Queued\"}", queued.single().payloadJson)
            assertEquals(32, queued.single().idempotencyKey!!.length)
            assertEquals(5, database.projectDao().getById(5)!!.id)
        } finally {
            database.close()
        }
    }
}
