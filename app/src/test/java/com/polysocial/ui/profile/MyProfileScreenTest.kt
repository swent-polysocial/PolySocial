// Contributors: Claude (Sonnet 5.5, Anthropic) (wrote these tests of the signed-in student's own
// profile screen, #495).
// Contributors: OpenAI Codex (displaying the optional profile username, #451).
// Contributors: Claude (Opus 5.5, Anthropic) (Figma review fixes, #451).
// Contributors: OpenAI Codex (tested pending and rejected saves on My profile, #644).
package com.polysocial.ui.profile

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.R
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.photo.twoColorJpeg
import com.polysocial.model.user.FakeProfilePhotoRepository
import com.polysocial.model.user.FakePublicProfileRepository
import com.polysocial.model.user.FakeUserProfileRepository
import com.polysocial.model.user.ProfileDetailsSync
import com.polysocial.model.user.ProfilePhotoResult
import com.polysocial.model.user.PublicProfile
import com.polysocial.resources.C
import com.polysocial.ui.common.ShownPhoto
import com.polysocial.ui.theme.PolySocialTheme
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h800dp")
class MyProfileScreenTest {
  @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

  private val context = ApplicationProvider.getApplicationContext<Context>()
  private val me = PublicProfile("me", "Demo Student", "IN", "BA3", setOf("sports", "cinema"))
  private val calls = mutableListOf<String>()

  private fun show(
      state: StudentProfileUiState,
      photo: ShownPhoto? = null,
      detailsSync: ProfileDetailsSync = ProfileDetailsSync.Idle,
  ) {
    compose.setContent {
      PolySocialTheme {
        MyProfileScreen(
            state,
            onBack = { calls += "back" },
            onEdit = { calls += "edit" },
            onRetry = { calls += "retry" },
            photo = photo,
            detailsSync = detailsSync,
        )
      }
    }
  }

  private fun string(resource: Int) = context.getString(resource)

  @Test
  fun found_showsMyProfileAsOthersSeeIt_withAnEditButton() {
    show(StudentProfileUiState.Found(me))

    compose.onNodeWithText(string(R.string.my_profile_title)).assertIsDisplayed()
    compose.onNodeWithTag(C.Tag.student_profile_name).assertTextEquals("Demo Student")
    compose.onNodeWithTag(C.Tag.student_profile_details).assertTextEquals("IN · BA3")
    compose.onNodeWithTag(C.Tag.student_profile_username).assertDoesNotExist()
    compose.onAllNodesWithTag(C.Tag.student_profile_interest).assertCountEquals(2)
    compose.onNodeWithTag(C.Tag.my_profile_edit).assertIsDisplayed()
  }

  @Test
  fun pendingProfileDetailsAreVisibleAfterLeavingTheEditor() {
    show(StudentProfileUiState.Found(me), detailsSync = ProfileDetailsSync.Pending)

    compose
        .onNodeWithTag(MY_PROFILE_DETAILS_SYNC)
        .assertTextEquals(string(R.string.edit_profile_sync_pending))
  }

  @Test
  fun rejectedProfileDetailsShowTheErrorAndKeepEditAvailable() {
    show(StudentProfileUiState.Found(me), detailsSync = ProfileDetailsSync.Failed)

    compose.onNodeWithText(string(R.string.edit_profile_sync_failed_body)).assertIsDisplayed()
    compose.onNodeWithTag(C.Tag.my_profile_edit).performClick()
    assertEquals(listOf("edit"), calls)
  }

  @Test
  fun aClaimedUsernameIsShownWithOneAtSignBetweenTheNameAndTheDetails() {
    show(StudentProfileUiState.Found(me.copy(username = "demo_3")))
    val username = compose.onNodeWithTag(C.Tag.student_profile_username)
    username.assertTextEquals("@demo_3")

    val top = { tag: String -> compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.top }
    assertTrue(top(C.Tag.student_profile_name) < top(C.Tag.student_profile_username))
    assertTrue(top(C.Tag.student_profile_username) < top(C.Tag.student_profile_details))
  }

