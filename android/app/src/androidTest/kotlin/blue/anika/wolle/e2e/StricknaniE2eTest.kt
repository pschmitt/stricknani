package blue.anika.wolle.e2e

import android.Manifest
import android.content.ContentValues
import android.os.Build
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText as hasTextMatcher
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.printToLog
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import blue.anika.wolle.MainActivity
import blue.anika.wolle.ui.common.DESTRUCTIVE_DELETE_DIALOG_TAG
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.regex.Pattern
import org.json.JSONObject
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Shared fixture contract and wait helpers for the PR smoke and manual full lanes. */
abstract class StricknaniE2eTest {
    @get:Rule val composeRule = createAndroidComposeRule<MainActivity>()

    protected val baseUrl: String
        get() = requiredArgument("e2e_base_url")

    protected val token: String
        get() = requiredArgument("e2e_token")

    protected fun connectToFixture() {
        // Instrumentation methods share the installed app's DataStore and Room database. The
        // first method sees onboarding, while later methods start on the already-configured Home
        // graph. Wait for either state and only submit credentials when onboarding is visible.
        composeRule.waitUntil(120_000) {
            hasTag("e2e-onboarding-server-url") || hasText("Projects")
        }
        if (hasTag("e2e-onboarding-server-url")) {
            // Step 1 asks for the address; step 2 opens in password mode, and its mode chips sit
            // below the fold on the small CI emulator: scroll to the chip, or the click lands
            // off-screen and is lost. Invoke click actions directly: a touch click on a chip was
            // observed to be swallowed on the CI emulator.
            composeRule
                .onNodeWithTag("e2e-onboarding-server-url")
                .performScrollTo()
                .performTextInput(baseUrl)
            composeRule
                .onNodeWithTag("onboarding-continue")
                .performScrollTo()
                .performSemanticsAction(SemanticsActions.OnClick)
            acceptCleartextWarning()
            composeRule.waitUntil(30_000) { hasTag("onboarding-mode-manual") }
            composeRule
                .onNodeWithTag("onboarding-mode-manual")
                .performScrollTo()
                .performSemanticsAction(SemanticsActions.OnClick)
            try {
                composeRule.waitUntil(30_000) { hasTag("e2e-onboarding-api-token") }
            } catch (failure: ComposeTimeoutException) {
                // Pre-credential UI tree only: nothing secret has been typed yet.
                val tags =
                    listOf(
                            "onboarding-mode-manual",
                            "onboarding-mode-password",
                            "onboarding-email",
                            "onboarding-continue",
                            "e2e-onboarding-api-token",
                        )
                        .joinToString(" ") { tag ->
                            val nodes =
                                composeRule
                                    .onAllNodesWithTag(tag, useUnmergedTree = true)
                                    .fetchSemanticsNodes()
                            val disabled = nodes.count { SemanticsProperties.Disabled in it.config }
                            "$tag=${nodes.size}/disabled$disabled"
                        }
                throw AssertionError("Manual onboarding fields never appeared: $tags", failure)
            }
            composeRule
                .onNodeWithTag("e2e-onboarding-api-token")
                .performScrollTo()
                .performTextInput(token)
            grantNotificationPermission()
            composeRule.onNodeWithText("Connect").performScrollTo().performClick()
        }
        // Home does not render arbitrary yarns; the full journeys navigate to Projects/Yarns
        // before asserting fixture rows. The bottom-navigation label is the stable configured
        // state marker.
        waitForText("Projects", timeoutMillis = 120_000)
    }

    /**
     * The fixture runs on plain http:// at a local address, so Continue first asks to confirm the
     * unencrypted connection. Accept it when it shows; the sign-in page follows.
     */
    protected fun acceptCleartextWarning() {
        composeRule.waitUntil(30_000) {
            hasTag("onboarding-cleartext-continue") || hasTag("onboarding-mode-manual")
        }
        if (hasTag("onboarding-cleartext-continue")) {
            composeRule
                .onNodeWithTag("onboarding-cleartext-continue")
                .performSemanticsAction(SemanticsActions.OnClick)
        }
    }

