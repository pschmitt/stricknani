package blue.anika.wolle.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import blue.anika.wolle.data.api.ApiCapabilities
import blue.anika.wolle.data.api.ProjectsApi
import blue.anika.wolle.data.api.SyncApi
import blue.anika.wolle.data.api.YarnsApi
import blue.anika.wolle.data.api.dto.AttachmentDto
import blue.anika.wolle.data.api.dto.ImageDto
import blue.anika.wolle.data.api.dto.ProjectDto
import blue.anika.wolle.data.api.dto.ProjectWriteRequest
import blue.anika.wolle.data.api.dto.YarnDto
import blue.anika.wolle.data.api.dto.YarnPhotoDto
import blue.anika.wolle.data.api.dto.YarnWriteRequest
import blue.anika.wolle.data.api.v2.MediaOrderRequest
import blue.anika.wolle.data.api.v2.MetaV2Api
import blue.anika.wolle.data.api.v2.ProjectsV2Api
import blue.anika.wolle.data.api.v2.SyncV2Api
import blue.anika.wolle.data.api.v2.TrashV2Api
import blue.anika.wolle.data.api.v2.YarnsV2Api
import blue.anika.wolle.data.db.AppDatabase
import blue.anika.wolle.data.media.MediaCacheEvictor
import blue.anika.wolle.data.repository.EveryoneScope
import blue.anika.wolle.data.repository.ProjectRepository
import blue.anika.wolle.data.repository.TrashRepository
import blue.anika.wolle.data.repository.YarnRepository
import blue.anika.wolle.data.repository.toEntity
import blue.anika.wolle.data.uploads.PendingUpload
import blue.anika.wolle.data.uploads.PendingUploadStore
import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.File
import java.util.Collections
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import retrofit2.Retrofit

