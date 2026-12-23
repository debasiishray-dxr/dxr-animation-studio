package studio.dxr.animation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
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
class DxrPhase6UiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun productionStudio_exercisesTracksLyricsTransitionsEffectsAndExportManager() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_new_project_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("new_project_name_input").performTextInput("MV Production Test")
        composeRule.onNodeWithTag("new_project_confirm_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("inspector_tab_production")).fetchSemanticsNodes().isNotEmpty()
        }

        // Open Production ("Video") tab
        composeRule.onNodeWithTag("inspector_tab_production").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("prod_subtab_tracks")).fetchSemanticsNodes().isNotEmpty()
        }

        // Lyrics sub-tab: add cue
        composeRule.onNodeWithTag("prod_subtab_lyrics").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("lyrics_add_cue_btn")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("lyrics_add_cue_btn").performScrollTo().performClick()

        // Transitions sub-tab: add fade to black
        composeRule.onNodeWithTag("prod_subtab_trans").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("trans_add_fade_to_black")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("trans_add_fade_to_black").performScrollTo().performClick()

        // Effects sub-tab: add manga speed lines
        composeRule.onNodeWithTag("prod_subtab_fx").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("fx_add_speed_lines")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("fx_add_speed_lines").performScrollTo().performClick()

        // Open Export Manager
        composeRule.onNodeWithTag("prod_open_export_btn").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("export_filename_input")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("export_fps_24").performScrollTo().performClick()
        composeRule.onNodeWithTag("export_res_p720").performScrollTo().performClick()
        composeRule.onNodeWithTag("export_back_btn").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("inspector_tab_production")).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