    /**
     * Before the app asks: the system dialog would pause the activity, and the compose rule only
     * sees resumed activities.
     */
    protected fun grantNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            InstrumentationRegistry.getInstrumentation()
                .uiAutomation
                .executeShellCommand(
                    "pm grant blue.anika.wolle.debug ${Manifest.permission.POST_NOTIFICATIONS}"
                )
                .close()
        }
    }

    protected fun waitForText(text: String, timeoutMillis: Long = 30_000) {
        try {
            composeRule.waitUntil(timeoutMillis) { hasText(text) }
        } catch (failure: ComposeTimeoutException) {
            throw AssertionError(
                "Timed out waiting for text '$text' after ${timeoutMillis}ms",
                failure,
            )
        }
    }

    protected fun hasTag(tag: String): Boolean =
        // Momentarily false (rather than propagating) while returning from an external Activity
        // (e.g. the system photo picker): our Activity has not finished resuming yet, so there is
        // no Compose hierarchy to query. The caller's waitUntil polls again on the next frame.
        runCatching {
                composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
            }
            .getOrDefault(false)

    private fun hasText(text: String): Boolean =
        runCatching {
                composeRule
                    .onAllNodesWithText(text, substring = false, useUnmergedTree = true)
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }
            .getOrDefault(false)

    protected fun clickTextWithAction(text: String) {
        val candidates = composeRule.onAllNodesWithText(text)
        val index =
            candidates.fetchSemanticsNodes().indexOfFirst { node ->
                node.config.contains(SemanticsActions.OnClick)
            }
        check(index >= 0) { "$text is missing click semantics" }
        candidates[index].performClick()
    }

    /**
     * Taps Save once and waits for the editor to close. The button moves up with the keyboard, so
     * it has to stand still first, or the tap goes to where it was.
     */
    protected fun saveEditor() {
        val save = hasTextMatcher("Save") and hasClickAction()
        var last = composeRule.onNode(save).getUnclippedBoundsInRoot()
        var settledSince = SystemClock.elapsedRealtime()
        composeRule.waitUntil(30_000) {
            val now = composeRule.onNode(save).getUnclippedBoundsInRoot()
            if (now != last) {
                last = now
                settledSince = SystemClock.elapsedRealtime()
            }
            SystemClock.elapsedRealtime() - settledSince >= SETTLED_MILLIS
        }
        composeRule.onNode(save).performClick()
        composeRule.waitUntil(30_000) {
            !hasTag("e2e-project-editor-form") && !hasTag("e2e-yarn-editor-form")
        }
    }

    /** Edit sits in the detail screen's More menu (SNA-103). */
    protected fun clickEditFromMenu() {
        composeRule.waitUntil(30_000) {
            runCatching {
                    composeRule
                        .onAllNodesWithContentDescription("More actions")
                        .fetchSemanticsNodes()
                        .isNotEmpty()
                }
                .getOrDefault(false)
        }
        composeRule.onNodeWithContentDescription("More actions").performClick()
        waitForText("Edit")
        composeRule.onNodeWithText("Edit").performClick()
    }

    protected fun openProjects() {
        composeRule.onNodeWithText("Projects").performClick()
        waitForText("Search")
        composeRule
            .onNodeWithTag("e2e-projects-list")
            .performScrollToNode(hasTextMatcher("Heirloom Baby Blanket"))
        waitForText("Heirloom Baby Blanket", timeoutMillis = 120_000)
    }

    protected fun openHeirloomProject() {
        openProjects()
        composeRule.onNodeWithText("Heirloom Baby Blanket").performClick()
        waitForText("Heirloom Baby Blanket")
        // The pattern card (description) is part of the seeded project.
        composeRule
            .onNodeWithTag("e2e-project-detail")
            .performScrollToNode(hasTextMatcher("Pattern"))
        waitForText("Pattern", timeoutMillis = 120_000)
    }

    protected fun openSettingsAccount() {
        // Settings live under the More tab (a "Settings" section whose first row is Account).
        composeRule.onNodeWithText("More").performClick()
        waitForText("Settings")
        composeRule.onNodeWithTag("more-account").performScrollTo().performClick()
        // The Account page is a long lazy list: the connection card exists only once scrolled to.
        composeRule
            .onNodeWithTag("account-settings-list")
            .performScrollToNode(hasTextMatcher("Server URL"))
        waitForText("Server URL")
        waitForText(baseUrl)
    }

    /**
     * Searches projects, yarns and pages from the More tab's search button (the command palette;
     * the bottom bar has no Search tab by default) and opens the yarn it finds.
     */
    protected fun findYarnBySearch(term: String, yarnName: String, onResults: () -> Unit) {
        composeRule.onNodeWithText("More").performClick()
        composeRule.waitUntil(30_000) { hasTag("more-search") }
        composeRule.onNodeWithTag("more-search").performClick()
        composeRule.waitUntil(30_000) { hasTag("e2e-palette-field") }
        composeRule.onNodeWithTag("e2e-palette-field").performTextInput(term)
        // An empty palette already lists the recent items: wait until the search left out the
        // project, or the click goes to where the yarn was before.
        fun inResults(name: String) =
            composeRule.onAllNodes(
                hasTextMatcher(name) and hasAnyAncestor(hasTestTag("palette-list"))
            )
        composeRule.waitUntil(30_000) {
            inResults(yarnName).fetchSemanticsNodes().size == 1 &&
                inResults("Heirloom Baby Blanket").fetchSemanticsNodes().isEmpty()
        }
        onResults()
        inResults(yarnName).onFirst().performClick()
        composeRule.waitUntil(30_000) { hasTag("e2e-yarn-detail") }
        waitForText(yarnName)
    }

    /** Opens More, Keeping up to date: how many local changes still wait for the server. */
    protected fun openSyncStatus() {
        composeRule.onNodeWithText("More").performClick()
        waitForText("Settings")
        composeRule
            .onNodeWithTag("settings-list")
            .performScrollToNode(hasTextMatcher("Keeping up to date"))
        composeRule.onNodeWithText("Keeping up to date").performClick()
        waitForText("Sync now")
    }

    /** The changes are kept on the phone and wait for a connection. */
    protected fun assertWaitingForConnection(changes: Int) {
        openSyncStatus()
        waitForText("Changes waiting to upload: $changes")
        waitForText(
            "Sync is queued and needs a network connection. Your changes remain on this device."
        )
    }

    protected fun setAirplaneMode(device: UiDevice, enabled: Boolean) {
        val command =
            if (enabled) "cmd connectivity airplane-mode enable"
            else "cmd connectivity airplane-mode disable"
        InstrumentationRegistry.getInstrumentation()
            .uiAutomation
            .executeShellCommand(command)
            .close()
    }

    protected fun namedItem(path: String, name: String): JSONObject? {
        val items = fixtureObject(path).getJSONArray("items")
        return (0 until items.length()).firstNotNullOfOrNull { index ->
            items.getJSONObject(index).takeIf { it.getString("name") == name }
        }
    }

    protected fun awaitFixture(description: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + FIXTURE_TIMEOUT_MILLIS
        var lastFailure: Throwable? = null
        while (SystemClock.elapsedRealtime() < deadline) {
            try {
                if (condition()) return
            } catch (failure: Throwable) {
                lastFailure = failure
            }
            Thread.sleep(FIXTURE_POLL_INTERVAL_MILLIS)
        }
        throw AssertionError("Timed out waiting for $description", lastFailure)
    }

    protected fun fixtureObject(path: String): JSONObject {
        val connection = fixtureConnection(path)
        return connection.useResponse { status, body ->
            check(status in 200..299) { "Fixture request $path failed with HTTP $status: $body" }
            JSONObject(body)
        }
    }

    protected fun fixtureStatus(path: String): Int =
        fixtureConnection(path).useResponse { status, _ -> status }

    private fun fixtureConnection(path: String): HttpURLConnection =
        (URL("${baseUrl.trimEnd('/')}/${path.trimStart('/')}").openConnection()
                as HttpURLConnection)
            .apply {
                requestMethod = "GET"
                setRequestProperty("Authorization", "Bearer $token")
                connectTimeout = FIXTURE_CONNECT_TIMEOUT_MILLIS
                readTimeout = FIXTURE_CONNECT_TIMEOUT_MILLIS
            }

    private inline fun <T> HttpURLConnection.useResponse(
        block: (status: Int, body: String) -> T
    ): T =
        try {
            val status = responseCode
            val body =
                (if (status in 200..399) inputStream else errorStream)
                    ?.bufferedReader()
                    ?.use { it.readText() }
                    .orEmpty()
            block(status, body)
        } finally {
            disconnect()
        }

    private fun requiredArgument(name: String): String =
        androidx.test.platform.app.InstrumentationRegistry.getArguments()
            .getString(name)
            ?.takeIf(String::isNotBlank) ?: error("$name instrumentation argument is required")

    protected companion object {
        const val SETTLED_MILLIS = 700L
        const val FIXTURE_TIMEOUT_MILLIS = 120_000L
        const val FIXTURE_POLL_INTERVAL_MILLIS = 500L
        const val FIXTURE_CONNECT_TIMEOUT_MILLIS = 5_000
    }
}

