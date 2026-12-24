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
class DxrPhase82UiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun characterStudio_phase82ReconstructionWorkflowRendersCleanly() {
        composeRule.waitForIdle()

        val navTag = if (composeRule.onAllNodesWithTag("nav_character_studio").fetchSemanticsNodes().isNotEmpty()) {
            "nav_character_studio"
        } else {
            "rail_character_studio"
        }
        composeRule.onNodeWithTag(navTag).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("character_tab_3").performClick()
        composeRule.waitForIdle()

        // Privacy / honesty banner and 5 workflow steps
        composeRule.onNodeWithTag("recon_honesty_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("recon_step_sources").assertIsDisplayed()
        composeRule.onNodeWithTag("recon_step_style").assertIsDisplayed()
        composeRule.onNodeWithTag("recon_step_run").assertIsDisplayed()
        composeRule.onNodeWithTag("recon_step_preview").assertIsDisplayed()
        composeRule.onNodeWithTag("recon_step_save").assertIsDisplayed()

        // Views step: Single-View -> Multi-View toggle
        composeRule.onNodeWithTag("recon_mode_multi_view").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("recon_view_card_front").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("recon_view_card_side").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("recon_view_card_rear").performScrollTo().assertIsDisplayed()

        // Style step: character name + style presets
        composeRule.onNodeWithTag("recon_step_style").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("recon_character_name_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("recon_style_anime_inspired").performScrollTo().performClick()
        composeRule.onNodeWithTag("recon_style_manga_inspired").performScrollTo().assertIsDisplayed()

        // Build step: audited model catalog cards & provider toggle
        composeRule.onNodeWithTag("recon_step_run").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("recon_build_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("recon_model_card_dxr_local_silhouette_lofter_v1").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("recon_model_card_triposr_v1").performScrollTo().assertIsDisplayed()

        // Preview & Save steps
        composeRule.onNodeWithTag("recon_step_preview").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("recon_step_save").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("recon_save_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("recon_export_glb_button").performScrollTo().assertIsDisplayed()
    }
}
