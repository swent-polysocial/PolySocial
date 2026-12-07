// Contributors: Claude
package com.polysocial.ui.profile

import android.Manifest
import android.app.Application
import android.content.ActivityNotFoundException
import android.net.Uri
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.R
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.photo.twoColorJpeg
import com.polysocial.model.user.FakeCameraPhotoFile
import com.polysocial.model.user.FakeProfilePhotoPreparer
import com.polysocial.model.user.FakeProfilePhotoRepository
import com.polysocial.model.user.FakeUserProfileRepository
import com.polysocial.model.user.FakeUsernameRepository
import com.polysocial.model.user.PrepareProfilePhotoResult
import com.polysocial.model.user.ProfileResult
import com.polysocial.model.user.RemoveProfilePhotoResult
import com.polysocial.model.user.SetProfilePhotoResult
import com.polysocial.model.user.UserProfile
import com.polysocial.resources.C
import com.polysocial.ui.theme.PolySocialTheme
import com.polysocial.utils.MainDispatcherRule
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Edit profile's photo row (#453) with the real route: the system photo picker, the camera
 * permission and the camera app are a fake [ActivityResultRegistry] that answers at once.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h800dp")
class EditProfilePhotoRouteTest {
  @get:Rule(order = 0) val main = MainDispatcherRule(UnconfinedTestDispatcher())
  @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()

  private val app = ApplicationProvider.getApplicationContext<Application>()
  private val profile = UserProfile("u1", "a@epfl.ch", "Test Student", "IN", "BA3")
  private val photos = FakeProfilePhotoRepository("u1")
  private val preparer = FakeProfilePhotoPreparer()
  private val camera = FakeCameraPhotoFile()
  private val picked = Uri.parse("content://media/picked/1")
  private val jpeg = twoColorJpeg(8, 8)
  private val system = FakeSystem()

  /**
   * The picker, permission dialog and camera app: each records what it was launched with and
   * answers [answers] for its contract at once, or throws like a missing app for one in [missing].
   */
  private class FakeSystem : ActivityResultRegistry() {
    val launches = mutableListOf<Pair<Class<*>, Any?>>()
    val answers = mutableMapOf<Class<*>, Any?>()
    val missing = mutableSetOf<Class<*>>()

    /** Contracts whose app stays open until the test calls [answer], instead of answering. */
    val held = mutableSetOf<Class<*>>()
    private val open = mutableMapOf<Class<*>, Int>()

    override fun <I, O> onLaunch(
        requestCode: Int,
        contract: ActivityResultContract<I, O>,
        input: I,
        options: ActivityOptionsCompat?,
    ) {
      if (contract.javaClass in missing) throw ActivityNotFoundException()
      launches += contract.javaClass to input
      if (contract.javaClass in held) open[contract.javaClass] = requestCode
      else dispatchResult(requestCode, answers[contract.javaClass])
    }

    /** The app [held] open for [contract] closes with [result]. */
    fun answer(contract: Class<*>, result: Any?) {
      dispatchResult(checkNotNull(open.remove(contract)) { "$contract isn't open" }, result)
    }
  }

  private fun string(id: Int) = app.getString(id)