@RunWith(AndroidJUnit4::class)
class StricknaniSmokeTest : StricknaniE2eTest() {
    @Test
    fun onboardingSyncDetailAndSettings() {
        connectToFixture()
        captureE2eScreenshot("smoke-01-home")

        openHeirloomProject()
        captureE2eScreenshot("smoke-02-project-detail")

        composeRule.onNodeWithContentDescription("Back").performClick()
        openSettingsAccount()
        captureE2eScreenshot("smoke-03-settings-account")
    }
}

@RunWith(AndroidJUnit4::class)
class StricknaniFullE2eTest : StricknaniE2eTest() {
    @Test
    fun cachedBrowsingSearchAndSettings() {
        connectToFixture()
        captureE2eScreenshot("full-01-home")

        openHeirloomProject()
        composeRule.onNodeWithContentDescription("Back").performClick()

        findYarnBySearch("Riverbend", "Riverbend Merino DK") {
            captureE2eScreenshot("full-02-search")
        }

        composeRule.onNodeWithText("More").performClick()
        waitForText("Settings")
        captureE2eScreenshot("full-03-settings")
    }
}

/**
 * An edit made offline survives a restart of the app and reaches the server afterwards. The two
 * methods are one journey: `run-e2e-tests.sh` runs them in this order as separate instrumentation
 * runs and keeps the app installed in between, so the second one starts in a new process with
 * nothing but what the first one left on disk. The device stays offline from one to the other.
 */