  @Test
  fun theEditButtonOpensEditProfile_andBackLeaves() {
    show(StudentProfileUiState.Found(me))

    compose.onNodeWithTag(C.Tag.my_profile_edit).performClick()
    compose.onNodeWithTag(C.Tag.my_profile_back).performClick()

    assertEquals(listOf("edit", "back"), calls)
  }

  @Test
  fun loading_showsTheSharedLoadingState_withoutEdit() {
    show(StudentProfileUiState.Loading)

    compose.onNodeWithTag(C.Tag.student_profile_loading).assertIsDisplayed()
    compose.onAllNodesWithTag(C.Tag.my_profile_edit).assertCountEquals(0)
  }

  @Test
  fun aMissingPublicProfile_neverSaysTheStudentCantBeFound_andStillOffersEdit() {
    show(StudentProfileUiState.NotFound)

    compose.onNodeWithTag(C.Tag.my_profile_not_ready).assertIsDisplayed()
    compose.onNodeWithText(string(R.string.my_profile_not_ready_title)).assertIsDisplayed()
    compose.onAllNodesWithTag(C.Tag.student_profile_not_found).assertCountEquals(0)
    compose.onNodeWithTag(C.Tag.my_profile_edit).assertIsDisplayed()
  }

  @Test
  fun couldNotLoad_offersRetry_withoutEdit() {
    show(StudentProfileUiState.CouldNotLoad)

    compose.onNodeWithTag(C.Tag.student_profile_error).assertIsDisplayed()
    compose.onNodeWithText(string(R.string.retry)).performClick()

    assertEquals(listOf("retry"), calls)
    compose.onAllNodesWithTag(C.Tag.my_profile_edit).assertCountEquals(0)
  }

  @Test
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  fun myPhoto_replacesMyInitialsOnTheCard() {
    show(StudentProfileUiState.Found(me), ShownPhoto(twoColorJpeg(8, 8)))

    compose.waitUntil(5_000) {
      compose.onAllNodesWithTag(C.Tag.profile_photo).fetchSemanticsNodes().isNotEmpty()
    }
    compose.onNodeWithTag(C.Tag.profile_photo).assertIsDisplayed()
    compose.onNodeWithText("DS").assertDoesNotExist()
  }

  @Test
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  fun theRoute_showsMyPhoto_onceAReadThatFailedIsTriedAgainOnReturning() {
    val photos = FakeProfilePhotoRepository("me")
    photos.photos["me"] = twoColorJpeg(8, 8)
    photos.readFailure = ProfilePhotoResult.NetworkError
    val viewModel =
        MyProfileViewModel(
            FakeAuthRepository(AuthUser("me", "demo@epfl.ch", true, "Demo Student")),
            FakePublicProfileRepository(
                mutableMapOf(
                    "me" to me.copy(photoUpdatedAt = Instant.parse("2026-12-07T09:00:00Z"))
                )
            ),
            photos,
            FakeUserProfileRepository(),
        )
    compose.setContent { PolySocialTheme { MyProfileRoute({}, {}, viewModel) } }
    compose.waitForIdle()
    compose.onNodeWithText("DS").assertIsDisplayed()
    compose.onNodeWithTag(C.Tag.profile_photo).assertDoesNotExist()

    // Back online, the student comes back to My profile, from Edit profile or another app.
    photos.readFailure = null
    compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
    compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

    compose.waitUntil(5_000) {
      compose.onAllNodesWithTag(C.Tag.profile_photo).fetchSemanticsNodes().isNotEmpty()
    }
    compose.onNodeWithText("DS").assertDoesNotExist()
  }

  @Test
  fun withoutAPhoto_theCardShowsMyInitials() {
    show(StudentProfileUiState.Found(me))

    compose.onNodeWithText("DS").assertIsDisplayed()
    compose.onNodeWithTag(C.Tag.profile_photo).assertDoesNotExist()
  }
}
