// Contributors: Claude
package com.polysocial.model.user

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Inject

/**
 * The file the phone's camera app writes a new profile photo to (#453), before it is prepared
 * ([ProfilePhotoPreparer]): the camera app can only save a full-size photo to a file the app gives
 * it. That photo still holds its location and other details, so it is deleted as soon as it is
 * prepared, or when the camera app closes without one; only the prepared JPEG leaves the phone. If
 * the app closes first, the next [create] replaces it, and the session's cleanup (logout, account
 * deletion, another account) deletes it.
 */
interface CameraPhotoFile {
  /**
   * An empty file the camera app may write to, as a content URI it can open, or null when it can't
   * be made. Each call replaces the previous photo, if any was left.
   */
  fun create(): Uri?

  /**
   * Deletes the camera's photo, if there is one: true when none is left, false when it is still
   * there. Edit profile needn't check, since the next [create] or the session's cleanup deletes a
   * photo left; the session's cleanup fails on false, so logout reports it and tries again.
   */
  fun delete(): Boolean
}

/**
 * [CameraPhotoFile] in this app's cache (`cacheDir/camera/profile_photo.jpg`), which the camera app
 * opens through the app's [FileProvider] ([CAMERA_PHOTO_AUTHORITY], `res/xml/camera_photo_paths`).
 * Only one photo is taken at a time, so the file has one fixed name.
 */
class AndroidCameraPhotoFile @Inject constructor(@ApplicationContext private val context: Context) :
    CameraPhotoFile {
  private val file
    get() = File(File(context.cacheDir, CAMERA_PHOTO_FOLDER), CAMERA_PHOTO_NAME)

  override fun create(): Uri? =
      try {
        val photo = file
        photo.parentFile?.mkdirs()
        photo.delete()
        FileProvider.getUriForFile(context, context.packageName + CAMERA_PHOTO_AUTHORITY, photo)
      } catch (e: IllegalArgumentException) {
        // No FileProvider shares this folder under that authority.
        null
      }

  override fun delete(): Boolean {
    val photo = file
    return photo.delete() || !photo.exists()
  }
}

/** The suffix of the camera's [FileProvider] authority, after the app's package name. */
const val CAMERA_PHOTO_AUTHORITY = ".camera"

private const val CAMERA_PHOTO_FOLDER = "camera"
private const val CAMERA_PHOTO_NAME = "profile_photo.jpg"

/** Tells Hilt to inject [AndroidCameraPhotoFile] wherever a [CameraPhotoFile] is needed (#453). */
@Module
@InstallIn(SingletonComponent::class)
abstract class CameraPhotoModule {
  @Binds abstract fun cameraPhotoFile(file: AndroidCameraPhotoFile): CameraPhotoFile
}