@RunWith(AndroidJUnit4::class)
class StricknaniQueuedEditE2eTest : StricknaniE2eTest() {
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Test
    fun cachedBrowsingAndQueuedEditSurviveOfflineMode() {
        connectToFixture()
        openHeirloomProject()

        setAirplaneMode(device, enabled = true)
        try {
            // The detail remains available from Room while the server is unreachable.
            clickEditFromMenu()
            waitForText("Edit project")
            composeRule
                .onNodeWithTag("e2e-project-editor-form")
                .performScrollToNode(hasTestTag("e2e-project-editor-description"))
            composeRule
                .onNodeWithTag("e2e-project-editor-description")
                .performTextReplacement(QUEUED_DESCRIPTION)
            saveEditor()
            composeRule.waitUntil(30_000) {
                runCatching {
                        composeRule.onNodeWithTag("e2e-project-detail").assertIsDisplayed()
                        true
                    }
                    .getOrDefault(false)
            }
            composeRule
                .onNodeWithTag("e2e-project-detail")
                .performScrollToNode(hasTextMatcher(QUEUED_DESCRIPTION, substring = true))
            composeRule.onNodeWithText(QUEUED_DESCRIPTION, substring = true).assertIsDisplayed()

            // Returning to the cached list and Home proves both the read path and pending-write
            // status survive without a network response. Keep the seeded name stable because
            // other full-lane journeys use it as a project-list navigation marker.
            composeRule.onNodeWithText("Projects").performClick()
            composeRule
                .onNodeWithTag("e2e-projects-list")
                .performScrollToNode(hasTextMatcher("Heirloom Baby Blanket"))
            waitForText("Heirloom Baby Blanket")
            composeRule.onNodeWithText("Home").performClick()
            waitForText("Heirloom Baby Blanket")
            assertWaitingForConnection(changes = 1)
            captureE2eScreenshot("full-04-offline-queued-edit")
            assertNotEquals(QUEUED_DESCRIPTION, serverDescription())
        } catch (failure: Throwable) {
            setAirplaneMode(device, enabled = false)
            throw failure
        }
    }

