// Contributors: OpenAI Codex (GPT-6.2 Sol, high; #450 under Lucas Pinto Ricardo's supervision and
// approval).
// Contributors: OpenAI Codex (verify session Firestore provider, #109).
// Contributors: Claude (wrote this test, #45).
// Contributors: Claude (Opus 5.5, Anthropic) (the session's photo cache, #424); Konstantinos
// Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.firebase

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.firestore.FirebaseFirestore
import com.polysocial.model.photo.FilePhotoCache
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

  @Test
  fun theApp_usesTheDefaultFirestoreInstance() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    if (FirebaseApp.getApps(context).isEmpty()) {
      FirebaseApp.initializeApp(
          context,
          FirebaseOptions.Builder()
              .setApplicationId("1:0:android:0")
              .setProjectId("polysocial-test")
              .setApiKey("test")
              .build(),
      )
    }

    assertSame(
        FirebaseFirestore.getInstance(),
        FirebaseModule.firestore(
            FirestoreSession(ProfileFriendsCache(context), FilePhotoCache(context))
        ),
    )
  }
}
