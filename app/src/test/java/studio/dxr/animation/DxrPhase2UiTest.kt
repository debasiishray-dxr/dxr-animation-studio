package studio.dxr.animation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.example.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DxrPhase2UiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun createProjectAndNavigateEditorTabs_worksCleanly() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_new_project_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("new_project_name_input").performTextInput("Smoke Puppet")
        composeRule.onNodeWithTag("new_project_confirm_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("editor_canvas_2d").fetchSemanticsNodes().isNotEmpty()
        }

        // Editor canvas and inspector tabs render cleanly
        composeRule.onNodeWithTag("editor_canvas_2d").assertIsDisplayed()
        composeRule.onNodeWithTag("inspector_tab_layers").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("layers_create_puppet").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("inspector_tab_controls").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("inspector_tab_timeline").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("timeline_add_keyframe").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Undo button becomes active and mode switching works
        composeRule.onNodeWithTag("editor_undo_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("mode_switch_2.5D").performClick()
        composeRule.onNodeWithTag("mode_switch_3D").performClick()
        composeRule.onNodeWithTag("mode_switch_2D").performClick()
        composeRule.waitForIdle()
    }
}
