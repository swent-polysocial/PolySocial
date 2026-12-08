// Contributors: Claude
package com.polysocial.model.user

import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The camera's file, shared through the manifest's FileProvider (#453). */
@RunWith(AndroidJUnit4::class)
class AndroidCameraPhotoFileTest {
  private val context = ApplicationProvider.getApplicationContext<Context>()
  private val camera = AndroidCameraPhotoFile(context)
  private val photo = File(context.cacheDir, "camera/profile_photo.jpg")

  // One test only: Robolectric gives each test its own cache folder, while FileProvider keeps the
  // folder it first saw for the whole run, so a second test's file would be outside it.
  @Test
  fun theCameraWritesThroughTheProvider_aNewPhotoReplacesItAndDeleteRemovesIt() {
    val uri = camera.create()!!
    assertEquals("content", uri.scheme)
    assertEquals("com.polysocial.camera", uri.authority)
    context.contentResolver.openOutputStream(uri)!!.use { it.write(byteArrayOf(1, 2, 3)) }
    assertArrayEquals(byteArrayOf(1, 2, 3), photo.readBytes())

    assertEquals(uri, camera.create())
    assertFalse(photo.exists())

    photo.writeBytes(byteArrayOf(4))
    camera.delete()
    assertFalse(photo.exists())
    camera.delete()
    assertFalse(photo.exists())
  }

  @Test
  fun delete_saysWhetherAPhotoIsLeft() {
    assertTrue("nothing to delete", camera.delete())
    photo.parentFile!!.mkdirs()
    photo.writeBytes(byteArrayOf(1))
    assertTrue(camera.delete())
    assertFalse(photo.exists())

    // A folder with a file in it, in the photo's place: File.delete can't remove it.
    File(photo, "left").apply {
      parentFile!!.mkdirs()
      writeBytes(byteArrayOf(2))
    }
    assertFalse(camera.delete())
    assertTrue(photo.exists())
  }

  @Test
  fun withoutAProviderForTheAppsAuthority_thereIsNoFileToGive() {
    val otherApp =
        object : ContextWrapper(context) {
          override fun getPackageName() = "com.example.other"
        }

    assertNull(AndroidCameraPhotoFile(otherApp).create())
  }
}