    @Test
    fun queuedEditReachesTheServerAfterRestartAndReconnect() {
        try {
            // Still offline: what is shown now can only come from the phone's own storage.
            waitForText("Projects", timeoutMillis = 120_000)
            assertWaitingForConnection(changes = 1)
            openHeirloomProject()
            composeRule
                .onNodeWithTag("e2e-project-detail")
                .performScrollToNode(hasTextMatcher(QUEUED_DESCRIPTION, substring = true))
            composeRule.onNodeWithText(QUEUED_DESCRIPTION, substring = true).assertIsDisplayed()
            assertNotEquals(QUEUED_DESCRIPTION, serverDescription())
        } finally {
            setAirplaneMode(device, enabled = false)
        }

        awaitFixture("queued description on the server") {
            serverDescription() == QUEUED_DESCRIPTION
        }
        // More opens on the page it was left on, the sync status.
        composeRule.onNodeWithText("More").performClick()
        waitForText("Changes waiting to upload: 0", timeoutMillis = 60_000)
        captureE2eScreenshot("full-05-queued-edit-sent")
    }

    private fun serverDescription(): String {
        val project =
            checkNotNull(namedItem("api/v1/projects?limit=100", "Heirloom Baby Blanket")) {
                "The seeded project is missing on the server"
            }
        return fixtureObject("api/v1/projects/${project.getInt("id")}").getString("description")
    }

    private companion object {
        const val QUEUED_DESCRIPTION = "Offline queued description"
    }
}

/**
 * Exercises the actual outbox, not just the cached UI: a create plus dependent upload is queued
 * while offline, then reaches the disposable server after connectivity returns. The follow-up
 * project journey covers the same queued create/update/delete contract through both editors.
 */
@RunWith(AndroidJUnit4::class)
class StricknaniLiveWriteE2eTest : StricknaniE2eTest() {
    @Test
    fun queuedWritesAndUploadsReachTheDisposableFixture() {
        connectToFixture()
        val suffix = System.currentTimeMillis().toString()
        val yarnName = "E2E offline yarn $suffix"
        val editedYarnName = "$yarnName updated"
        val projectName = "E2E project $suffix"
        val editedProjectName = "$projectName updated"
        val photo = createFixturePhoto("stricknani-e2e-$suffix.png")

        try {
            createOfflineYarnWithPhoto(yarnName, photo.fileName)
            val yarnId = awaitYarn(yarnName).getInt("id")
            awaitFixture("photo upload for yarn $yarnId") {
                fixtureObject("api/v1/yarns/$yarnId").getJSONArray("photos").length() == 1
            }

            editYarn(yarnName, editedYarnName)
            awaitFixture("updated yarn $yarnId") {
                fixtureObject("api/v1/yarns/$yarnId").getString("name") == editedYarnName
            }
            deleteYarn()
            awaitFixture("deleted yarn $yarnId") {
                fixtureStatus("api/v1/yarns/$yarnId") == HttpURLConnection.HTTP_NOT_FOUND
            }

            createProject(projectName)
            val projectId = awaitProject(projectName).getInt("id")
            editProject(projectName, editedProjectName)
            awaitFixture("updated project $projectId") {
                fixtureObject("api/v1/projects/$projectId").getString("name") == editedProjectName
            }
            deleteProject()
            awaitFixture("deleted project $projectId") {
                fixtureStatus("api/v1/projects/$projectId") == HttpURLConnection.HTTP_NOT_FOUND
            }
        } finally {
            photo.delete()
        }
    }

    private fun createOfflineYarnWithPhoto(name: String, photoName: String) {
        openYarns()
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        setAirplaneMode(device, enabled = true)
        try {
            composeRule.onNodeWithTag("e2e-new-yarn").performClick()
            waitForText("New yarn")
            composeRule.onNodeWithTag("e2e-yarn-editor-name").performTextReplacement(name)
            selectFixturePhoto(photoName)
            saveEditor()
            // Unlike the create-then-navigateUp() flows used elsewhere in this test, the Yarns
            // list screen underneath the editor is never disposed here, so it keeps whatever
            // scroll position openYarns() left it at (near "Riverbend Merino DK") rather than
            // resetting to top. Confirmed via a live CI run's printed tree: the create succeeded,
            // but the new row (sorted first by updatedAt) was simply off-screen above the
            // viewport. Retry scrolling to it rather than a one-shot attempt, since the local
            // insert lands asynchronously on the ViewModel's coroutine.
            runCatching { waitForYarnRow(name) }
                .onFailure {
                    composeRule.onRoot(useUnmergedTree = true).printToLog(E2E_LOG_TAG)
                    throw it
                }

            // The yarn and its photo.
            assertWaitingForConnection(changes = 2)
            composeRule.onNodeWithText("Home").performClick()
        } finally {
            setAirplaneMode(device, enabled = false)
        }
    }

