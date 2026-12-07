// Contributors: Claude
package com.polysocial.model.user

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.polysocial.model.photo.PickedImages
import com.polysocial.model.photo.assertTurnedUpright
import com.polysocial.model.photo.contains
import com.polysocial.model.photo.decode
import com.polysocial.model.photo.twoColorJpeg
import com.polysocial.model.photo.withExif
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * [AndroidProfilePhotoPreparer] on a real device or emulator, with real JPEGs (Robolectric doesn't
 * really decode or encode). The test images are drawn on the device; no real photo.
 */
@RunWith(AndroidJUnit4::class)
class AndroidProfilePhotoPreparerTest {
  private val context = InstrumentationRegistry.getInstrumentation().targetContext
  // Built as Hilt builds it.
  private val preparer = AndroidProfilePhotoPreparer(context)
  private val images = PickedImages(context)

  @After fun deleteTheImages() = images.deleteAll()

  @Test
  fun aLargeRotatedPhotoWithItsLocation_comesOutUpright_atMost512px_asOneJpegWithoutExif() =
      runBlocking {
        val source = withExif(twoColorJpeg(width = 2048, height = 1024))
        assertTrue("the test image must carry EXIF", source.contains("Exif"))

        val result = preparer.prepare(images.picked(source))

        assertTrue(
            "Expected a prepared photo, got $result",
            result is PrepareProfilePhotoResult.Prepared,
        )
        val jpeg = (result as PrepareProfilePhotoResult.Prepared).jpeg
        // JPEG files start with FF D8.
        assertEquals(0xFF.toByte() to 0xD8.toByte(), jpeg[0] to jpeg[1])
        assertTrue(jpeg.size <= PROFILE_PHOTO_MAX_BYTES)
        assertFalse("EXIF left in the file", jpeg.contains("Exif"))
        val image = decode(jpeg)
        assertTurnedUpright(image)
        assertEquals(256 to 512, image.width to image.height)
      }

  @Test
  fun aPhotoTooLargeEvenAtTheLowestQuality_isTooLarge_afterEveryQuality() = runBlocking {
    val tried = mutableListOf<Int>()
    // An encoder whose every JPEG is over the rules' limit, as a photo no quality can shrink
    // enough.
    val oversized =
        AndroidProfilePhotoPreparer(context.contentResolver) { _, quality ->
          tried += quality
          ByteArray(PROFILE_PHOTO_MAX_BYTES + 1)
        }

    assertEquals(
        PrepareProfilePhotoResult.TooLarge,
        oversized.prepare(images.picked(twoColorJpeg(width = 200, height = 100))),
    )
    assertEquals(PROFILE_PHOTO_QUALITIES, tried)
  }

  @Test
  fun anEncoderThatFails_isAnUnexpectedError() = runBlocking {
    val failing =
        AndroidProfilePhotoPreparer(context.contentResolver) { _, _ ->
          throw IllegalStateException("encoder closed")
        }

    assertEquals(
        PrepareProfilePhotoResult.UnexpectedError,
        failing.prepare(images.picked(twoColorJpeg(width = 100, height = 100))),
    )
  }

  @Test
  fun aFileThatIsNotAnImage_orIsGone_isUnreadable() = runBlocking {
    assertEquals(
        PrepareProfilePhotoResult.Unreadable,
        preparer.prepare(images.picked("not an image".toByteArray())),
    )
    assertEquals(PrepareProfilePhotoResult.Unreadable, preparer.prepare(images.deleted()))
  }
}
