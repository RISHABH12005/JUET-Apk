package `in`.juet.studentportal

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real Android UI smoke tests. Only disposable local data; no Google or student login. */
@RunWith(AndroidJUnit4::class)
class NativeUiSmokeTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun studentDesignIsExplicitlyDemoAndCanReturn() {
        ui.onNodeWithText("Student services").assertIsDisplayed()
        ui.onNodeWithText("Explore demo design").performClick()
        ui.onNodeWithText("Design preview · Demo only").assertIsDisplayed()
        ui.onNodeWithText("Preview password screen").performScrollTo().performClick()
        ui.onNodeWithText("Step 2 of 2").assertExists()
        ui.onNodeWithText("Preview student dashboard").performScrollTo().performClick()
        ui.onNodeWithText("Preview · Sample data").assertIsDisplayed()
        ui.onNodeWithText("Results").performClick()
        ui.onNodeWithText("Computer Networks · A").assertExists()
        ui.onNodeWithText("Back to login design preview").performClick()
        ui.onNodeWithText("Back to student services").performClick()
        ui.onNodeWithText("Student services").assertIsDisplayed()
    }

    @Test fun publicUpdatesAndGmailNavigationDoNotRequirePrivateCredentials() {
        ui.onNodeWithText("Updates").performClick()
        ui.onNodeWithText("University updates").assertIsDisplayed()
        ui.onNodeWithTag("updates-list").performScrollToNode(hasText("Search updates"))
        ui.onNodeWithText("All").assertExists()
        ui.onNodeWithText("Events").performClick()
        ui.onNodeWithText("Gmail").performClick()
        ui.onNodeWithText("University Gmail").assertExists()
        ui.onNodeWithTag("gmail-account-0", useUnmergedTree = true).assert(hasAnyDescendant(hasText("Not connected")))
        ui.onNodeWithTag("gmail-list").performScrollToNode(hasText("Personal Gmail"))
        ui.onNodeWithText("Personal Gmail").assertIsDisplayed()
        ui.onNodeWithTag("gmail-account-1", useUnmergedTree = true).assert(hasAnyDescendant(hasText("Not connected")))
        ui.onNodeWithText("Student").performClick()
        ui.onNodeWithText("Student services").assertIsDisplayed()
    }

    @Test fun jobAlertCanBeSavedAndRemovedWithoutSendingAnything() {
        ui.onNodeWithText("Job Alerts").performClick()
        val field = ui.onNodeWithTag("job-post-input")
        field.performTextInput("Synthetic QA vacancy")
        ui.onNodeWithText("Save job alert").performScrollTo().performClick()
        ui.onNodeWithTag("job-alerts-list").performScrollToNode(hasText("Synthetic QA vacancy", substring = false))
        ui.onNodeWithText("Synthetic QA vacancy").assertExists()
        ui.onNodeWithText("Remove").performScrollTo().performClick()
        ui.onNodeWithTag("job-alerts-list").performScrollToNode(hasText("No job posts saved yet."))
        ui.onNodeWithText("No job posts saved yet.").assertExists()
    }
}
