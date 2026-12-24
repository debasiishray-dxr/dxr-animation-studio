package studio.dxr.animation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DxrPhase8UiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun characterStudio_humanToCharacterWorkflowStepsRenderCleanly() {
        composeRule.waitForIdle()

        val navTag = if (composeRule.onAllNodesWithTag("nav_character_studio").fetchSemanticsNodes().isNotEmpty()) {
            "nav_character_studio"
        } else {
            "rail_character_studio"
        }
        composeRule.onNodeWithTag(navTag).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("character_tab_2").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("h2c_privacy_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("h2c_step_import").assertIsDisplayed()
        composeRule.onNodeWithTag("h2c_step_analyze").assertIsDisplayed()
        composeRule.onNodeWithTag("h2c_step_customize").assertIsDisplayed()
        composeRule.onNodeWithTag("h2c_step_preview").assertIsDisplayed()
        composeRule.onNodeWithTag("h2c_step_save").assertIsDisplayed()

        // Import step controls & model health cards
        composeRule.onNodeWithTag("h2c_pick_photo_button").assertIsDisplayed()
        composeRule.onNodeWithTag("h2c_health_segmenter").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("h2c_health_pose").performScrollTo().assertIsDisplayed()

        // Step navigation: Analyze -> Customize -> Preview -> Save
        composeRule.onNodeWithTag("h2c_step_analyze").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("h2c_analyze_run_button").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("h2c_step_customize").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("h2c_character_name_input").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("h2c_step_save").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("h2c_save_draft_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("h2c_export_bundle_button").performScrollTo().assertIsDisplayed()
    }
}