/**
 * The whole way of a queued write: the real repositories, Room, dispatcher and engine against a
 * server that, like the real one, moves `updated_at` on every change of an item or its media and
 * rejects an update based on an older one.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class QueuedWriteReplayTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }
    private val server = VersionedServer(json)
    private lateinit var database: AppDatabase
    private lateinit var projects: ProjectRepository
    private lateinit var yarns: YarnRepository
    private lateinit var engine: WriteReplayEngine

    @Before
    fun setUp() {
        database =
            Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        server.http.start()
        val retrofit =
            Retrofit.Builder()
                .baseUrl(server.http.url("/"))
                // A dropped connection reaches the app, instead of OkHttp repeating the request.
                .client(OkHttpClient.Builder().retryOnConnectionFailure(false).build())
                .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                .build()
        val capabilities = ApiCapabilities(retrofit.create(MetaV2Api::class.java)) { "server\nkey" }
        val queue = database.pendingMutationDao()
        val scope =
            EveryoneScope(
                capabilities,
                database.syncStateDao(),
                database.projectDao(),
                database.yarnDao(),
                queue,
            )
        val evictor =
            object : MediaCacheEvictor {
                override suspend fun evict(paths: Collection<String>) = Unit
            }
        val uploads = PendingUploadStore(context)
        val projectsV2 = retrofit.create(ProjectsV2Api::class.java)
        val yarnsV2 = retrofit.create(YarnsV2Api::class.java)
        projects =
            ProjectRepository(
                database,
                database.projectDao(),
                database.syncStateDao(),
                retrofit.create(SyncApi::class.java),
                retrofit.create(SyncV2Api::class.java),
                retrofit.create(ProjectsApi::class.java),
                projectsV2,
                capabilities,
                queue,
                uploads,
                json,
                scope,
                evictor,
            )
        yarns =
            YarnRepository(
                database,
                database.yarnDao(),
                database.syncStateDao(),
                retrofit.create(SyncApi::class.java),
                retrofit.create(SyncV2Api::class.java),
                retrofit.create(YarnsApi::class.java),
                yarnsV2,
                capabilities,
                queue,
                uploads,
                json,
                scope,
                evictor,
            )
        val trash =
            TrashRepository(
                retrofit.create(TrashV2Api::class.java),
                projectsV2,
                yarnsV2,
                capabilities,
            )
        engine =
            WriteReplayEngine(
                queue,
                RepositoryWriteDispatcher(projects, yarns, trash, json),
                { _, _, _, _ -> },
            )
        runBlocking {
            database.projectDao().upsertAll(listOf(server.project.toEntity(json)))
            database.yarnDao().upsertAll(listOf(server.yarn.toEntity(json)))
        }
    }

    @After
    fun tearDown() {
        database.close()
        server.http.shutdown()
    }

    private suspend fun queue() = database.pendingMutationDao().getAll()

    private suspend fun cachedProject() = projects.decodeDetail(database.projectDao().getById(7)!!)

    private suspend fun cachedYarn() = yarns.decodeDetail(database.yarnDao().getById(9)!!)

    private fun pendingFile() =
        PendingUpload(
            path =
                File(context.cacheDir, "${UUID.randomUUID()}-photo.jpg")
                    .apply { writeText("photo") }
                    .absolutePath,
            fileName = "photo.jpg",
            contentType = "image/jpeg",
        )

    @Test
    fun `an edit made while the previous one is sent is sent too`() = runBlocking {
        projects.updateProject(PROJECT_ID, ProjectWriteRequest(name = "First"))
        server.duringNextUpdate = {
            projects.updateProject(PROJECT_ID, ProjectWriteRequest(name = "Second"))
        }

        assertFalse(engine.replayAll())

        assertEquals("Second", server.project.name)
        assertEquals("Second", cachedProject().name)
        assertEquals(0, database.pendingMutationDao().countAll())
    }

    @Test
    fun `a yarn edit made while the previous one is sent is sent too`() = runBlocking {
        yarns.updateYarn(YARN_ID, YarnWriteRequest(name = "First"))
        server.duringNextUpdate = {
            yarns.updateYarn(YARN_ID, YarnWriteRequest(name = "Second"))
        }

        assertFalse(engine.replayAll())

        assertEquals("Second", server.yarn.name)
        assertEquals("Second", cachedYarn().name)
        assertEquals(0, database.pendingMutationDao().countAll())
    }

    @Test
    fun `an order changed while the previous one is sent is sent too`() = runBlocking {
        projects.queueTitleImageOrder(PROJECT_ID, listOf(12, 11))
        server.duringNextUpdate = {
            projects.queueTitleImageOrder(PROJECT_ID, listOf(11, 12))
        }

        assertFalse(engine.replayAll())

        assertEquals(listOf(11, 12), server.project.images.map { it.id })
        assertEquals(0, database.pendingMutationDao().countAll())
    }

    @Test
    fun `deleting a photo before editing the project is not a conflict with oneself`() =
        runBlocking {
            projects.queueImageDelete(PROJECT_ID, 11)
            projects.updateProject(PROJECT_ID, ProjectWriteRequest(name = "Edited"))

            assertFalse(engine.replayAll())

            assertEquals("Edited", server.project.name)
            assertEquals(listOf(12), server.project.images.map { it.id })
            assertEquals(0, database.pendingMutationDao().countAll())
        }

    @Test
    fun `an edit saved while a photo uploads is not a conflict with oneself`() = runBlocking {
        projects.queueTitleImageUpload(PROJECT_ID, pendingFile())
        server.duringNextUpdate = {
            projects.updateProject(PROJECT_ID, ProjectWriteRequest(name = "Edited"))
        }

        engine.replayAll()
        // What was typed stays visible until it is sent.
        assertEquals("Edited", cachedProject().name)
        assertFalse(engine.replayAll())

        assertEquals("Edited", server.project.name)
        assertEquals(3, server.project.images.size)
        assertEquals(0, database.pendingMutationDao().countAll())
    }

    @Test
    fun `adding photos and removing a file before an edit is not a conflict with oneself`() =
        runBlocking {
            projects.queueTitleImageUpload(PROJECT_ID, pendingFile())
            projects.queueAttachmentDelete(PROJECT_ID, 21)
            projects.queueAttachmentUpload(PROJECT_ID, pendingFile())
            projects.updateProject(PROJECT_ID, ProjectWriteRequest(name = "Edited"))

            assertFalse(engine.replayAll())

            assertEquals("Edited", server.project.name)
            assertEquals(3, server.project.images.size)
            assertEquals(0, database.pendingMutationDao().countAll())
        }

    @Test
    fun `changing yarn photos before an edit is not a conflict with oneself`() = runBlocking {
        yarns.queuePhotoDelete(YARN_ID, 31)
        yarns.queuePhotoUpload(YARN_ID, pendingFile())
        yarns.queuePhotoOrder(YARN_ID, listOf(32))
        yarns.updateYarn(YARN_ID, YarnWriteRequest(name = "Edited"))

        assertFalse(engine.replayAll())

        assertEquals("Edited", server.yarn.name)
        assertEquals(0, database.pendingMutationDao().countAll())
    }

    @Test
    fun `an edit made elsewhere is still a conflict after an own photo change`() = runBlocking {
        projects.queueImageDelete(PROJECT_ID, 11)
        projects.updateProject(PROJECT_ID, ProjectWriteRequest(name = "Edited"))
        server.project = server.project.copy(description = "From the web", updatedAt = stamp(50))

        assertFalse(engine.replayAll())

        assertEquals("Cardigan", server.project.name)
        assertEquals("From the web", cachedProject().description)
        assertTrue(queue().isEmpty())
        assertEquals(1, database.pendingMutationDao().countAll())
    }

    @Test
    fun `an upload resent after a lost response is stored once`() = runBlocking {
        projects.queueTitleImageUpload(PROJECT_ID, pendingFile())
        projects.queueAttachmentUpload(PROJECT_ID, pendingFile())
        yarns.queuePhotoUpload(YARN_ID, pendingFile())
        server.loseResponses = 3

        repeat(4) { engine.replayAll() }

        assertEquals(3, server.project.images.size)
        assertEquals(2, server.project.attachments.size)
        assertEquals(3, server.yarn.photos.size)
        assertEquals(0, database.pendingMutationDao().countAll())
    }

    @Test
    fun `an edit after a photo whose answer got lost is not a conflict with oneself`() =
        runBlocking {
            // As in the editor: the photo is sent at once, and queued on Save because that failed.
            val photo = pendingFile()
            server.loseResponses = 1
            assertTrue(runCatching { projects.uploadTitleImageNow(PROJECT_ID, photo) }.isFailure)
            assertEquals(3, server.project.images.size)
            projects.updateProject(PROJECT_ID, ProjectWriteRequest(name = "Edited"))
            projects.queueTitleImageUpload(PROJECT_ID, photo)

            assertFalse(engine.replayAll())

            assertEquals("Edited", server.project.name)
            assertEquals(3, server.project.images.size)
            assertEquals(server.project, cachedProject())
            assertEquals(0, database.pendingMutationDao().countAll())
        }

    @Test
    fun `an edit without the photo whose answer got lost is not a conflict with oneself`() =
        runBlocking {
            server.loseResponses = 1
            runCatching { projects.uploadTitleImageNow(PROJECT_ID, pendingFile()) }
            // The photo was taken out of the form again, so nothing about it is queued.
            projects.updateProject(PROJECT_ID, ProjectWriteRequest(name = "Edited"))

            assertFalse(engine.replayAll())

            assertEquals("Edited", server.project.name)
            assertEquals(0, database.pendingMutationDao().countAll())
        }

    @Test
    fun `an edit behind queued media whose answers got lost is not a conflict with oneself`() =
        runBlocking {
            projects.queueAttachmentUpload(PROJECT_ID, pendingFile())
            projects.queueImageDelete(PROJECT_ID, 11)
            projects.queueTitleImageOrder(PROJECT_ID, listOf(12))
            projects.updateProject(PROJECT_ID, ProjectWriteRequest(name = "Edited"))
            // Each of the three is applied, but heard of only when it is sent again.
            repeat(3) {
                server.loseResponses = 1
                assertTrue(engine.replayAll())
            }

            assertFalse(engine.replayAll())

            assertEquals("Edited", server.project.name)
            assertEquals(2, server.project.attachments.size)
            assertEquals(listOf(12), server.project.images.map { it.id })
            assertEquals(0, database.pendingMutationDao().countAll())
        }

    @Test
    fun `a yarn edit before a photo whose answer got lost is not a conflict with oneself`() =
        runBlocking {
            yarns.queuePhotoUpload(YARN_ID, pendingFile())
            server.loseResponses = 1
            assertTrue(engine.replayAll())
            yarns.updateYarn(YARN_ID, YarnWriteRequest(name = "Edited"))

            assertFalse(engine.replayAll())

            assertEquals("Edited", server.yarn.name)
            assertEquals(3, server.yarn.photos.size)
            assertEquals(server.yarn, cachedYarn())
            assertEquals(0, database.pendingMutationDao().countAll())
        }

    @Test
    fun `an edit is not a conflict when the yarn could not be read after its photo`() =
        runBlocking {
            yarns.queuePhotoUpload(YARN_ID, pendingFile())
            yarns.updateYarn(YARN_ID, YarnWriteRequest(name = "Edited"))
            server.loseReadAfterUpload = true

            assertFalse(engine.replayAll())

            assertEquals("Edited", server.yarn.name)
            assertEquals(3, server.yarn.photos.size)
            assertEquals(0, database.pendingMutationDao().countAll())
        }

    @Test
    fun `an edit made elsewhere is still a conflict after a lost photo answer`() = runBlocking {
        val photo = pendingFile()
        server.loseResponses = 1
        runCatching { projects.uploadTitleImageNow(PROJECT_ID, photo) }
        server.project = server.project.copy(description = "From the web", updatedAt = stamp(50))
        projects.updateProject(PROJECT_ID, ProjectWriteRequest(name = "Edited"))
        projects.queueTitleImageUpload(PROJECT_ID, photo)

        assertFalse(engine.replayAll())

        assertEquals("Cardigan", server.project.name)
        assertEquals("From the web", cachedProject().description)
        assertEquals(3, server.project.images.size)
        assertTrue(queue().isEmpty())
        assertEquals(1, database.pendingMutationDao().countAll())
    }

    @Test
    fun `a yarn edit made elsewhere is still a conflict after a lost photo answer`() = runBlocking {
        yarns.queuePhotoUpload(YARN_ID, pendingFile())
        server.loseResponses = 1
        assertTrue(engine.replayAll())
        server.yarn = server.yarn.copy(notes = "From the web", updatedAt = stamp(50))
        yarns.updateYarn(YARN_ID, YarnWriteRequest(name = "Edited"))

        assertFalse(engine.replayAll())

        assertEquals("Merino", server.yarn.name)
        assertEquals("From the web", cachedYarn().notes)
        assertTrue(queue().isEmpty())
        assertEquals(1, database.pendingMutationDao().countAll())
    }

    @Test
    fun `an unread version does not turn an edit into a conflict while offline`() = runBlocking {
        val photo = pendingFile()
        server.loseResponses = 1
        runCatching { projects.uploadTitleImageNow(PROJECT_ID, photo) }
        projects.updateProject(PROJECT_ID, ProjectWriteRequest(name = "Edited"))
        projects.queueTitleImageUpload(PROJECT_ID, photo)
        // The refusal arrives, then the connection is gone before the project can be read.
        server.loseReads = 1

        assertTrue(engine.replayAll())
        assertEquals(2, queue().size)
        assertFalse(engine.replayAll())

        assertEquals("Edited", server.project.name)
        assertEquals(0, database.pendingMutationDao().countAll())
    }

    @Test
    fun `an edit after one whose answer got lost is not a conflict with oneself`() = runBlocking {
        projects.updateProject(PROJECT_ID, ProjectWriteRequest(name = "First"))
        server.loseUpdateResponses = 1
        assertTrue(engine.replayAll())
        assertEquals("First", server.project.name)
        projects.updateProject(PROJECT_ID, ProjectWriteRequest(name = "Second"))

        assertFalse(engine.replayAll())

        assertEquals("Second", server.project.name)
        assertEquals(server.project, cachedProject())
        assertEquals(0, database.pendingMutationDao().countAll())
    }

    @Test
    fun `an edit whose answer got lost is not a conflict when it is sent again`() = runBlocking {
        projects.updateProject(PROJECT_ID, ProjectWriteRequest(name = "Edited"))
        server.loseUpdateResponses = 2
        assertTrue(engine.replayAll())

        assertTrue(engine.replayAll())
        assertFalse(engine.replayAll())

        assertEquals("Edited", server.project.name)
        assertEquals(0, database.pendingMutationDao().countAll())
    }

    @Test
    fun `a yarn edit after one whose answer got lost is not a conflict with oneself`() =
        runBlocking {
            yarns.updateYarn(YARN_ID, YarnWriteRequest(name = "First"))
            server.loseUpdateResponses = 1
            assertTrue(engine.replayAll())
            yarns.updateYarn(YARN_ID, YarnWriteRequest(name = "Second"))

            assertFalse(engine.replayAll())

            assertEquals("Second", server.yarn.name)
            assertEquals(server.yarn, cachedYarn())
            assertEquals(0, database.pendingMutationDao().countAll())
        }

    @Test
    fun `an edit made elsewhere is still a conflict after a lost answer`() = runBlocking {
        projects.updateProject(PROJECT_ID, ProjectWriteRequest(name = "First"))
        server.loseUpdateResponses = 1
        assertTrue(engine.replayAll())
        server.project = server.project.copy(notes = "From the web", updatedAt = stamp(50))
        projects.updateProject(PROJECT_ID, ProjectWriteRequest(name = "Second"))

        assertFalse(engine.replayAll())

        assertEquals("First", server.project.name)
        assertEquals("From the web", cachedProject().notes)
        assertTrue(queue().isEmpty())
        assertEquals(1, database.pendingMutationDao().countAll())
    }

    @Test
    fun `a project whose create answer got lost is listed once until it is sent again`() =
        runBlocking {
            projects.createProject(ProjectWriteRequest(name = "Scarf "))
            server.loseCreateResponses = 1
            assertTrue(engine.replayAll())
            assertEquals(1, server.created.size)

            projects.sync()
            assertEquals(listOf(-1), projectIdsNamed("Scarf"))

            assertFalse(engine.replayAll())
            assertEquals(1, server.created.size)
            assertEquals(listOf(server.created.single().id), projectIdsNamed("Scarf"))
        }

    @Test
    fun `somebody else's project with the name of a waiting one is listed in the end`() =
        runBlocking {
            projects.createProject(ProjectWriteRequest(name = "Scarf"))
            server.created += server.project.copy(id = 70, name = "Scarf", updatedAt = stamp(40))
            projects.sync()
            assertEquals(listOf(-1), projectIdsNamed("Scarf"))

            assertFalse(engine.replayAll())
            projects.sync()

            assertEquals(server.created.map { it.id }.sorted(), projectIdsNamed("Scarf"))
            assertEquals(2, server.created.size)
        }

    private suspend fun projectIdsNamed(name: String) =
        database
            .projectDao()
            .observeAll()
            .first()
            .filter { it.name.trim() == name }
            .map { it.id }
            .sorted()

    @Test
    fun `two pulls at once do not download the same changes twice`() = runBlocking {
        listOf(async(Dispatchers.IO) { projects.sync() }, async(Dispatchers.IO) { projects.sync() })
            .awaitAll()

        assertEquals(listOf(null, stamp(1)), server.projectPulls)
    }

    private companion object {
        const val PROJECT_ID = 7
        const val YARN_ID = 9
    }
}

/** One project and one yarn, with the version check of `src/projects.rs` and `src/yarns.rs`. */
private class VersionedServer(private val json: Json) {
    val http = MockWebServer()
    private val encoder = Json { encodeDefaults = true }
    private var version = 1