    private fun editYarn(currentName: String, updatedName: String) {
        openYarns()
        // openYarns() leaves the list scrolled to its "Riverbend Merino DK" load marker, which
        // can push this freshly-created row (sorted first by updatedAt) out of the composed
        // viewport - scroll back to it explicitly rather than assuming it is still on screen.
        scrollYarnsListToText(currentName, timeoutMillis = 30_000)
        composeRule.onNodeWithText(currentName).performClick()
        clickEditFromMenu()
        waitForText("Edit yarn")
        composeRule.onNodeWithTag("e2e-yarn-editor-name").performTextReplacement(updatedName)
        saveEditor()
        runCatching { waitForText(updatedName) }
            .onFailure {
                composeRule.onRoot(useUnmergedTree = true).printToLog(E2E_LOG_TAG)
                throw it
            }
    }

    private fun deleteYarn() {
        composeRule.onNodeWithContentDescription("More actions").performClick()
        clickTextWithAction("Delete")
        confirmDelete()
        waitForText("Yarns")
    }

    /** The dialog ignores taps at first, so that a double tap on the menu cannot confirm it. */
    private fun confirmDelete() {
        composeRule.onNodeWithTag(DESTRUCTIVE_DELETE_DIALOG_TAG).assertIsDisplayed()
        val confirm =
            hasTextMatcher("Delete") and
                isEnabled() and
                hasAnyAncestor(hasTestTag(DESTRUCTIVE_DELETE_DIALOG_TAG))
        composeRule.waitUntil(30_000) {
            composeRule.onAllNodes(confirm).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(confirm).performClick()
        composeRule.waitUntil(30_000) {
            composeRule
                .onAllNodesWithTag(DESTRUCTIVE_DELETE_DIALOG_TAG)
                .fetchSemanticsNodes()
                .isEmpty()
        }
    }

    private fun createProject(name: String) {
        openProjects()
        waitForDeleteFeedbackToPass()
        composeRule.onNodeWithTag("e2e-new-project").performClick()
        // Not the title: the button that was just clicked says "New project" as well.
        composeRule.waitUntil(30_000) { hasTag("e2e-project-editor-name") }
        composeRule.onNodeWithTag("e2e-project-editor-name").performTextReplacement(name)
        saveEditor()
        // Same class of issue fixed for the yarns list: the Projects list underneath the pushed
        // editor is never disposed, so it stays scrolled to openProjects()'s "Heirloom Baby
        // Blanket" load marker rather than resetting to top - scroll back to the new row (sorted
        // first by updatedAt) with retries instead of a bare waitForText.
        runCatching { scrollProjectsListToText(name, timeoutMillis = 30_000) }
            .onFailure {
                composeRule.onRoot(useUnmergedTree = true).printToLog(E2E_LOG_TAG)
                throw it
            }
        waitForText(name)
    }

    /** Feedback on the last writes lies on top of the button for a new item until it is gone. */
    private fun waitForDeleteFeedbackToPass() {
        waitForText("Moved to the trash.", timeoutMillis = 60_000)
        composeRule.waitUntil(60_000) {
            composeRule.onAllNodesWithText("Moved to the trash.").fetchSemanticsNodes().isEmpty()
        }
    }

    private fun scrollProjectsListToText(text: String, timeoutMillis: Long) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMillis
        while (SystemClock.elapsedRealtime() < deadline) {
            val found =
                runCatching {
                        composeRule
                            .onNodeWithTag("e2e-projects-list")
                            .performScrollToNode(hasTextMatcher(text))
                        true
                    }
                    .getOrDefault(false)
            if (found) return
            Thread.sleep(FIXTURE_POLL_INTERVAL_MILLIS)
        }
        error("\"$text\" did not appear in the projects list within ${timeoutMillis}ms")
    }

    private fun editProject(currentName: String, updatedName: String) {
        composeRule.onNodeWithText(currentName).performClick()
        clickEditFromMenu()
        waitForText("Edit project")
        composeRule.onNodeWithTag("e2e-project-editor-name").performTextReplacement(updatedName)
        saveEditor()
        runCatching { waitForText(updatedName) }
            .onFailure {
                composeRule.onRoot(useUnmergedTree = true).printToLog(E2E_LOG_TAG)
                throw it
            }
    }

    private fun deleteProject() {
        composeRule.onNodeWithContentDescription("More actions").performClick()
        clickTextWithAction("Delete")
        confirmDelete()
        waitForText("Projects")
    }

