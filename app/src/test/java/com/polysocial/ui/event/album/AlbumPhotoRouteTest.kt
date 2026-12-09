// Contributors: Claude (Opus 5.5, Anthropic) (the full-screen photo's route, #426); Konstantinos
// Perdikeas (directed, reviewed and owns it).
package com.polysocial.ui.event.album

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.network.FakeNetworkMonitor
import com.polysocial.model.photo.CachedPhotoReader
import com.polysocial.model.photo.FakePhotoCache
import com.polysocial.model.photo.FakePhotoRepository
import com.polysocial.model.photo.Photo
import com.polysocial.model.photo.PhotoStatus
import com.polysocial.model.photo.PreparedPhoto
import com.polysocial.model.user.FakePublicProfileRepository
import com.polysocial.ui.event.detail.EventDetailViewModel
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** [AlbumPhotoRoute] with a real [AlbumPhotoViewModel] on fakes: when it leaves the screen. */
@RunWith(AndroidJUnit4::class)
class AlbumPhotoRouteTest {
  @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

  private val now = Instant.parse("2026-12-04T22:00:00Z")
  private val photos = FakePhotoRepository(currentUid = STUDENT, now = now)
  private var backs = 0

  private fun show(opened: String) {
    val clock = Clock.fixed(now, ZoneOffset.UTC)
    val viewModel =
        AlbumPhotoViewModel(
            SavedStateHandle(
                mapOf(
                    EventDetailViewModel.EVENT_ID_ARG to EVENT,
                    AlbumPhotoViewModel.PHOTO_ID_ARG to opened,
                )
            ),
            photos,
            CachedPhotoReader(photos, FakePhotoCache(), clock),
            FakePublicProfileRepository(mutableMapOf()),
            FakeAuthRepository(AuthUser(STUDENT, "student@epfl.ch", isEmailVerified = true)),
            FakeNetworkMonitor(online = true),
            clock,
        )
    rule.setContent { AlbumPhotoRoute(onBack = { backs++ }, viewModel = viewModel) }
  }

  @Test
  fun aPhotoNoLongerInTheAlbum_leavesTheScreen_once() {
    show(opened = "a_0")

    rule.waitUntil(5_000) { backs > 0 }
    rule.waitForIdle()
    assertEquals(1, backs)
  }

  @Test
  fun systemBack_leavesTheScreen() {
    photos.seedPhoto(
        Photo(EVENT, "a_0", STUDENT, "upload-a_0", PhotoStatus.READY, now, now.plusSeconds(86_400)),
        PreparedPhoto(byteArrayOf(1), byteArrayOf(0)),
    )
    show(opened = "a_0")
    rule.waitUntil(5_000) {
      rule.onAllNodes(hasTestTag(AlbumPhotoTags.PAGER)).fetchSemanticsNodes().isNotEmpty()
    }

    rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }

    rule.waitForIdle()
    assertEquals(1, backs)
  }

  private companion object {
    const val EVENT = "event-1"
    const val STUDENT = "student"
  }
}
