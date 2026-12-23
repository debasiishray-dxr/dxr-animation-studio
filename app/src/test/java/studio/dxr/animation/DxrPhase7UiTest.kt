package studio.dxr.animation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DxrPhase7UiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun exportManagerAndSettings_displayPhase7CapabilityReportAndStatus() {
        composeRule.waitForIdle()

        // 1. Open Settings and confirm Phase 7 status matrix & Device Capability Probe render
        composeRule.onNodeWithTag("nav_settings").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Phase 7 Architecture Status").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Device Capability Probe").performScrollTo().assertIsDisplayed()

        // 2. Navigate Home -> create project -> open Production tab -> open Export Manager
        composeRule.onNodeWithTag("nav_home").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_new_project_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("new_project_name_input").performTextInput("Phase 7 Cap Test")
        composeRule.onNodeWithTag("new_project_confirm_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("inspector_tab_production")).fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("inspector_tab_production").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("prod_open_export_btn")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("prod_open_export_btn").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("export_capability_toggle")).fetchSemanticsNodes().isNotEmpty()
        }

        // 3. Toggle Device Compatibility Report card inside Export Manager
        composeRule.onNodeWithTag("export_capability_toggle").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("export_capability_details")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("export_capability_details").performScrollTo().assertIsDisplayed()
    }
}