    private fun openYarns() {
        composeRule.onNodeWithText("Yarns").performClick()
        waitForText("Search")
        // A freshly (re)created Yarns screen kicks off its own server sync; a fresh CI run showed
        // the list transiently rendering as few as 2 (non-scrollable) rows while that sync
        // replaces local data, even after the create/edit under test was already confirmed
        // server-side via the fixture API. Retry rather than a one-shot scroll attempt.
        scrollYarnsListToText("Riverbend Merino DK", timeoutMillis = 120_000)
        waitForText("Riverbend Merino DK", timeoutMillis = 120_000)
    }

    private fun selectFixturePhoto(fileName: String) {
        composeRule
            .onNodeWithTag("e2e-yarn-editor-form")
            .performScrollToNode(hasTextMatcher("Add photos"))
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val appPackage = InstrumentationRegistry.getInstrumentation().targetContext.packageName
        composeRule.onNodeWithText("Add photos").performClick()
        // The modern Android Photo Picker (API 33+) renders a thumbnail grid rather than visible
        // filenames, so a text match on `fileName` never hits. The freshly-inserted fixture image
        // is the only (or most recent) item, so fall back to its thumbnail resource id. Wait for
        // the picker's own package to actually become foreground before doing anything - our own
        // Activity is still frontmost for a moment after the click - then log its hierarchy either
        // way so a failure here is diagnosable from the captured logcat instead of guessing again.
        val pickerPackage =
            waitForForegroundPackageChange(from = appPackage, timeoutMillis = PICKER_TIMEOUT_MILLIS)
        logWindowHierarchy("picker, before selecting $fileName")
        val target =
            device.wait(Until.findObject(By.text(fileName)), TEXT_MATCH_TIMEOUT_MILLIS)
                ?: device.wait(
                    Until.findObject(By.res(Pattern.compile(".*:id/icon_thumbnail$"))),
                    PICKER_TIMEOUT_MILLIS,
                )
        checkNotNull(target) { "Fixture photo $fileName did not appear in the system picker" }
            .click()
        // This is a multi-select picker (the app launches GetMultipleContents()): tapping a
        // thumbnail only toggles its selection state and reveals a confirm button - it does not
        // by itself return to the app. Log the post-tap hierarchy either way, so if the confirm
        // button's real id/text differs from this guess, the next failure is diagnosable instead
        // of another blind guess.
        logWindowHierarchy("picker, after tapping thumbnail for $fileName")
        val confirm =
            device.wait(
                Until.findObject(By.res(Pattern.compile(".*:id/button_add$"))),
                TEXT_MATCH_TIMEOUT_MILLIS,
            ) ?: device.wait(Until.findObject(By.textStartsWith("Add")), PICKER_TIMEOUT_MILLIS)
        checkNotNull(confirm) { "No confirm/add button appeared after selecting $fileName" }.click()
        waitForForegroundPackageChange(from = pickerPackage, timeoutMillis = PICKER_TIMEOUT_MILLIS)
        logWindowHierarchy("app, after selecting $fileName")
        // Returning from the external picker Activity does not preserve the form's LazyColumn
        // scroll position (confirmed via a live CI run: the app resumed scrolled to the
        // description/notes fields, with the photos section - and the newly-picked filename -
        // below the fold again). Scroll back to it before asserting the pick landed.
        composeRule
            .onNodeWithTag("e2e-yarn-editor-form")
            .performScrollToNode(hasTextMatcher("Add photos"))
        // The Google Photo Picker does not return our synthetic MediaStore display name: a live
        // CI run's printed semantics tree showed the row rendered as "1000000018.png" (a
        // picker-generated name) instead of `fileName`, even though the pick otherwise succeeded.
        // Assert on the thumbnail's "Remove selected photo" action, which only exists once a photo
        // is actually in form.photos, rather than on a filename the app never controlled.
        runCatching { waitForCustomAction("Remove selected photo") }
            .onFailure {
                composeRule.onRoot(useUnmergedTree = true).printToLog(E2E_LOG_TAG)
                throw it
            }
    }

