// Contributors: Claude
package com.polysocial.ui.common

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.InspectableValue
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.model.photo.twoColorJpeg
import com.polysocial.model.user.PROFILE_PHOTO_MAX_SIDE
import com.polysocial.resources.C
import com.polysocial.ui.theme.PolySocialTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/** The round avatar: the photo once it decodes, the initials otherwise (#453). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StudentAvatarTest {
  @get:Rule val compose = createComposeRule()

  /** The photo the avatar is given; a test changes it once the avatar is shown. */
  private var shown by mutableStateOf<ShownPhoto?>(null)

  /** The circle's size; a test changes it once the avatar is shown. */
  private var circle by mutableStateOf(60.dp)

  private fun show(photo: ShownPhoto?) {
    shown = photo
    compose.setContent {
      PolySocialTheme {
        StudentAvatar(shown, Modifier.size(circle)) { Text("LM", Modifier.testTag(INITIALS)) }
      }
    }
  }

  /**
   * The width in pixels of the photo as decoded, before it is scaled into the circle: the painter's
   * own size, which the image's draw modifier gives Compose's layout inspector.
   */
  private fun decodedWidth(): Float =
      compose
          .onNodeWithTag(C.Tag.profile_photo)
          .fetchSemanticsNode()
          .layoutInfo
          .getModifierInfo()
          .mapNotNull { it.modifier as? InspectableValue }
          .flatMap { it.inspectableElements }
          .firstNotNullOf { it.value as? Painter }
          .intrinsicSize
          .width

  /**
   * Fails unless the photo shown was decoded at least as wide as a [size] circle, but below twice.
   */
  private fun assertDecodedFor(size: Dp) {
    val side = with(compose.density) { size.roundToPx() }
    val width = decodedWidth()
    assertTrue("$width px decoded for a $side px circle", width >= side && width < 2 * side)
  }

  private fun waitForThePhoto() =
      compose.waitUntil(5_000) {
        compose.onAllNodes(hasTestTag(C.Tag.profile_photo)).fetchSemanticsNodes().isNotEmpty()
      }

  @Test
  fun withoutAPhoto_showsTheInitials() {
    show(null)

    compose.onNodeWithTag(INITIALS).assertIsDisplayed()
    compose.onNodeWithTag(C.Tag.profile_photo).assertDoesNotExist()
  }

  @Test
  fun aPhoto_replacesTheInitialsOnceDecoded() {
    show(ShownPhoto(twoColorJpeg(8, 8)))

    waitForThePhoto()
    compose.onNodeWithTag(C.Tag.profile_photo).assertIsDisplayed()
    compose.onNodeWithTag(INITIALS).assertDoesNotExist()
  }

  @Test
  fun aPhotoTakenAway_bringsBackTheInitials() {
    show(ShownPhoto(twoColorJpeg(8, 8)))
    waitForThePhoto()

    shown = null

    compose.onNodeWithTag(INITIALS).assertIsDisplayed()
    compose.onNodeWithTag(C.Tag.profile_photo).assertDoesNotExist()
  }

  @Test
  fun aFullSizePhotoInAListsCircle_isDecodedAtTheCirclesSize() {
    circle = 40.dp
    show(ShownPhoto(twoColorJpeg(PROFILE_PHOTO_MAX_SIDE, PROFILE_PHOTO_MAX_SIDE)))

    waitForThePhoto()
    assertDecodedFor(40.dp)
  }

  @Test
  fun aCircleThatGrows_decodesThePhotoAgainAtItsNewSize() {
    circle = 20.dp
    show(ShownPhoto(twoColorJpeg(PROFILE_PHOTO_MAX_SIDE, PROFILE_PHOTO_MAX_SIDE)))
    waitForThePhoto()
    assertDecodedFor(20.dp)

    circle = 120.dp

    compose.waitUntil(5_000) { decodedWidth() >= with(compose.density) { 120.dp.toPx() } }
    assertDecodedFor(120.dp)
  }

  @Test
  fun aWidePhoto_keepsItsShorterSideAsWideAsTheCircle() {
    val image = decodePhoto(twoColorJpeg(PROFILE_PHOTO_MAX_SIDE, 288), side = 100)!!

    assertEquals(256, image.width)
    assertEquals(144, image.height)
  }

  @Test
  fun bytesThatArentAnImage_decodeToNothing() {
    assertNull(decodePhoto(byteArrayOf(1, 2, 3, 4)))
    assertNull(decodePhoto(ByteArray(0)))
  }

  @Test
  fun aPreparedPhoto_isDecodedAtItsOwnSize() {
    val image = decodePhoto(twoColorJpeg(PROFILE_PHOTO_MAX_SIDE, 300))!!

    assertEquals(PROFILE_PHOTO_MAX_SIDE, image.width)
    assertEquals(300, image.height)
  }

  @Test
  fun aLargerImage_isSampledDownBelowTwiceAProfilePhoto() {
    val image = decodePhoto(twoColorJpeg(4 * PROFILE_PHOTO_MAX_SIDE, 64))!!

    assertEquals(PROFILE_PHOTO_MAX_SIDE, image.width)
    assertEquals(16, image.height)
  }

  @Test
  fun theSampleSize_isOneUpToTwiceTheLimit_thenThePowerOfTwoThatFits() {
    assertEquals(1, photoSampleSize(512, 512))
    assertEquals(1, photoSampleSize(1023, 512))
    assertEquals(2, photoSampleSize(1024, 512))
    assertEquals(2, photoSampleSize(2047, 512))
    assertEquals(4, photoSampleSize(2048, 512))
    assertEquals(64, photoSampleSize(40_000, 512))
  }

  private companion object {
    const val INITIALS = "initials"
  }
}
