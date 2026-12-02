// Contributors: Claude (Opus 5.5, Anthropic) (the photo preparation's device tests, #424);
// Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.photo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.provider.ContactsContract
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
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
 * graphics don't really decode, scale or encode. The test images are drawn here; no real photo.
 */
@RunWith(AndroidJUnit4::class)
class AndroidPhotoPreparerTest {
  private val context = InstrumentationRegistry.getInstrumentation().targetContext
  // Built as Hilt builds it.
  private val preparer = AndroidPhotoPreparer(context)
  private val written = mutableListOf<File>()

  @After fun deleteTheImages() = written.forEach { it.delete() }

  /** [bytes] as a file in the app's cache, and its URI, as the photo picker would give one. */
  private fun picked(bytes: ByteArray): Uri {
    val file = File.createTempFile("picked", ".jpg", context.cacheDir).also { it.writeBytes(bytes) }
    written += file
    return Uri.fromFile(file)
  }

  /** A [width] × [height] JPEG, red on its left half and blue on its right. */
  private fun twoColorJpeg(width: Int, height: Int): ByteArray {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    for (x in 0 until width) {
      for (y in 0 until height) bitmap.setPixel(x, y, if (x < width / 2) Color.RED else Color.BLUE)
    }
    return ByteArrayOutputStream()
        .also { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        .toByteArray()
        .also { bitmap.recycle() }
  }

  /**
   * [jpeg] with an EXIF block right after its start: orientation 6 (turn it 90° clockwise to see it
   * upright), as phones store photos taken upright, and a GPS latitude reference, as a photo with
   * its location has.
   */
  private fun withExif(jpeg: ByteArray): ByteArray {
    val tiff = ByteBuffer.allocate(56).order(ByteOrder.LITTLE_ENDIAN)
    tiff.put('I'.code.toByte()).put('I'.code.toByte()).putShort(42).putInt(8)
    // IFD0 at 8: the orientation and the GPS IFD's offset, 38.
    tiff.putShort(2)
    tiff.putShort(0x0112).putShort(3).putInt(1).putShort(6).putShort(0)
    tiff.putShort(0x8825.toShort()).putShort(4).putInt(1).putInt(38)
    tiff.putInt(0)
    // The GPS IFD at 38: GPSLatitudeRef = "N".
    tiff.putShort(1)
    tiff.putShort(0x0001).putShort(2).putInt(2).put('N'.code.toByte()).put(0).put(0).put(0)
    tiff.putInt(0)
    val payload = "Exif".toByteArray() + byteArrayOf(0, 0) + tiff.array()
    val length = payload.size + 2
    val app1 =
        byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (length shr 8).toByte(), length.toByte()) +
            payload
    return jpeg.copyOfRange(0, 2) + app1 + jpeg.copyOfRange(2, jpeg.size)
  }

  private fun ByteArray.contains(text: String): Boolean =
      String(this, Charsets.ISO_8859_1).contains(text)

  private fun decode(bytes: ByteArray): Bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)

  private fun isRed(color: Int) = Color.red(color) > 200 && Color.blue(color) < 60

  private fun isBlue(color: Int) = Color.blue(color) > 200 && Color.red(color) < 60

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
      val image = decode(bytes)
      // Turned upright: portrait, its left half (red) now on top.
      assertTrue("${image.width} x ${image.height}", image.height > image.width)
      assertTrue(isRed(image.getPixel(image.width / 2, image.height / 4)))
      assertTrue(isBlue(image.getPixel(image.width / 2, image.height * 3 / 4)))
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
        preparer.prepare(Uri.fromFile(File(context.cacheDir, "deleted-photo.jpg"))),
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
