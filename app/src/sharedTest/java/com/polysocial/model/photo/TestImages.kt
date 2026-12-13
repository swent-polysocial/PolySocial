// Contributors: Claude (Opus 5.5, Anthropic) (the photo preparation's device tests, #424);
// Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.photo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertTrue

// Images drawn for the photo tests, no real photo: on the device for the photo preparers' tests,
// the album's (#424) and the profile photo's (#453), and in the JVM tests of the profile photo's
// screens (#453), which need Robolectric's native graphics (`@GraphicsMode(NATIVE)`).

/**
 * Files written to [context]'s cache as the photo picker would give them; [deleteAll] removes them
 * after a test.
 */
class PickedImages(private val context: Context) {
  private val written = mutableListOf<File>()

  /** [bytes] as a file in the app's cache, and its URI. */
  fun picked(bytes: ByteArray): Uri {
    val file = File.createTempFile("picked", ".jpg", context.cacheDir).also { it.writeBytes(bytes) }
    written += file
    return Uri.fromFile(file)
  }

  /** The URI of a file that was deleted, as a picked file can be before it is read. */
  fun deleted(): Uri = Uri.fromFile(File(context.cacheDir, "deleted-photo.jpg"))

  fun deleteAll() = written.forEach { it.delete() }
}

/** A [width] × [height] JPEG, red on its left half and blue on its right. */
fun twoColorJpeg(width: Int, height: Int): ByteArray {
  val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
  for (x in 0 until width) {
    for (y in 0 until height) bitmap.setPixel(x, y, if (x < width / 2) Color.RED else Color.BLUE)
  }
  return bitmap.toJpeg()
}

/** An 8 × 8 JPEG of one [color], so a screen test can tell whose photo a row draws. */
fun oneColorJpeg(color: Int): ByteArray =
    Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }.toJpeg()

/** This bitmap as a JPEG; the bitmap is recycled. */
private fun Bitmap.toJpeg(): ByteArray =
    ByteArrayOutputStream()
        .also { compress(Bitmap.CompressFormat.JPEG, 95, it) }
        .toByteArray()
        .also { recycle() }

/**
 * [jpeg] with an EXIF block right after its start: orientation 6 (turn it 90° clockwise to see it
 * upright), as phones store photos taken upright, and a GPS latitude reference, as a photo with its
 * location has.
 */
fun withExif(jpeg: ByteArray): ByteArray {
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
      byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (length shr 8).toByte(), length.toByte()) + payload
  return jpeg.copyOfRange(0, 2) + app1 + jpeg.copyOfRange(2, jpeg.size)
}

/** Whether these bytes hold [text], as an EXIF block holds "Exif". */
fun ByteArray.contains(text: String): Boolean = String(this, Charsets.ISO_8859_1).contains(text)

fun decode(bytes: ByteArray): Bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)

/**
 * Fails unless [image], drawn by [twoColorJpeg] and stored with [withExif]'s orientation, is turned
 * upright: portrait, its left half (red) now on top.
 */
fun assertTurnedUpright(image: Bitmap) {
  assertTrue("${image.width} x ${image.height}", image.height > image.width)
  assertTrue(isRed(image.getPixel(image.width / 2, image.height / 4)))
  assertTrue(isBlue(image.getPixel(image.width / 2, image.height * 3 / 4)))
}

private fun isRed(color: Int) = Color.red(color) > 200 && Color.blue(color) < 60

private fun isBlue(color: Int) = Color.blue(color) > 200 && Color.red(color) < 60