    /** Runs once while an update, order or photo upload is in flight, before it is answered. */
    var duringNextUpdate: (suspend () -> Unit)? = null

    /** This many media changes are applied, but the connection drops before the app hears of it. */
    var loseResponses = 0

    /** This many edits are applied, but the connection drops before the app hears of it. */
    var loseUpdateResponses = 0

    /** This many creates are stored, but the connection drops before the app hears of it. */
    var loseCreateResponses = 0

    /** Projects besides [project], as a pull returns them. */
    val created: MutableList<ProjectDto> = Collections.synchronizedList(mutableListOf())

    /** This many reads of the project or the yarn fail. */
    var loseReads = 0

    /** The next upload is answered, but the read that follows it fails. */
    var loseReadAfterUpload = false

    /** What each upload key stored, as the real server remembers it. */
    private val uploadsByKey = mutableMapOf<String, MockResponse>()

    /** The `since` of every pull of projects. */
    val projectPulls: MutableList<String?> = Collections.synchronizedList(mutableListOf())

    @Volatile
    var project =
        ProjectDto(
            id = 7,
            name = "Cardigan",
            isAiEnhanced = false,
            isFavorite = false,
            createdAt = stamp(0),
            updatedAt = stamp(1),
            images = listOf(image(11), image(12)),
            attachments = listOf(attachment(21)),
        )

