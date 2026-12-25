package blue.anika.wolle.e2e

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import blue.anika.wolle.localserver.LocalServerNative
import blue.anika.wolle.sync.RustReplayTestEntryPoint
import dagger.hilt.android.EntryPointAccessors
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Local-only mode (T130, `docs/local-only.md`) as a user journey: onboarding "Only on this phone",
 * a project created in the editor, the project still there after the activity is recreated and on
 * the in-app server exactly once, and an Account page that says "Only on this phone" and shows none
 * of the server-only cards. Needs a build with the server library (`android/local-server-libs`);
 * skipped without one. Runs in the E2E workflow's `backups` lane, which builds that library.
 */
@RunWith(AndroidJUnit4::class)
class LocalModeJourneyE2eTest : StricknaniE2eTest() {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val graph: RustReplayTestEntryPoint
        get() = EntryPointAccessors.fromApplication(context, RustReplayTestEntryPoint::class.java)

    @Test
    fun onlyOnThisPhoneProjectSurvivesRecreateAndAccountShowsLocalMode() {
        assumeTrue("this build has no in-app server library", LocalServerNative.available)
        composeRule.waitUntil(120_000) {
            composeRule.onAllNodesWithTag("onboarding-local").fetchSemanticsNodes().isNotEmpty()
        }
        grantNotificationPermission()
        composeRule
            .onNodeWithTag("onboarding-local")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        waitForText("Projects", timeoutMillis = 120_000)

        val name = "Local journey ${UUID.randomUUID().toString().take(8)}"
        composeRule.onNodeWithText("Projects").performClick()
        composeRule.waitUntil(60_000) {
            composeRule.onAllNodesWithTag("e2e-new-project").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("e2e-new-project").performClick()
        waitForText("New project")
        composeRule.onNodeWithTag("e2e-project-editor-name").performTextReplacement(name)
        saveEditor()

        // The activity is rebuilt (the process and its view models stay) while the create is
        // usually still queued: the list shows it from the local database either way.
        composeRule.activityRule.scenario.recreate()
        composeRule.waitUntil(120_000) { projectRowShown(name) }
        awaitOnInAppServer(name)
        val rows =
            runBlocking { graph.projectDao().observeAll().first() }.filter { it.name == name }
        assertEquals("the list does not have the project exactly once", 1, rows.size)
        assertTrue("the list still has the placeholder", rows.single().id > 0)
        composeRule.waitUntil(30_000) { projectRowShown(name) }

        // Account: reached through More, says where the data lives, hides server-only cards.
        composeRule.onNodeWithText("More").performClick()
        waitForText("Settings")
        composeRule.onNodeWithTag("more-account").performScrollTo().performClick()
        composeRule
            .onNodeWithTag("account-settings-list")
            .performScrollToNode(hasText("Use a server instead"))
        waitForText("Only on this phone")
        // The Data card is the last one in local mode: scrolled to it, nothing server-only is left.
        composeRule
            .onNodeWithTag("account-settings-list")
            .performScrollToNode(hasText("Backups", substring = true))
        for (serverOnly in listOf("Server URL", "Sign out", "Profile", "Sign-in and security")) {
            assertTrue(
                "'$serverOnly' is shown in local mode",
                composeRule.onAllNodesWithText(serverOnly).fetchSemanticsNodes().isEmpty(),
            )
        }
    }

    /**
     * The create goes to the in-app server through the offline queue, a background job that can
     * start seconds after Save. It has to get there by itself, and once.
     */
    private fun awaitOnInAppServer(name: String) {
        var onServer = 0
        var queued = 0
        try {
            composeRule.waitUntil(120_000) {
                queued = runBlocking { graph.pendingMutationDao().countAll() }
                onServer = runBlocking {
                    graph.projectsApi().listProjects(page = 1).items.count { it.name == name }
                }
                queued == 0 && onServer > 0
            }
        } catch (failure: ComposeTimeoutException) {
            throw AssertionError(
                "the project did not settle on the in-app server: $onServer there, $queued queued",
                failure,
            )
        }
        assertEquals("the in-app server does not have the project exactly once", 1, onServer)
    }

    /**
     * "Projects" is the tab label and, once the tab is open, also the list's title, so it is not
     * unique (after the recreate the app may come back on the list): click the node that has a
     * click action instead of asserting a single match.
     */
    private fun projectRowShown(name: String): Boolean =
        runCatching {
                val tabs = composeRule.onAllNodesWithText("Projects")
                val index =
                    tabs.fetchSemanticsNodes().indexOfFirst {
                        it.config.contains(SemanticsActions.OnClick)
                    }
                if (index >= 0) tabs[index].performClick()
                composeRule.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty()
            }
            .getOrDefault(false)
}
