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
class DxrPhase5UiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun audioStudio_exercisesWaveformLipsExprEyesBeatsAndPreservesWorkspaces() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_new_project_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("new_project_name_input").performTextInput("Music Video Test")
        composeRule.onNodeWithTag("new_project_confirm_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("inspector_tab_audio_studio")).fetchSemanticsNodes().isNotEmpty()
        }

        // Open Audio Studio tab in 2D mode
        composeRule.onNodeWithTag("inspector_tab_audio_studio").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("audio_waveform_timeline")).fetchSemanticsNodes().isNotEmpty()
        }

        // Lips sub-tab: Manual viseme -> Amplitude -> Phoneme
        composeRule.onNodeWithTag("audio_subtab_lips").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("viseme_a_i").performScrollTo().performClick()
        composeRule.onNodeWithTag("lipsync_add_viseme_key").performScrollTo().performClick()
        composeRule.onNodeWithTag("lipsync_mode_amplitude").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("lipsync_mode_phoneme").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Expressions sub-tab -> Singing + keyframe
        composeRule.onNodeWithTag("audio_subtab_expr").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("expr_preset_singing").performScrollTo().performClick()
        composeRule.onNodeWithTag("expr_add_key").performScrollTo().performClick()

        // Eyes sub-tab -> manual blink key
        composeRule.onNodeWithTag("audio_subtab_eyes").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("eye_blink_key").performScrollTo().performClick()

        // Beats sub-tab -> add manual beat & generate editable keyframes
        composeRule.onNodeWithTag("audio_subtab_beats").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("beats_add_manual").performScrollTo().performClick()
        composeRule.onNodeWithTag("beats_generate_keyframes").performScrollTo().performClick()
        composeRule.mainClock.advanceTimeBy(5_000)
        composeRule.waitForIdle()

        // Confirm 2.5D and 3D workspaces still render cleanly alongside Audio Studio
        composeRule.onNodeWithTag("mode_switch_2.5D").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("editor_canvas_25d")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mode_switch_3D").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("editor_canvas_3d")).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