    @Volatile
    var yarn =
        YarnDto(
            id = 9,
            name = "Merino",
            isAiEnhanced = false,
            isFavorite = false,
            createdAt = stamp(0),
            updatedAt = stamp(1),
            photos = listOf(photo(31), photo(32)),
        )

    init {
        http.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val response = answer(request)
                    val path = request.requestUrl!!.encodedPath
                    val isMedia =
                        request.method != "GET" &&
                            listOf("/images/", "/photos", "/attachments").any { it in path }
                    if (request.method == "POST" && loseReadAfterUpload) {
                        loseReadAfterUpload = false
                        loseReads = 1
                    }
                    if (
                        request.method == "PUT" &&
                            path.contains(Regex("/(projects|yarns)/\\d+$")) &&
                            response.status.contains("200") &&
                            loseUpdateResponses > 0
                    ) {
                        loseUpdateResponses--
                        return dropped()
                    }
                    if (
                        request.method == "POST" &&
                            path.endsWith("/projects") &&
                            loseCreateResponses > 0
                    ) {
                        loseCreateResponses--
                        return dropped()
                    }
                    if (isMedia && loseResponses > 0) {
                        loseResponses--
                        return dropped()
                    }
                    if (
                        request.method == "GET" &&
                            path.contains(Regex("/(projects|yarns)/\\d+$")) &&
                            loseReads > 0
                    ) {
                        loseReads--
                        return dropped()
                    }
                    return response
                }
            }
    }

    private fun next() = stamp(++version)

    private fun answer(request: RecordedRequest): MockResponse {
        val path = request.requestUrl!!.encodedPath.removePrefix("/api/v2")
        val id = path.substringAfterLast('/').toIntOrNull()
        return when ("${request.method} ${path.replace(Regex("/\\d+$"), "/#")}") {
            "GET /meta" -> data("""{"user":{"id":1,"email":"knitter@example.test"}}""")
            "GET /sync/projects" -> {
                val since = request.requestUrl!!.queryParameter("since")
                projectPulls += since
                val changed = created.filter { since == null || it.updatedAt > since }
                val serverTime = (created.map { it.updatedAt } + stamp(1)).max()
                Thread.sleep(200)
                data(
                    """{"updated":${encoder.encodeToString(changed)},"deleted_ids":[],"server_time":"$serverTime","next_cursor":null,"full_resync_required":false}"""
                )
            }
            "POST /projects" ->
                upload(request) {
                    val body = json.decodeFromString<ProjectWriteRequest>(request.body.readUtf8())
                    val added =
                        ProjectDto(
                            id = 100 + version,
                            name = body.name.trim(),
                            isAiEnhanced = false,
                            isFavorite = false,
                            createdAt = stamp(version),
                            updatedAt = next(),
                        )
                    created += added
                    data(encoder.encodeToString(added))
                }
            "GET /projects/#" -> data(encoder.encodeToString(project))
            "GET /yarns/#" -> data(encoder.encodeToString(yarn))
            "PUT /projects/#" -> {
                val body = json.decodeFromString<ProjectWriteRequest>(request.body.readUtf8())
                inFlight()
                if (body.expectedUpdatedAt != project.updatedAt)
                    return conflict(encoder.encodeToString(project))
                project = project.copy(name = body.name, updatedAt = next())
                data(encoder.encodeToString(project))
            }
            "PUT /yarns/#" -> {
                val body = json.decodeFromString<YarnWriteRequest>(request.body.readUtf8())
                inFlight()
                if (body.expectedUpdatedAt != yarn.updatedAt)
                    return conflict(encoder.encodeToString(yarn))
                yarn = yarn.copy(name = body.name, updatedAt = next())
                data(encoder.encodeToString(yarn))
            }
            "PUT /projects/7/images/order" -> {
                val ids = json.decodeFromString<MediaOrderRequest>(request.body.readUtf8()).ids
                inFlight()
                project =
                    project.copy(
                        images = ids.map { wanted -> project.images.first { it.id == wanted } },
                        updatedAt = next(),
                    )
                data("""{"ids":$ids,"updated_at":"${project.updatedAt}"}""")
            }
            "PUT /yarns/9/photos/order" -> MockResponse().setResponseCode(422).setBody("{}")
            "DELETE /projects/7/images/#" -> {
                project =
                    project.copy(
                        images = project.images.filterNot { it.id == id },
                        updatedAt = next(),
                    )
                MockResponse().setResponseCode(204)
            }
            "DELETE /projects/7/attachments/#" -> {
                project =
                    project.copy(
                        attachments = project.attachments.filterNot { it.id == id },
                        updatedAt = next(),
                    )
                MockResponse().setResponseCode(204)
            }
            "DELETE /yarns/9/photos/#" -> {
                yarn = yarn.copy(photos = yarn.photos.filterNot { it.id == id }, updatedAt = next())
                MockResponse().setResponseCode(204)
            }
            "POST /projects/7/images/title" ->
                upload(request) {
                    inFlight()
                    val added = image(100 + version)
                    project = project.copy(images = project.images + added, updatedAt = next())
                    data(encoder.encodeToString(added))
                }
            "POST /projects/7/attachments" ->
                upload(request) {
                    val added = attachment(100 + version)
                    project =
                        project.copy(attachments = project.attachments + added, updatedAt = next())
                    data(encoder.encodeToString(added))
                }
            "POST /yarns/9/photos" ->
                upload(request) {
                    val added = photo(100 + version)
                    yarn = yarn.copy(photos = yarn.photos + added, updatedAt = next())
                    data(encoder.encodeToString(added))
                }
            else -> MockResponse().setResponseCode(404).setBody("{}")
        }
    }

    private fun upload(request: RecordedRequest, store: () -> MockResponse): MockResponse {
        val key = request.getHeader("Idempotency-Key")
        uploadsByKey[key]?.let {
            return it
        }
        val stored = store()
        if (key != null) uploadsByKey[key] = stored
        return stored
    }

    private fun dropped() = MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)

    private fun inFlight() {
        val action = duringNextUpdate ?: return
        duringNextUpdate = null
        runBlocking { action() }
    }

    private fun data(body: String) = MockResponse().setBody("""{"data":$body}""")

    private fun conflict(current: String) =
        MockResponse()
            .setResponseCode(409)
            .setBody("""{"error":{"code":"conflict","message":"newer","current":$current}}""")

    private fun image(id: Int) =
        ImageDto(
            id = id,
            url = "/media/$id.jpg",
            thumbnailUrl = "/media/thumb-$id.jpg",
            altText = "",
            imageType = "title",
            isTitleImage = true,
            isStitchSample = false,
        )

    private fun attachment(id: Int) =
        AttachmentDto(
            id = id,
            filename = "$id.pdf",
            originalFilename = "pattern.pdf",
            contentType = "application/pdf",
            sizeBytes = 5,
            url = "/media/$id.pdf",
        )

    private fun photo(id: Int) =
        YarnPhotoDto(
            id = id,
            url = "/media/$id.jpg",
            thumbnailUrl = "/media/thumb-$id.jpg",
            altText = "",
            isPrimary = false,
        )
}

private fun stamp(version: Int) = "2026-01-01T00:%02d:%02dZ".format(version / 60, version % 60)
