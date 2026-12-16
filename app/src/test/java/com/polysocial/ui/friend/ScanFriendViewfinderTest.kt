// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared test doubles, #502).
// Contributors: Claude Opus 5.5 (wrote these tests, #359); Konstantinos Perdikeas (directed,
// reviewed and owns them).
// Contributors: Gemini 4 Neon (high), under @LucasPintoRicardo's supervision and approval
// (full-screen camera bounds and translucent scrim cutout assertions, #687).
package com.polysocial.ui.friend

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.resources.C
import com.polysocial.ui.theme.Ink
import com.polysocial.ui.theme.PolySocialTheme
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Figma's viewfinder is drawn over the camera: white corners and the red scan line. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h800dp")
class ScanFriendViewfinderTest {
  @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

  private val scanner = RecordingQrScanner()

  @Test
  fun theCornersAreWhiteAndTheScanLineRed() {
    compose.setContent {
      PolySocialTheme {
        ScanFriendScreen(
            ScanFriendUiState.Scanning,
            CameraAccess.GRANTED,
            scanner,
            {},
            {},
            {},
            {},
            {},
            {},
        )
      }
    }
    val viewfinder =
        compose.onNodeWithTag(FriendScanTags.viewfinder).fetchSemanticsNode().boundsInRoot
    val pixels = compose.onRoot().captureToImage().toPixelMap()
    val centerX = ((viewfinder.left + viewfinder.right) / 2).roundToInt()
    val centerY = ((viewfinder.top + viewfinder.bottom) / 2).roundToInt()
    // The scan line crosses the middle; as in Figma, the corners' arms sit just outside the
    // viewfinder's top edge (the 3 dp stroke ends on it).
    assertEquals(Color(0xFFFF6B72), pixels[centerX, centerY])
    val armX = (viewfinder.left + (viewfinder.right - viewfinder.left) * 0.12f).roundToInt()
    val aboveTop = viewfinder.top.roundToInt() - 2
    assertEquals(Color.White, pixels[armX, aboveTop])
    // The middle of the top edge has no arm, as in Figma.
    assertEquals(false, pixels[centerX, aboveTop] == Color.White)
  }

  @Test
  fun cameraPreviewFillsScreen_clearInsideViewfinderAndDimmedOutside() {
    val brightCameraColor = Color(0xFF00FF00)
    val solidScanner =
        object : QrScanner {
          @Composable
          override fun Camera(
              scanning: Boolean,
              torchOn: Boolean,
              onCode: (String) -> Unit,
              onError: () -> Unit,
              modifier: Modifier,
          ) {
            Box(modifier.background(brightCameraColor))
          }
        }
    compose.setContent {
      PolySocialTheme {
        ScanFriendScreen(
            ScanFriendUiState.Scanning,
            CameraAccess.GRANTED,
            solidScanner,
            {},
            {},
            {},
            {},
            {},
            {},
        )
      }
    }
    val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
    val camera = compose.onNodeWithTag(C.Tag.scan_friend_camera).fetchSemanticsNode().boundsInRoot
    val viewfinder =
        compose.onNodeWithTag(FriendScanTags.viewfinder).fetchSemanticsNode().boundsInRoot
    assertEquals(root, camera)
    assertTrue(camera.width > viewfinder.width && camera.height > viewfinder.height)

    val pixels = compose.onRoot().captureToImage().toPixelMap()
    val insideX = ((viewfinder.left + viewfinder.right) / 2).roundToInt()
    val insideY = (viewfinder.top + viewfinder.height * 0.25f).roundToInt()
    assertEquals(brightCameraColor, pixels[insideX, insideY])

    val outsidePixel = pixels[12, ((viewfinder.top + viewfinder.bottom) / 2).roundToInt()]
    assertNotEquals(brightCameraColor, outsidePixel)
    assertNotEquals(Ink, outsidePixel)
    assertTrue(
        "Expected translucent scrim blend, got $outsidePixel",
        outsidePixel.green in 0.20f..0.40f,
    )
  }

  @Test
  @Config(qualifiers = "w640dp-h360dp-land")
  fun scrolledLandscapeWindow_cutoutTracksMovedViewfinder() {
    val brightCameraColor = Color(0xFF00FF00)
    val solidScanner =
        object : QrScanner {
          @Composable
          override fun Camera(
              scanning: Boolean,
              torchOn: Boolean,
              onCode: (String) -> Unit,
              onError: () -> Unit,
              modifier: Modifier,
          ) {
            Box(modifier.background(brightCameraColor))
          }
        }
    compose.setContent {
      PolySocialTheme {
        ScanFriendScreen(
            ScanFriendUiState.Scanning,
            CameraAccess.GRANTED,
            solidScanner,
            {},
            {},
            {},
            {},
            {},
            {},
        )
      }
    }
    val before = compose.onNodeWithTag(FriendScanTags.viewfinder).fetchSemanticsNode().boundsInRoot
    compose.onNodeWithText("Fit their PolySocial friend code inside the frame.").performScrollTo()
    compose.waitForIdle()

    val after = compose.onNodeWithTag(FriendScanTags.viewfinder).fetchSemanticsNode().boundsInRoot
    assertTrue("Expected viewfinder to move on scroll", after.top < before.top)

    val pixels = compose.onRoot().captureToImage().toPixelMap()
    val insideX = ((after.left + after.right) / 2).roundToInt()
    val insideY = (after.top + after.height * 0.25f).roundToInt()
    assertEquals(brightCameraColor, pixels[insideX, insideY])

    val outsidePixel = pixels[12, insideY]
    assertNotEquals(brightCameraColor, outsidePixel)
    assertTrue(
        "Expected translucent scrim blend after scroll, got $outsidePixel",
        outsidePixel.green in 0.20f..0.40f,
    )
  }
}
