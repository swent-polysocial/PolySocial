// Contributors: OpenAI Codex (verify session cleanup erases queued messages, #641).
// Contributors: Claude (Opus 5.5, Anthropic) (the session's local caches' tests, #424);
// Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.firebase

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.FirebaseFirestore
import com.polysocial.model.chat.ChatDestination
import com.polysocial.model.chat.OutboxMessage
import com.polysocial.model.chat.PreferencesChatOutboxStore
import com.polysocial.model.photo.FakePhotoCache
import com.polysocial.model.photo.Photo
import com.polysocial.model.photo.PhotoFile
import com.polysocial.model.photo.PhotoStatus
import com.polysocial.model.user.AndroidCameraPhotoFile
import com.polysocial.model.user.FakeCameraPhotoFile
import com.polysocial.model.user.ProfilePhotoCache
import com.polysocial.model.user.PublicProfile
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/**
 * The session's cleanup also clears the album's photos (#424), the profile photos and the camera's
 * photo (#453), with the friends' cache.
 */
@RunWith(AndroidJUnit4::class)
class LocalCachesCleanerTest {
  @get:Rule val folder = TemporaryFolder()

  private val friends =
      ProfileFriendsCache(
          ApplicationProvider.getApplicationContext<Context>()
              .getSharedPreferences("local-caches-test", Context.MODE_PRIVATE)
      )
  private val photos = FakePhotoCache()
  private val profilePhotos by lazy { ProfilePhotoCache(File(folder.root, "profile_photos")) }
  private val camera = FakeCameraPhotoFile()
  private val outbox = PreferencesChatOutboxStore(ApplicationProvider.getApplicationContext())
  private val photo =
      Photo("e1", "u1_0", "u1", "AbCdEfGhIjKlMnOpQr_-09", PhotoStatus.READY, null, Instant.MAX)
  private val profile = PublicProfile("u2", "Fictional Student", "IN", "BA1")

  @Test
  fun clearing_emptiesTheFriendsAndThePhotosCaches() = runTest {
    friends.remember("u1", profile, listOf("u3"))
    photos.store(photo, PhotoFile.THUMBNAIL, byteArrayOf(1), photos.session)
    profilePhotos.store("u2", Instant.EPOCH, byteArrayOf(2), profilePhotos.session)

    outbox.clear()
    outbox.update {
      listOf(
          OutboxMessage(
              ChatDestination.Group("event", "group"),
              "draft",
              "u1",
              "Hello",
              Instant.EPOCH,
          )
      )
    }

    localCachesCleaner(friends, photos, profilePhotos, camera, outbox::clear)()

    assertTrue(outbox.snapshot.value.messages.isEmpty())
    assertFalse(friends.matches("u1", profile, listOf("u3")))
    assertFalse(photos.contains(photo, PhotoFile.THUMBNAIL))
    assertEquals(1, photos.clears)
    assertNull(profilePhotos.read("u2", Instant.EPOCH))
    // The camera's full-size photo, left when the app closed while the camera app was open.
    assertEquals(1, camera.deletes)
  }

  @Test
  // Real time: FirestoreSession.clear has a 10 s timeout, which virtual time would fire at once
  // while the caches clear on the IO dispatcher.
  fun aPhotoCacheThatCantBeCleared_failsTheSessionsCleanup() = runBlocking {
    photos.failClear = true
    try {
      localCachesCleaner(friends, photos, profilePhotos, camera, outbox::clear)()
      fail("the cleanup should fail")
    } catch (expected: IOException) {
      // FirestoreSession.clear turns it into CacheClearResult.UnexpectedError, below.
    }

    val db = mockk<FirebaseFirestore>()
    every { db.terminate() } returns Tasks.forResult(null)
    every { db.clearPersistence() } returns Tasks.forResult(null)
    val session =
        FirestoreSession(
            localCachesCleaner(friends, photos, profilePhotos, camera, outbox::clear)
        ) {
          db
        }
    assertEquals(CacheClearResult.UnexpectedError, session.clear())
    assertTrue(session.isBlocked)
    photos.failClear = false
    assertEquals(CacheClearResult.Cleared, session.clear())
  }

  @Test
  fun aCameraPhotoThatCantBeDeleted_failsTheSessionsCleanup_untilItIsGone() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val clean =
        localCachesCleaner(
            friends,
            photos,
            profilePhotos,
            AndroidCameraPhotoFile(context),
            outbox::clear,
        )
    // No photo left: nothing to delete.
    clean()
    // A folder with a file in it, in the photo's place: File.delete can't remove it.
    val left = File(context.cacheDir, "camera/profile_photo.jpg/left")
    left.parentFile!!.mkdirs()
    left.writeBytes(byteArrayOf(1))

    try {
      clean()
      fail("the cleanup should fail")
    } catch (expected: IOException) {
      // The photo still holds its location: FirestoreSession.clear reports UnexpectedError (above),
      // so logout says so and tries again.
    }

    left.delete()
    clean()
    assertFalse(left.parentFile!!.exists())
  }
}
