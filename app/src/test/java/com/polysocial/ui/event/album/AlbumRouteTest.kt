// Contributors: Claude (Opus 5.5, Anthropic) (wrote this route test of picking a photo left
// uploading again, after Lucas's #637 review); Konstantinos Perdikeas (directed, reviewed and owns
// it).
package com.polysocial.ui.event.album

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.auth.FakeAuthSessionSource
import com.polysocial.model.checkin.FakeCheckInRepository
import com.polysocial.model.event.FakeEventRepository
import com.polysocial.model.event.validEvent
import com.polysocial.model.network.FakeNetworkMonitor
import com.polysocial.model.photo.CachedPhotoReader
import com.polysocial.model.photo.FakePhotoCache
import com.polysocial.model.photo.FakePhotoPreparer
import com.polysocial.model.photo.FakePhotoRepository
import com.polysocial.model.photo.Photo
import com.polysocial.model.photo.PhotoStatus
import com.polysocial.model.photo.PhotoUploads
import com.polysocial.ui.event.detail.EventDetailViewModel
import com.polysocial.ui.theme.PolySocialTheme
import com.polysocial.utils.MainDispatcherRule
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/**
 * The album's route (#388) with the real photo picker contracts: Android's picker is a fake
 * [ActivityResultRegistry] that answers each launch at once with [FakePicker.answer].
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AlbumRouteTest {
  @get:Rule(order = 0) val main = MainDispatcherRule(UnconfinedTestDispatcher())
  @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()

  private val now = Instant.parse("2026-12-04T22:00:00Z")
  private val eventStart = Instant.parse("2026-12-04T19:00:00Z")
  private val photos = FakePhotoRepository(currentUid = STUDENT, now = now)
  private val preparer = FakePhotoPreparer()
  private val checkIns = FakeCheckInRepository(currentUid = STUDENT)
  private val auth = FakeAuthRepository(AuthUser(STUDENT, "lea@epfl.ch", isEmailVerified = true))
  private val picker = FakePicker()
  private val picked = Uri.parse("content://media/picked/1")

  /** Android's photo picker: records each launch and answers it at once with [answer]. */
  private class FakePicker : ActivityResultRegistry() {
    val launches = mutableListOf<Pair<Class<*>, Any?>>()
    var answer: Uri? = null

    override fun <I, O> onLaunch(
        requestCode: Int,
        contract: ActivityResultContract<I, O>,
        input: I,
        options: ActivityOptionsCompat?,
    ) {
      launches += contract.javaClass to input
      dispatchResult(requestCode, answer)
    }
  }

  /** The photo [STUDENT] left `uploading` in slot 3 when the app closed. */
  private val left =
      Photo(
          EVENT,
          "${STUDENT}_3",
          STUDENT,
          "upload-3",
          PhotoStatus.UPLOADING,
          now.minusSeconds(1_200),
          now.plusSeconds(30L * 86_400),
      )

  private fun show() {
    val events =
        FakeEventRepository().apply {
          seed(
              validEvent("Balélec warm-up", eventStart, eventStart.plusSeconds(7_200))
                  .copy(id = EVENT)
          )
        }
    checkIns.seedCheckIn(EVENT, STUDENT, eventStart)
    photos.seedPhoto(left)
    val clock = Clock.fixed(now, ZoneOffset.UTC)
    val cache = FakePhotoCache()
    val viewModel =
        AlbumViewModel(
            SavedStateHandle(mapOf(EventDetailViewModel.EVENT_ID_ARG to EVENT)),
            events,
            photos,
            CachedPhotoReader(photos, cache, clock),
            cache,
            PhotoUploads(
                photos,
                preparer,
                auth,
                FakeAuthSessionSource(STUDENT),
                CoroutineScope(main.dispatcher),
            ),
            checkIns,
            auth,
            FakeNetworkMonitor(online = true),
            clock,
        )
    val owner =
        object : ActivityResultRegistryOwner {
          override val activityResultRegistry = picker
        }
    compose.setContent {
      PolySocialTheme {
        CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
          AlbumRoute(onBack = {}, onOpenPhoto = {}, viewModel = viewModel)
        }
      }
    }
  }

  private fun retryTheLeftPhoto() {
    compose.onNodeWithTag(AlbumAddTags.FAILED_TILE).performClick()
    compose.waitForIdle()
  }

  @Test
  fun aPhotoLeftUploading_opensTheSinglePicker_aCancelWritesNothing_thenAPickFinishesIt() {
    show()

    retryTheLeftPhoto()

    val (contract, request) = picker.launches.single()
    assertEquals(ActivityResultContracts.PickVisualMedia::class.java, contract)
    assertEquals(
        ActivityResultContracts.PickVisualMedia.ImageOnly,
        (request as PickVisualMediaRequest).mediaType,
    )
    assertEquals(emptyList<Uri>(), preparer.prepared)
    assertEquals(left, photos.photoOf(EVENT, left.id))
    compose.onNodeWithTag(AlbumAddTags.FAILED_TILE).assertExists()

    picker.answer = picked
    retryTheLeftPhoto()

    assertEquals(2, picker.launches.size)
    assertEquals(ActivityResultContracts.PickVisualMedia::class.java, picker.launches[1].first)
    assertEquals(listOf(picked), preparer.prepared)
    val finished = photos.photoOf(EVENT, left.id)
    assertEquals(PhotoStatus.READY, finished?.status)
    assertEquals(left.uploadId, finished?.uploadId)
    assertNull(photos.photoOf(EVENT, "${STUDENT}_0"))
  }

  private companion object {
    const val EVENT = "event-1"
    const val STUDENT = "student-1"
  }
}
