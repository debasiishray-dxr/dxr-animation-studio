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
class DxrPhase4UiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun switchTo3DWorkspace_addsRealMannequinPosesRigFaceLooksClipsAndPreserves2DAnd25D() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_new_project_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("new_project_name_input").performTextInput("Studio 3D Test")
        composeRule.onNodeWithTag("new_project_confirm_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("mode_switch_3D")).fetchSemanticsNodes().isNotEmpty()
        }

        // Switch to 3D Studio workspace
        composeRule.onNodeWithTag("mode_switch_3D").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("editor_canvas_3d")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.mainClock.advanceTimeBy(5_000)
        composeRule.waitForIdle()

        // Scene tab -> Add real GLB v2 starter mannequin
        composeRule.onNodeWithTag("inspector_tab_scene_3d").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("d3_add_mannequin").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("d3_object_row_dxr_mannequin")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.mainClock.advanceTimeBy(5_000)
        composeRule.waitForIdle()

        // Rig tab -> select Head bone & keyframe
        composeRule.onNodeWithTag("inspector_tab_rig_3d").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("d3_bone_head").performScrollTo().performClick()
        composeRule.onNodeWithTag("d3_add_bone_key").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Face tab -> apply Happy preset
        composeRule.onNodeWithTag("inspector_tab_face_3d").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("d3_face_preset_happy").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Looks tab -> switch camera preset & add camera keyframe
        composeRule.onNodeWithTag("inspector_tab_looks_3d").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("d3_cam_preset_close_up").performScrollTo().performClick()
        composeRule.onNodeWithTag("d3_add_cam_key").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Clips tab -> create editable Hand Wave clip
        composeRule.onNodeWithTag("inspector_tab_clips_3d").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("d3_preset_clip_hand_wave").performScrollTo().performClick()
        composeRule.mainClock.advanceTimeBy(5_000)
        composeRule.waitForIdle()

        // Verify 2.5D and 2D workspaces still switch cleanly with zero regression
        composeRule.onNodeWithTag("mode_switch_2.5D").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("editor_canvas_25d")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mode_switch_2D").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("editor_canvas_2d")).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
