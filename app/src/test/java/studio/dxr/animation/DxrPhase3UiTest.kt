package studio.dxr.animation

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.MainActivity
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import studio.dxr.animation.animation.DxrBlendMode
import studio.dxr.animation.animation.DxrCamera
import studio.dxr.animation.animation.DxrDepthPlane
import studio.dxr.animation.animation.DxrSceneEvaluator
import studio.dxr.animation.animation.SceneData
import studio.dxr.animation.animation.SceneLayer
import studio.dxr.animation.rendering.DxrCompositor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DxrPhase3UiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun compositor_rendersDepthSortedTransparentBitmapsAndGuidesWithoutError() {
        val width = 400
        val height = 300
        val outBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(outBitmap)

        // Two solid-color test bitmaps (BG = blue, FG = red) verify true depth overdraw order
        val bgBmp = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        val fgBmp = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }

        val scene = SceneData(
            layers = listOf(
                // Foreground listed first in input — compositor MUST draw it AFTER background
                SceneLayer(id = "fg", name = "FG", assetId = "a_fg", planeId = DxrDepthPlane.FOREGROUND_ID, posX = 200f, posY = 150f, width = 120f, height = 120f, blendMode = DxrBlendMode.NORMAL),
                SceneLayer(id = "bg", name = "BG", assetId = "a_bg", planeId = DxrDepthPlane.BACKGROUND_ID, posX = 200f, posY = 150f, width = 120f, height = 120f, blendMode = DxrBlendMode.NORMAL),
            ),
            camera = DxrCamera(perspectiveStrength = 0.6f, parallaxStrength = 0.8f),
            depthEnabled = true,
        )

        val evaluated = DxrSceneEvaluator.evaluateScene(scene, frame = 0, docWidth = width.toFloat(), docHeight = height.toFloat())
        val compositor = DxrCompositor()
        compositor.initialize(width, height)
        compositor.renderScene(
            canvas = canvas,
            evaluated = evaluated,
            loadedBitmaps = mapOf("a_bg" to bgBmp, "a_fg" to fgBmp),
            docWidth = width.toFloat(),
            docHeight = height.toFloat(),
            viewportCenterX = width / 2f,
            viewportCenterY = height / 2f,
            effectiveScale = 1f,
            backgroundColorHex = 0xFF0C0C12,
            showGrid = true,
            showDepthPreview = true,
            selectedLayerId = "fg",
            pivotEditMode = false,
        )
        compositor.release()

        // Sample off-center inside the overlapping FG/BG area (exact center holds the DxrRed pivot crosshair)
        val fgPixel = outBitmap.getPixel(width / 2 + 25, height / 2 + 25)
        assertTrue(
            "Expected foreground red layer (#ffff0000) to composite over background blue layer (got #${Integer.toHexString(fgPixel)})",
            Color.red(fgPixel) > 200 && Color.green(fgPixel) < 20 && Color.blue(fgPixel) < 20,
        )
        bgBmp.recycle()
        fgBmp.recycle()
        outBitmap.recycle()
    }

    @Test
    fun switchTo25DWorkspace_exercisesPlanesCameraMotionPresetsAndTimeline() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_new_project_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("new_project_name_input").performTextInput("Parallax Scene")
        composeRule.onNodeWithTag("new_project_confirm_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("mode_switch_2.5D")).fetchSemanticsNodes().isNotEmpty()
        }

        // Switch from 2D to 2.5D mode and wait for async Room update
        composeRule.onNodeWithTag("mode_switch_2.5D").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("editor_canvas_25d")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("editor_canvas_25d").assertIsDisplayed()

        // Wait for project creation toast snackbar to clear so it cannot overlap the compact bottom inspector
        composeRule.mainClock.advanceTimeBy(5_000)
        composeRule.waitForIdle()

        // Depth planes tab controls work
        composeRule.onNodeWithTag("inspector_tab_planes").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("planes_preview_toggle").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Camera tab presets & motion preset (generates real editable camera keyframes)
        composeRule.onNodeWithTag("inspector_tab_camera").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("camera_preset_cinematic").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("motion_preset_parallax_reveal").performScrollTo().performClick()
        composeRule.mainClock.advanceTimeBy(5_000)
        composeRule.waitForIdle()

        // Switch to Timeline tab and verify Camera channel & add keyframe work
        composeRule.onNodeWithTag("inspector_tab_timeline").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("timeline_channel_camera").performScrollTo().performClick()
        composeRule.waitForIdle()
        val hasCamKey = composeRule.onAllNodes(hasTestTag("timeline_add_camera_keyframe"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        val hasObjKey = composeRule.onAllNodes(hasTestTag("timeline_add_keyframe"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        assertTrue(
            "Expected timeline_add_camera_keyframe after clicking Camera channel (hasCamKey=$hasCamKey, hasObjKey=$hasObjKey)",
            hasCamKey,
        )
        composeRule.onNodeWithTag("timeline_add_camera_keyframe").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Undo works and switching back to 2D restores Phase 2 canvas cleanly
        composeRule.onNodeWithTag("editor_undo_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("mode_switch_2D").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("editor_canvas_2d")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("editor_canvas_2d").assertIsDisplayed()
    }
}