    private fun waitForCustomAction(label: String, timeoutMillis: Long = 30_000) {
        val matcher =
            SemanticsMatcher("has the custom action '$label'") { node ->
                node.config.getOrNull(SemanticsActions.CustomActions).orEmpty().any {
                    it.label == label
                }
            }
        composeRule.waitUntil(timeoutMillis) {
            runCatching { composeRule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
                .getOrDefault(false)
        }
    }

    private fun waitForForegroundPackageChange(from: String, timeoutMillis: Long): String {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val deadline = SystemClock.elapsedRealtime() + timeoutMillis
        while (SystemClock.elapsedRealtime() < deadline) {
            val current = device.currentPackageName
            if (current != null && current != from) return current
            Thread.sleep(FIXTURE_POLL_INTERVAL_MILLIS)
        }
        error("Foreground package did not change away from $from within ${timeoutMillis}ms")
    }

    private fun waitForYarnRow(name: String, timeoutMillis: Long = 30_000) =
        scrollYarnsListToText(name, timeoutMillis)

    private fun scrollYarnsListToText(text: String, timeoutMillis: Long) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMillis
        while (SystemClock.elapsedRealtime() < deadline) {
            val found =
                runCatching {
                        composeRule
                            .onNodeWithTag("e2e-yarns-list")
                            .performScrollToNode(hasTextMatcher(text))
                        true
                    }
                    .getOrDefault(false)
            if (found) return
            Thread.sleep(FIXTURE_POLL_INTERVAL_MILLIS)
        }
        error("\"$text\" did not appear in the yarns list within ${timeoutMillis}ms")
    }

    private fun logWindowHierarchy(label: String) {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val hierarchy =
            ByteArrayOutputStream().use { stream ->
                device.dumpWindowHierarchy(stream)
                stream.toString("UTF-8")
            }
        Log.i(E2E_LOG_TAG, "Window hierarchy ($label):\n$hierarchy")
    }

    private fun createFixturePhoto(fileName: String): FixturePhoto {
        val resolver = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
        val uri =
            checkNotNull(
                resolver.insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                        put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                    },
                )
            ) {
                "Unable to create fixture image"
            }
        resolver.openOutputStream(uri).use { output ->
            checkNotNull(output) { "Unable to write fixture image" }.write(PNG_1X1)
        }
        return FixturePhoto(fileName) { resolver.delete(uri, null, null) }
    }

    private fun awaitYarn(name: String): JSONObject {
        var yarn: JSONObject? = null
        awaitFixture("created yarn $name") {
            namedItem("api/v1/yarns?limit=100", name).also { yarn = it } != null
        }
        return checkNotNull(yarn)
    }

    private fun awaitProject(name: String): JSONObject {
        var project: JSONObject? = null
        awaitFixture("created project $name") {
            namedItem("api/v1/projects?limit=100", name).also { project = it } != null
        }
        return checkNotNull(project)
    }

    private class FixturePhoto(val fileName: String, private val cleanup: () -> Unit) {
        fun delete() = cleanup()
    }

    private companion object {
        const val E2E_LOG_TAG = "StricknaniE2E"
        const val PICKER_TIMEOUT_MILLIS = 15_000L
        const val TEXT_MATCH_TIMEOUT_MILLIS = 3_000L
        val PNG_1X1 =
            byteArrayOf(
                0x89.toByte(),
                0x50,
                0x4e,
                0x47,
                0x0d,
                0x0a,
                0x1a,
                0x0a,
                0x00,
                0x00,
                0x00,
                0x0d,
                0x49,
                0x48,
                0x44,
                0x52,
                0x00,
                0x00,
                0x00,
                0x01,
                0x00,
                0x00,
                0x00,
                0x01,
                0x08,
                0x06,
                0x00,
                0x00,
                0x00,
                0x1f,
                0x15,
                0xc4.toByte(),
                0x89.toByte(),
                0x00,
                0x00,
                0x00,
                0x0d,
                0x49,
                0x44,
                0x41,
                0x54,
                0x08,
                0xd7.toByte(),
                0x63,
                0xf8.toByte(),
                0xcf.toByte(),
                0xc0.toByte(),
                0xf0.toByte(),
                0x1f,
                0x00,
                0x05,
                0x00,
                0x01,
                0xff.toByte(),
                0x72,
                0x9c.toByte(),
                0x52,
                0x67,
                0x00,
                0x00,
                0x00,
                0x00,
                0x49,
                0x45,
                0x4e,
                0x44,
                0xae.toByte(),
                0x42,
                0x60,
                0x82.toByte(),
            )
    }
}
