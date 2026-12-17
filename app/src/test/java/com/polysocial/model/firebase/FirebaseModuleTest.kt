// Contributors: OpenAI Codex (include the session outbox and sync receipts in the fixture, #641 and
// #644).
// Contributors: OpenAI Codex (GPT-6.2 Sol, high; #450 under Lucas Pinto Ricardo's supervision and
// approval).
// Contributors: OpenAI Codex (verify session Firestore provider, #109).
// Contributors: Claude (wrote this test, #45).
// Contributors: Claude (Opus 5.5, Anthropic) (the session's photo cache and the Cloud Storage
// provider's test, #424); Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.firebase

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.storage.FirebaseStorage
import com.polysocial.model.chat.PreferencesChatOutboxStore
import com.polysocial.model.photo.FilePhotoCache
import com.polysocial.model.user.AndroidCameraPhotoFile
import com.polysocial.model.user.ProfileDetailsReceiptStore
import com.polysocial.model.user.ProfilePhotoCache
import io.mockk.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class FirebaseModuleTest {

  @Test
  fun injectedCacheClearsTheSameDatabaseRepositoriesReceive() = runTest {
    val old = mockk<FirebaseFirestore>()
    val fresh = mockk<FirebaseFirestore>()
    var instances = 0
    val session = FirestoreSession { if (instances++ == 0) old else fresh }
    every { old.terminate() } returns Tasks.forResult(null)
    every { old.clearPersistence() } returns Tasks.forResult(null)
    val cache = FirebaseModule.sessionCache(session)
    assertSame(old, FirebaseModule.firestore(session))
    assertEquals(CacheClearResult.Cleared, cache.clear())
    assertSame(fresh, FirebaseModule.firestore(session))
    verifyOrder {
      old.terminate()
      old.clearPersistence()
    }
  }

  /** Initializes the default [FirebaseApp] once, with a bucket for Cloud Storage. */
  private fun defaultApp(context: Context) {
    if (FirebaseApp.getApps(context).isEmpty()) {
      FirebaseApp.initializeApp(
          context,
          FirebaseOptions.Builder()
              .setApplicationId("1:0:android:0")
              .setProjectId("polysocial-test")
              .setApiKey("test")
              .setStorageBucket("polysocial-test.appspot.com")
              .build(),
      )
    }
  }

  @Test
  fun theApp_usesTheDefaultFirestoreInstance() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    defaultApp(context)

    assertSame(
        FirebaseFirestore.getInstance(),
        FirebaseModule.firestore(
            FirestoreSession(
                ProfileFriendsCache(context),
                FilePhotoCache(context),
                ProfilePhotoCache(context),
                AndroidCameraPhotoFile(context),
                PreferencesChatOutboxStore(context),
                ProfileDetailsReceiptStore(context),
            )
        ),
    )
  }

  @Test
  fun theApp_usesTheDefaultStorage_retryingForAtMost30Seconds() {
    defaultApp(ApplicationProvider.getApplicationContext())

    val storage = FirebaseModule.storage()

    assertSame(FirebaseStorage.getInstance(), storage)
    assertEquals(30_000L, storage.maxUploadRetryTimeMillis)
    assertEquals(30_000L, storage.maxDownloadRetryTimeMillis)
    assertEquals(30_000L, storage.maxOperationRetryTimeMillis)
    assertEquals(30_000L, storage.maxChunkUploadRetry)
  }
}
