// Contributors: Claude (Opus 5.5, Anthropic) (the photo preparation's device tests, #424);
// Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.photo

import android.net.Uri
import android.provider.ContactsContract
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.Executors
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * [AndroidPhotoPreparer] on a real device or emulator, with real JPEGs: Robolectric's default
 * graphics don't really decode, scale or encode. The test images are drawn on the device
 * ([twoColorJpeg]); no real photo.
 */
@RunWith(AndroidJUnit4::class)
class AndroidPhotoPreparerTest {
  private val context = InstrumentationRegistry.getInstrumentation().targetContext
  // Built as Hilt builds it.
  private val preparer = AndroidPhotoPreparer(context)
  private val images = PickedImages(context)

  @After fun deleteTheImages() = images.deleteAll()

  private fun picked(bytes: ByteArray): Uri = images.picked(bytes)

  private fun prepared(uri: Uri): PreparedPhoto = runBlocking {
    val result = preparer.prepare(uri)
    assertTrue("Expected a prepared photo, got $result", result is PreparePhotoResult.Prepared)
    (result as PreparePhotoResult.Prepared).photo
  }

  @Test
  fun aRotatedPhotoWithItsLocation_comesOutUpright_withoutAnyExif() {
    val source = withExif(twoColorJpeg(width = 400, height = 200))
    assertTrue("the test image must carry EXIF", source.contains("Exif"))

    val photo = prepared(picked(source))

    for (bytes in listOf(photo.full, photo.thumbnail)) {
      assertFalse("EXIF left in the file", bytes.contains("Exif"))
      assertTurnedUpright(decode(bytes))
    }
    assertEquals(200, decode(photo.full).width)
  }

  @Test
  fun aLargePhoto_isResizedToTheLimits_asJpegs() {
    val photo = prepared(picked(twoColorJpeg(width = 3200, height = 2400)))

    val full = decode(photo.full)
    val thumbnail = decode(photo.thumbnail)
    assertEquals(1600 to 1200, full.width to full.height)
    assertEquals(400 to 300, thumbnail.width to thumbnail.height)
    assertTrue(photo.fitsLimits)
    // JPEG files start with FF D8.
    for (bytes in listOf(photo.full, photo.thumbnail)) {
      assertEquals(0xFF.toByte() to 0xD8.toByte(), bytes[0] to bytes[1])
    }
  }

  @Test
  fun aSmallPhoto_isNeverEnlarged() {
    val photo = prepared(picked(twoColorJpeg(width = 300, height = 100)))

    assertEquals(300 to 100, decode(photo.full).let { it.width to it.height })
    assertEquals(300 to 100, decode(photo.thumbnail).let { it.width to it.height })
  }

  @Test
  fun aFileThatIsNotAnImage_orIsGone_isUnreadable() = runBlocking {
    assertEquals(
        PreparePhotoResult.Unreadable,
        preparer.prepare(picked("not an image".toByteArray())),
    )
    assertEquals(
        PreparePhotoResult.Unreadable,
        preparer.prepare(images.deleted()),
    )
  }

  @Test
  fun aFileItIsNotAllowedToRead_isUnreadable() = runBlocking {
    // The contacts provider needs READ_CONTACTS, which the app never asks for: a SecurityException,
    // as when the picker's permission for a file has ended.
    val refused = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_URI, "1/photo")

    assertEquals(PreparePhotoResult.Unreadable, preparer.prepare(refused))
  }

  @Test
  fun aDispatcherThatRefusesTheWork_isAnUnexpectedError_andTheCallerGoesOn() = runBlocking {
    // A shut-down executor rejects the task, which cancels the preparation, not its caller.
    val stopped = Executors.newSingleThreadExecutor().apply { shutdown() }
    val preparer = AndroidPhotoPreparer(context.contentResolver, stopped.asCoroutineDispatcher())

    assertEquals(
        PreparePhotoResult.UnexpectedError,
        preparer.prepare(picked(twoColorJpeg(width = 100, height = 100))),
    )
    assertTrue(isActive)
  }

  @Test
  fun aDispatcherThatFails_isAnUnexpectedError() = runBlocking {
    val failing =
        object : CoroutineDispatcher() {
          override fun dispatch(context: CoroutineContext, block: Runnable) =
              throw IllegalStateException("closed")
        }
    val preparer = AndroidPhotoPreparer(context.contentResolver, failing)

    assertEquals(
        PreparePhotoResult.UnexpectedError,
        preparer.prepare(picked(twoColorJpeg(width = 100, height = 100))),
    )
  }

  @Test
  fun cancellingTheCaller_cancelsThePreparation_withoutAResult() = runBlocking {
    val dispatched = CompletableDeferred<Unit>()
    val cancelled = CompletableDeferred<Unit>()
    // Runs the preparation only once its caller is cancelled.
    val held =
        object : CoroutineDispatcher() {
          override fun dispatch(context: CoroutineContext, block: Runnable) {
            dispatched.complete(Unit)
            Dispatchers.Default.dispatch(
                context,
                Runnable {
                  runBlocking { cancelled.await() }
                  block.run()
                },
            )
          }
        }
    val uri = picked(twoColorJpeg(width = 100, height = 100))
    var result: PreparePhotoResult? = null
    val caller =
        launch(Dispatchers.Default) {
          result = AndroidPhotoPreparer(context.contentResolver, held).prepare(uri)
        }

    dispatched.await()
    caller.cancel()
    cancelled.complete(Unit)
    caller.join()

    assertTrue(caller.isCancelled)
    assertEquals(null, result)
  }

  @Test
  fun aPhotoTooLargeEvenAtTheLowestQuality_isTooLarge_afterEveryQuality() = runBlocking {
    val tried = mutableListOf<Int>()
    // An encoder whose every JPEG is over the rules' limit, as a photo no quality can shrink
    // enough.
    val oversized =
        AndroidPhotoPreparer(context.contentResolver) { _, quality ->
          tried += quality
          ByteArray(FULL_PHOTO_MAX_BYTES + 1)
        }

    assertEquals(
        PreparePhotoResult.TooLarge,
        oversized.prepare(picked(twoColorJpeg(width = 200, height = 100))),
    )
    assertEquals(FULL_PHOTO_QUALITIES, tried)
  }

  @Test
  fun aThumbnailTooLargeEvenAtTheLowestQuality_isTooLarge() = runBlocking {
    val thumbnailQualities = mutableListOf<Int>()
    // Real JPEGs for the full photo, and too large ones for the thumbnail.
    val bigThumbnails =
        AndroidPhotoPreparer(context.contentResolver) { bitmap, quality ->
          if (bitmap.width > THUMBNAIL_MAX_SIDE) {
            jpegOf(bitmap, quality)
          } else {
            thumbnailQualities += quality
            ByteArray(THUMBNAIL_MAX_BYTES + 1)
          }
        }

    assertEquals(
        PreparePhotoResult.TooLarge,
        bigThumbnails.prepare(picked(twoColorJpeg(width = 2000, height = 1000))),
    )
    assertEquals(THUMBNAIL_QUALITIES, thumbnailQualities)
  }
}