  /** Shows the route; with [restoration], through it, so a test can recreate the screen. */
  private fun show(stored: UserProfile = profile, restoration: StateRestorationTester? = null) {
    val viewModel =
        EditProfileViewModel(
            FakeAuthRepository(AuthUser("u1", "a@epfl.ch", isEmailVerified = true)),
            FakeUserProfileRepository(ProfileResult.Found(stored)),
            FakeUsernameRepository("u1"),
            photos,
            preparer,
            camera,
        )
    val owner =
        object : ActivityResultRegistryOwner {
          override val activityResultRegistry = system
        }
    val content: @Composable () -> Unit = {
      PolySocialTheme {
        CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
          EditProfileRoute(onBack = {}, viewModel = viewModel)
        }
      }
    }
    if (restoration == null) compose.setContent(content) else restoration.setContent(content)
  }

  private fun choose(tag: String) {
    compose.onNodeWithTag(EditPhotoTags.ROW).performClick()
    compose.onNodeWithTag(tag).performClick()
    compose.waitForIdle()
  }

  private fun waitForThePhoto() =
      compose.waitUntil(5_000) {
        compose
            .onAllNodesWithTag(C.Tag.profile_photo, useUnmergedTree = true)
            .fetchSemanticsNodes()
            .isNotEmpty()
      }

  private fun grantCamera() = shadowOf(app).grantPermissions(Manifest.permission.CAMERA)

  @Test
  fun withoutAPhoto_theRowShowsTheInitials_andFigmasHint() {
    show()

    compose.onNodeWithTag(EditPhotoTags.INITIALS, useUnmergedTree = true).assertTextContains("TS")
    compose.onNodeWithTag(C.Tag.profile_photo, useUnmergedTree = true).assertDoesNotExist()
    compose.onNodeWithText(string(R.string.edit_profile_photo_add)).assertIsDisplayed()
    compose.onNodeWithText("Optional · visible to other students").assertIsDisplayed()
  }

  @Test
  fun theMenu_offersRemoveOnlyWhenThereIsAPhoto() {
    show()
    compose.onNodeWithTag(EditPhotoTags.ROW).performClick()

    compose.onNodeWithTag(EditPhotoTags.GALLERY).assertIsDisplayed()
    compose.onNodeWithTag(EditPhotoTags.CAMERA).assertIsDisplayed()
    compose.onNodeWithTag(EditPhotoTags.REMOVE).assertDoesNotExist()
  }

  @Test
  fun aPhotoFromTheGallery_isSaved_andReplacesTheInitials() {
    preparer.results[picked] = PrepareProfilePhotoResult.Prepared(jpeg)
    system.answers[ActivityResultContracts.PickVisualMedia::class.java] = picked
    show()

    choose(EditPhotoTags.GALLERY)
    waitForThePhoto()

    val (_, request) = system.launches.single()
    assertEquals(
        ActivityResultContracts.PickVisualMedia.ImageOnly,
        (request as PickVisualMediaRequest).mediaType,
    )
    assertArrayEquals(jpeg, photos.photos["u1"])
    compose.onNodeWithTag(EditPhotoTags.INITIALS, useUnmergedTree = true).assertDoesNotExist()
    compose.onNodeWithText(string(R.string.edit_profile_photo_change)).assertIsDisplayed()
  }

  @Test
  fun takingAPhoto_withTheCameraAllowed_savesIt_andDeletesTheCamerasFile() {
    grantCamera()
    preparer.results[camera.uri!!] = PrepareProfilePhotoResult.Prepared(jpeg)
    system.answers[ActivityResultContracts.TakePicture::class.java] = true
    show()

    choose(EditPhotoTags.CAMERA)
    waitForThePhoto()

    assertEquals(
        listOf(ActivityResultContracts.TakePicture::class.java to camera.uri),
        system.launches,
    )
    assertArrayEquals(jpeg, photos.photos["u1"])
    assertEquals(1, camera.deletes)
  }

  @Test
  fun takingAPhoto_asksForTheCameraFirst_thenOpensIt() {
    system.answers[ActivityResultContracts.RequestPermission::class.java] = true
    system.answers[ActivityResultContracts.TakePicture::class.java] = false
    show()

    choose(EditPhotoTags.CAMERA)

    assertEquals(
        listOf(
            ActivityResultContracts.RequestPermission::class.java to Manifest.permission.CAMERA,
            ActivityResultContracts.TakePicture::class.java to camera.uri,
        ),
        system.launches,
    )
    assertEquals(1, camera.deletes)
    assertEquals(emptyList<Uri>(), preparer.prepared)
  }

  @Test
  fun aRefusedCamera_saysSo_opensSettings_andGoesAwayOnceAllowedThere() {
    system.answers[ActivityResultContracts.RequestPermission::class.java] = false
    show()

    choose(EditPhotoTags.CAMERA)

    compose.onNodeWithText(string(R.string.edit_profile_photo_camera_off_title)).assertIsDisplayed()
    compose.onNodeWithTag(EditPhotoTags.TRY_AGAIN).assertDoesNotExist()
    compose.onNodeWithTag(EditPhotoTags.OPEN_SETTINGS).performClick()
    val settings = shadowOf(app).nextStartedActivity
    assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, settings.action)
    assertEquals(0, camera.creates)

    grantCamera()
    compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
    compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
    compose.waitForIdle()

    compose.onNodeWithTag(EditPhotoTags.PROBLEM).assertDoesNotExist()
  }

  @Test
  fun noCameraApp_saysSo_andDeletesTheFileItWasGiven() {
    grantCamera()
    system.missing += ActivityResultContracts.TakePicture::class.java
    show()

    choose(EditPhotoTags.CAMERA)

    compose.onNodeWithText(string(R.string.edit_profile_photo_no_camera_title)).assertIsDisplayed()
    assertEquals(1, camera.deletes)
  }

  @Test
  fun noGalleryApp_saysSo() {
    system.missing += ActivityResultContracts.PickVisualMedia::class.java
    show()

    choose(EditPhotoTags.GALLERY)

    compose.onNodeWithText(string(R.string.edit_profile_photo_no_gallery_title)).assertIsDisplayed()
  }

  @Test
  fun removingThePhoto_bringsBackTheInitials() {
    photos.photos["u1"] = jpeg
    show(profile.copy(photoUpdatedAt = Instant.parse("2026-12-07T09:00:00Z")))
    waitForThePhoto()

    choose(EditPhotoTags.REMOVE)

    compose.onNodeWithTag(EditPhotoTags.INITIALS, useUnmergedTree = true).assertIsDisplayed()
    compose.onNodeWithTag(C.Tag.profile_photo, useUnmergedTree = true).assertDoesNotExist()
    compose.onNodeWithText(string(R.string.edit_profile_photo_add)).assertIsDisplayed()
    assertNull(photos.photos["u1"])
  }

  @Test
  fun anOfflineUpload_saysNothingChanged_andTryAgainSavesIt() {
    preparer.results[picked] = PrepareProfilePhotoResult.Prepared(jpeg)
    system.answers[ActivityResultContracts.PickVisualMedia::class.java] = picked
    photos.setFailure = SetProfilePhotoResult.NetworkError
    show()

    choose(EditPhotoTags.GALLERY)

    compose.onNodeWithText(string(R.string.edit_profile_photo_save_failed)).assertIsDisplayed()
    compose.onNodeWithText(string(R.string.edit_profile_photo_offline)).assertIsDisplayed()
    compose.onNodeWithTag(EditPhotoTags.INITIALS, useUnmergedTree = true).assertIsDisplayed()
    photos.setFailure = null
    compose.onNodeWithTag(EditPhotoTags.TRY_AGAIN).performClick()
    waitForThePhoto()

    compose.onNodeWithTag(EditPhotoTags.PROBLEM).assertDoesNotExist()
    assertArrayEquals(jpeg, photos.photos["u1"])
  }

  @Test
  fun aFailedRemoval_saysSo_andTryAgainRemovesIt() {
    photos.photos["u1"] = jpeg
    photos.removeFailure = RemoveProfilePhotoResult.UnexpectedError
    show(profile.copy(photoUpdatedAt = Instant.parse("2026-12-07T09:00:00Z")))

    choose(EditPhotoTags.REMOVE)

    compose.onNodeWithText(string(R.string.edit_profile_photo_remove_failed)).assertIsDisplayed()
    compose.onNodeWithText(string(R.string.edit_profile_photo_failed_body)).assertIsDisplayed()
    photos.removeFailure = null
    compose.onNodeWithTag(EditPhotoTags.TRY_AGAIN).performClick()
    compose.waitForIdle()

    compose.onNodeWithTag(EditPhotoTags.PROBLEM).assertDoesNotExist()
    compose.onNodeWithText(string(R.string.edit_profile_photo_add)).assertIsDisplayed()
    assertNull(photos.photos["u1"])
  }

  @Test
  fun anImageThatCannotBeRead_asksForAnother_withoutTryAgain() {
    system.answers[ActivityResultContracts.PickVisualMedia::class.java] = picked
    show()

    choose(EditPhotoTags.GALLERY)

    compose.onNodeWithText(string(R.string.edit_profile_photo_invalid_title)).assertIsDisplayed()
    compose.onNodeWithTag(EditPhotoTags.TRY_AGAIN).assertDoesNotExist()
    assertEquals(emptyList<ByteArray>(), photos.setPhotos)
  }

  @Test
  fun whileAPhotoSaves_theRowShowsIt_andTheFormWaits() {
    val gate = CompletableDeferred<Unit>()
    preparer.gate = gate
    preparer.results[picked] = PrepareProfilePhotoResult.Prepared(jpeg)
    system.answers[ActivityResultContracts.PickVisualMedia::class.java] = picked
    show()

    choose(EditPhotoTags.GALLERY)

    compose.onNodeWithTag(EditPhotoTags.BUSY, useUnmergedTree = true).assertIsDisplayed()
    compose.onNodeWithText(string(R.string.edit_profile_photo_saving)).assertIsDisplayed()
    compose.onNodeWithTag(EditPhotoTags.ROW).assertIsNotEnabled()
    compose.onNodeWithTag(EditProfileTags.BACK).assertIsNotEnabled()
    compose.onNodeWithTag(EditProfileTags.SECTION).assertIsNotEnabled()
    gate.complete(Unit)
    waitForThePhoto()
    compose.onNodeWithTag(EditPhotoTags.BUSY, useUnmergedTree = true).assertDoesNotExist()
  }

  @Test
  fun aPhotoTakenWhileTheScreenIsRecreated_isStillSaved() {
    grantCamera()
    preparer.results[camera.uri!!] = PrepareProfilePhotoResult.Prepared(jpeg)
    system.held += ActivityResultContracts.TakePicture::class.java
    val restoration = StateRestorationTester(compose)
    show(restoration = restoration)
    choose(EditPhotoTags.CAMERA)

    // The phone turns while the camera app is open: Edit profile is drawn again from its saved
    // state, then the camera app answers.
    restoration.emulateSavedInstanceStateRestore()
    system.answer(ActivityResultContracts.TakePicture::class.java, true)
    waitForThePhoto()

    assertArrayEquals(jpeg, photos.photos["u1"])
    assertEquals(1, camera.deletes)
  }
}
