package blue.anika.wolle.notify

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import blue.anika.wolle.IntentGuard
import blue.anika.wolle.data.api.v2.ImportJobDto
import blue.anika.wolle.data.export.DataExportNotifier
import blue.anika.wolle.data.export.DataRestoreNotifier
import blue.anika.wolle.data.export.ExportFormat
import blue.anika.wolle.data.export.RestoreFailure
import blue.anika.wolle.data.imports.ImportNotifier
import blue.anika.wolle.data.media.MediaUrlResolver
import blue.anika.wolle.data.settings.SettingsRepository
import blue.anika.wolle.data.settings.StricknaniCredentials
import blue.anika.wolle.data.timer.ProjectTimerReminderNotifier
import blue.anika.wolle.data.update.UpdateAvailableNotifier
import blue.anika.wolle.data.update.UpdateNotifier
import blue.anika.wolle.sync.SyncNotifier
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Every notification is clickable (android/AGENTS.md, "Notifications"): each notifier posts with a
 * content intent, and the ones that route through `MainActivity` carry the action, extras and the
 * installation's nonce (`IntentGuard`) that the exported activity requires. Runs in the JVM
 * (Robolectric), so it needs no emulator.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class NotifierContentIntentTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)

    @Before
    fun grantAndClear() {
        shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>())
            .grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        manager.cancelAll()
    }

    /** Runs [post] and asserts that what it showed has a content intent. */
    private fun assertPostsClickable(post: () -> Unit) {
        manager.cancelAll()
        post()
        val shown = manager.activeNotifications.filter { it.packageName == context.packageName }
        assertTrue("no notification was posted", shown.isNotEmpty())
        shown.forEach { assertNotNull("id ${it.id}", it.notification.contentIntent) }
    }

    private fun assertNonce(intent: android.content.Intent) {
        assertTrue(IntentGuard.isTrusted(context, intent))
    }

    @Test
    fun dataExport_backupsAndFileIntentsCarryActionExtrasAndNonce() {
        val notifier = DataExportNotifier(context)
        val backups = notifier.backupsIntent()
        assertEquals(DataExportNotifier.ACTION_OPEN_BACKUPS, backups.action)
        assertNonce(backups)

        val target = "content://example/archive.tar.gz".toUri()
        val file = notifier.fileIntent(target, ExportFormat.TarGz, encrypted = false)
        assertEquals(DataExportNotifier.ACTION_OPEN_EXPORT, file.action)
        assertEquals(target.toString(), file.getStringExtra(DataExportNotifier.EXTRA_EXPORT_URI))
        assertNonce(file)
    }

    @Test
    fun dataExport_postsWithAContentIntent() {
        val notifier = DataExportNotifier(context)
        assertPostsClickable {
            notifier.succeeded(
                Uri.parse("content://example/archive.tar.gz"),
                "archive.tar.gz",
                ExportFormat.TarGz,
            )
        }
        assertPostsClickable { notifier.scheduledDataFailed() }
    }

    @Test
    fun dataRestore_intentsAndNotificationsAreClickable() {
        val notifier = DataRestoreNotifier(context, DataExportNotifier(context))
        assertEquals(DataExportNotifier.ACTION_OPEN_BACKUPS, notifier.backupsIntent().action)
        assertNonce(notifier.backupsIntent())
        val projects = notifier.projectsIntent()
        assertEquals(SyncNotifier.ACTION_OPEN_SYNCED, projects.action)
        assertNonce(projects)

        assertPostsClickable { notifier.failed(RestoreFailure.Failed) }
        assertPostsClickable { notifier.progress(40) }
    }

    @Test
    fun import_draftIntentNamesTheDraftAndCarriesTheNonce() {
        val draft =
            ImportJobDto(id = "draft-1", target = "yarn", status = "ready", title = "Merino")
        val intent = ImportNotifier.draftIntent(context, draft)
        assertEquals(ImportNotifier.ACTION_OPEN_DRAFT, intent.action)
        assertEquals("draft-1", intent.getStringExtra(ImportNotifier.EXTRA_DRAFT_ID))
        assertEquals(true, intent.getBooleanExtra(ImportNotifier.EXTRA_DRAFT_YARN, false))
        assertNonce(intent)
    }

    @Test
    fun import_finishedPostsWithAContentIntent() = runBlocking {
        val notifier =
            ImportNotifier(
                context,
                NotificationImages(context),
                MediaUrlResolver(fakeSettings()),
            )
        manager.cancelAll()
        notifier.finished(ImportJobDto(id = "draft-2", status = "ready", title = "Socks"))
        val shown = manager.activeNotifications.filter { it.packageName == context.packageName }
        assertTrue(shown.isNotEmpty())
        shown.forEach { assertNotNull(it.notification.contentIntent) }
    }

    @Test
    fun updateAvailable_opensSettingsAbout() {
        val notifier = UpdateAvailableNotifier(context)
        val intent = notifier.updateIntent()
        assertEquals(UpdateAvailableNotifier.ACTION_OPEN_UPDATE, intent.action)
        assertNonce(intent)
        assertPostsClickable { notifier.show("99.0.0") }
    }

    @Test
    fun updateInstalled_opensTheApp() {
        val notifier = UpdateNotifier(context)
        assertPostsClickable { notifier.showInstalled() }
    }

    @Test
    fun projectTimerReminder_opensTheProject() = runBlocking {
        val settings = fakeSettings()
        val notifier =
            ProjectTimerReminderNotifier(
                context,
                settings,
                MediaUrlResolver(settings),
                NotificationImages(context),
            )
        manager.cancelAll()
        notifier.show(projectId = 7, projectName = "Socks", startedAtMillis = 1_000L)
        val shown = manager.activeNotifications.filter { it.packageName == context.packageName }
        assertTrue(shown.isNotEmpty())
        shown.forEach { assertNotNull(it.notification.contentIntent) }
    }

    /**
     * A [SettingsRepository] without its encrypted store: the AndroidKeyStore does not exist on the
     * JVM, and the notifiers only read the (empty) credentials from it.
     */
    private fun fakeSettings(): SettingsRepository {
        val unsafeField = sun.misc.Unsafe::class.java.getDeclaredField("theUnsafe")
        unsafeField.isAccessible = true
        val unsafe = unsafeField.get(null) as sun.misc.Unsafe
        val settings = unsafe.allocateInstance(SettingsRepository::class.java) as SettingsRepository
        val flow = kotlinx.coroutines.flow.MutableStateFlow(StricknaniCredentials("", ""))
        for (name in listOf("_credentials", "credentials")) {
            val field = SettingsRepository::class.java.getDeclaredField(name)
            field.isAccessible = true
            field.set(settings, flow)
        }
        return settings
    }
}
