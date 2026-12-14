// Contributors: Claude
package com.polysocial.utils

import android.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import com.polysocial.resources.C
import kotlin.math.abs
import org.junit.Assert.assertTrue

// The profile photos a list's rows draw (#666), for the screens' unit and device tests.

/** A profile photo, `StudentAvatar`'s image, drawn inside the row tagged [rowTag]. */
fun profilePhotoIn(rowTag: String): SemanticsMatcher =
    hasTestTag(C.Tag.profile_photo).and(hasAnyAncestor(hasTestTag(rowTag)))

/**
 * Whether the row tagged [rowTag] draws a profile photo rather than the initials. It looks in the
 * unmerged tree: a row that is a button merges its children.
 */
fun SemanticsNodeInteractionsProvider.showsProfilePhotoIn(rowTag: String): Boolean =
    onAllNodes(profilePhotoIn(rowTag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

/**
 * Fails unless the profile photo the row tagged [rowTag] draws has no content description: the
 * student's name next to it already tells TalkBack who it is.
 */
fun SemanticsNodeInteractionsProvider.assertProfilePhotoUndescribedIn(rowTag: String) {
  onNode(profilePhotoIn(rowTag), useUnmergedTree = true)
      .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
}

/**
 * Fails unless the profile photo the row tagged [rowTag] draws is [color] at its middle (each
 * channel within a JPEG's error): with one color per student (`oneColorJpeg`), it tells whose photo
 * a row shows. Needs Robolectric's native graphics (`@GraphicsMode(NATIVE)`) in a unit test.
 */
fun SemanticsNodeInteractionsProvider.assertProfilePhotoColorIn(rowTag: String, color: Int) {
  val image =
      onNode(profilePhotoIn(rowTag), useUnmergedTree = true).captureToImage().asAndroidBitmap()
  val shown = image.getPixel(image.width / 2, image.height / 2)
  val close =
      abs(Color.red(shown) - Color.red(color)) < 40 &&
          abs(Color.green(shown) - Color.green(color)) < 40 &&
          abs(Color.blue(shown) - Color.blue(color)) < 40
  assertTrue(
      "$rowTag draws #${Integer.toHexString(shown)}, not #${Integer.toHexString(color)}",
      close,
  )
}
