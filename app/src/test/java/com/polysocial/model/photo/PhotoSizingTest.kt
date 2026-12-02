// Contributors: Claude (Opus 5.5, Anthropic) (the photo sizing tests, written test-first, #424);
// Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.photo

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhotoSizingTest {
  @Test
  fun aLargePhoto_isScaledSoItsLongestSideFits_keepingItsShape() {
    assertEquals(PixelSize(1600, 1200), scaledSize(4000, 3000, FULL_PHOTO_MAX_SIDE))
    assertEquals(PixelSize(1200, 1600), scaledSize(3000, 4000, FULL_PHOTO_MAX_SIDE))
    assertEquals(PixelSize(400, 300), scaledSize(4000, 3000, THUMBNAIL_MAX_SIDE))
    assertEquals(PixelSize(1600, 1600), scaledSize(5000, 5000, FULL_PHOTO_MAX_SIDE))
  }

  @Test
  fun theShortSide_isRounded_andNeverZero() {
    // 1600 * 1999 / 4000 = 799.6
    assertEquals(PixelSize(1600, 800), scaledSize(4000, 1999, FULL_PHOTO_MAX_SIDE))
    // A panorama's short side would round to 0.
    assertEquals(PixelSize(400, 1), scaledSize(100_000, 10, THUMBNAIL_MAX_SIDE))
  }

  @Test
  fun aPhotoThatAlreadyFits_isNeverEnlarged() {
    assertEquals(PixelSize(800, 600), scaledSize(800, 600, FULL_PHOTO_MAX_SIDE))
    assertEquals(PixelSize(1600, 10), scaledSize(1600, 10, FULL_PHOTO_MAX_SIDE))
    assertEquals(PixelSize(1, 1), scaledSize(1, 1, THUMBNAIL_MAX_SIDE))
  }

  @Test
  fun anImageWithoutPixels_hasNoSize() {
    assertNull(scaledSize(0, 100, FULL_PHOTO_MAX_SIDE))
    assertNull(scaledSize(100, -1, FULL_PHOTO_MAX_SIDE))
  }

  @Test
  fun compressWithin_triesEachQuality_untilTheFileFits() {
    val tried = mutableListOf<Int>()
    val fits =
        compressWithin(limit = 5, qualities = listOf(80, 60, 40)) { quality ->
          tried += quality
          ByteArray(if (quality > 60) 9 else 5)
        }

    assertEquals(listOf(80, 60), tried)
    assertArrayEquals(ByteArray(5), fits)
  }

  @Test
  fun compressWithin_isNull_whenEvenTheLowestQualityIsTooLarge() {
    val tried = mutableListOf<Int>()

    assertNull(
        compressWithin(limit = 5, qualities = listOf(80, 60)) {
          tried += it
          ByteArray(6)
        }
    )
    assertEquals(listOf(80, 60), tried)
  }

  @Test
  fun theQualities_goDown() {
    assertEquals(FULL_PHOTO_QUALITIES.sortedDescending(), FULL_PHOTO_QUALITIES)
    assertEquals(THUMBNAIL_QUALITIES.sortedDescending(), THUMBNAIL_QUALITIES)
    assertEquals(80, FULL_PHOTO_QUALITIES.first())
  }
}
